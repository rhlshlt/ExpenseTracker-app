package io.github.rhlshlt.expensetracker.data

import androidx.room.withTransaction
import com.google.crypto.tink.subtle.AesGcmJce
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException

enum class SyncState {
    /** Not signed in, or the recovery code is still missing. */
    Off,
    Syncing,
    Synced,

    /** Changes are safe on this phone and are sent when there is a connection. */
    Waiting,

    /** The entries on this phone were synced with a different account. Nothing is mixed. */
    OtherAccount,

    /** Another phone uses a newer version of the app, whose data this one cannot keep intact. */
    NeedsUpdate,

    /** The server has no more space for this account, or for a group. Changes are safe on this phone. */
    Full,
}

data class SyncStatus(val state: SyncState, val lastSyncedAt: Long?)

/** Keeps the user's data the same on all their phones, locked before it leaves any of them. */
interface SyncRepository {
    val status: Flow<SyncStatus>

    suspend fun syncNow()

    /** Syncs shortly after every change. Runs until cancelled. */
    suspend fun keepSynced()

    /** Asks once more to tell the other members' phones that a group changed. Best effort. */
    suspend fun announce(groupId: String)
}

/** Work for later, which must also happen if the app is closed meanwhile. Provided by the app. */
interface SyncLater {
    /** Calls [SyncRepository.announce] once the server's pause between two announcements is over. */
    fun announce(groupId: String)

    /** Syncs when there is a connection again. */
    fun sync()
}

/** The few things sync needs from the server, so it can be tested without one. */
internal interface SyncServer {
    /** Null if nobody is signed in. */
    suspend fun userId(): String?

    /** Every space the user is a member of. */
    suspend fun spaces(): List<ServerSpace>

    /** Every key of a space up to the newest, locked for this user. */
    suspend fun lockedKey(spaceId: String): ByteArray

    /** @throws AccountException with [AccountProblem.Rejected] if another phone was first. */
    suspend fun createSpace(id: String, kind: String, lockedKey: ByteArray)

    /** Records changed after [seq], in order. */
    suspend fun changes(spaceId: String, seq: Long, limit: Int): List<ServerRecord>
    suspend fun push(spaceId: String, keyVersion: Int, records: List<PushRecord>): List<PushResult>

    /** The public key of everyone in a group, by user. */
    suspend fun publicKeys(spaceId: String): Map<String, ByteArray>

    /** @throws AccountException if another phone was first, or somebody joined or left meanwhile. */
    suspend fun replaceKey(spaceId: String, keyVersion: Int, lockedKeys: Map<String, ByteArray>)

    /**
     * Asks the server to tell the other members' phones that the group changed. Best effort. False if
     * nobody was told: the group was announced moments ago, or nobody else can be reached.
     */
    suspend fun announce(spaceId: String): Boolean

    /** The record as the server has it now, or null if it has none. */
    suspend fun record(spaceId: String, id: String): ServerRecord?

    /** Records of a group that nobody owns yet. Only for admins. */
    suspend fun recordsWithoutOwners(spaceId: String): List<String>

    /** Gives records owners: user IDs, by record. */
    suspend fun setOwners(spaceId: String, owners: Map<String, List<String>>)
}

/** [time] is the server's clock when it answered. [needsNewKey] after someone left a group. */
internal class ServerSpace(
    val id: String,
    val kind: String,
    val lastSeq: Long,
    val time: Long,
    val keyVersion: Int = 1,
    val needsNewKey: Boolean = false,
    /** "admin" or "member". Null from a server without Version 2. */
    val role: String? = null,
)
internal class ServerRecord(val id: String, val rev: Int, val seq: Long, val data: ByteArray, val keyVersion: Int = 1)

/** [owners]: user IDs of who may change it later, for records that have owners. */
internal class PushRecord(val id: String, val baseRev: Int, val data: ByteArray, val owners: List<String>? = null)

/** [isRefused]: the user may not change this record. Nothing newer is waiting on the server. */
internal class PushResult(val id: String, val isSaved: Boolean, val isRefused: Boolean = false)

private class NewerFormatException : Exception()

internal class EncryptedSyncRepository(
    private val provider: DatabaseProvider,
    private val server: SyncServer,
    private val accountKey: () -> AccountKey?,
    private val learnTime: (Long) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    private val later: SyncLater? = null,
    /** What other members did, found while syncing. Not called for the history of a group just joined. */
    private val onNews: suspend (List<GroupNews>) -> Unit = {},
) : SyncRepository {

    private val mutex = Mutex()

    /** The user's public key in hex, set at the start of each sync. */
    private var publicKey = ""

    /** Collected during one sync. */
    private val news = mutableListOf<ActivityEntity>()
    private val changedGroups = mutableSetOf<String>()

    /** People the group had added by name who joined with the app during this sync, by group. */
    private val joined = mutableSetOf<Pair<String, String>>()
    private val state = MutableStateFlow(SyncState.Off)

    override val status: Flow<SyncStatus> = flow {
        emitAll(
            combine(state, provider.get().sync().observePersonalSpace()) { state, space ->
                SyncStatus(state, space?.lastSyncedAt)
            },
        )
    }.flowOn(Dispatchers.IO)

    @OptIn(FlowPreview::class)
    override suspend fun keepSynced() {
        provider.get().invalidationTracker
            .createFlow(
                "accounts", "categories", "transactions", "recurring_rules", "budgets", "loan_moves",
                "shared_groups", "group_members", "expenses", "settlements", "activities",
            )
            .debounce(2.seconds) // several quick changes become one upload
            .collect {
                syncNow()
                if (state.value == SyncState.Waiting) later?.sync()
            }
    }

    override suspend fun announce(groupId: String) {
        try {
            if (server.userId() != null) server.announce(groupId)
        } catch (_: AccountException) {
            // Their phones will see it when they sync next.
        }
    }

    override suspend fun syncNow() = mutex.withLock {
        withContext(Dispatchers.IO) {
            state.value = try {
                val userId = server.userId()
                val key = if (userId == null) null else accountKey()
                if (userId == null || key == null) SyncState.Off else sync(provider.get(), userId, key)
            } catch (e: AccountException) {
                stateAfter(e)
            }
        }
    }

    private fun stateAfter(e: AccountException) =
        if (e.problem == AccountProblem.SpaceFull) SyncState.Full else SyncState.Waiting

    private suspend fun sync(database: ExpenseDatabase, userId: String, key: AccountKey): SyncState {
        if (database.sync().spaces().any { !it.isLeft && it.userId != userId }) return SyncState.OtherAccount
        state.value = SyncState.Syncing
        publicKey = key.publicKey.toHex().removePrefix("\\x")
        news.clear()
        changedGroups.clear()
        joined.clear()
        try {
            return syncSpaces(database, userId, key)
        } finally {
            tellAbout(database)
        }
    }

    /** Lets the others know, and the user. Neither may stop syncing. */
    private suspend fun tellAbout(database: ExpenseDatabase) {
        for (groupId in changedGroups) {
            val isTold = try {
                server.announce(groupId)
            } catch (_: Exception) {
                false
            }
            // Without this, a comment written moments after an expense would wait for their next sync.
            if (!isTold) later?.announce(groupId)
        }
        try {
            val found = news.mapNotNull { database.newsOf(it) }
            if (found.isNotEmpty()) onNews(found)
        } catch (_: Exception) {
            // A notification that cannot be shown must not look like a failed sync.
        }
    }

    private suspend fun syncSpaces(database: ExpenseDatabase, userId: String, key: AccountKey): SyncState {
        val found = findSpaces(key)
        found.firstOrNull()?.let { learnTime(it.time) }
        val onServer = found.associateBy { it.id }
        val created = mutableSetOf<String>()
        // One group in trouble must not keep everything else from being synced.
        var result = if (openSpaces(database, userId, key, found, created)) SyncState.Synced else SyncState.Waiting
        for (known in database.sync().spaces().filter { !it.isLeft }) {
            try {
                var space = known
                if (!space.isPersonal && space.spaceId !in created) {
                    val group = onServer[space.spaceId]
                    if (group == null) {
                        // Left on another phone, or removed: what is here stays as it was.
                        database.sync().markLeft(space.spaceId)
                        continue
                    }
                    space = updateKeys(database, key, space, group)
                    group.role?.let { if (it != space.role) database.sync().setRole(space.spaceId, it) }
                }
                // So that the user's other phones know which member they are.
                if (!space.isPersonal) {
                    database.sync().claimMember(space.spaceId, userId, publicKey, now())
                }
                if (!sync(database, space, onServer[space.spaceId]?.lastSeq)) {
                    result = SyncState.Waiting
                } else if (!space.isPersonal) {
                    if (!space.ownersFilled && onServer[space.spaceId]?.role == SyncSpaceEntity.ADMIN) fillOwners(database, space)
                    shareOwnership(database, space)
                }
            } catch (e: AccountException) {
                if (e.problem == AccountProblem.Offline) throw e
                result = stateAfter(e)
            } catch (_: NewerFormatException) {
                result = SyncState.NeedsUpdate
            }
        }
        // Changes in a group may have changed what the user paid, which belongs to their own data. A
        // group this app cannot read yet must not hold up the user's own entries.
        val personal = database.sync().spaces().first { it.isPersonal }
        try {
            if (!sync(database, personal, personal.pulledSeq) && result == SyncState.Synced) result = SyncState.Waiting
        } catch (_: NewerFormatException) {
            result = SyncState.NeedsUpdate
        }
        if (result == SyncState.Synced) database.sync().setLastSynced(personal.spaceId, now())
        return result
    }

    /** Everything on the server, which always includes a space for the user's own data. */
    private suspend fun findSpaces(key: AccountKey): List<ServerSpace> {
        val found = server.spaces()
        if (found.any { it.kind == SyncSpaceEntity.PERSONAL }) return found
        try {
            server.createSpace(UUID.randomUUID().toString(), SyncSpaceEntity.PERSONAL, key.lock(newKey()))
        } catch (e: AccountException) {
            // Another phone may have created it a moment ago, and then it is there now.
            if (e.problem == AccountProblem.Offline) throw e
        }
        return server.spaces().also {
            if (it.none { space -> space.kind == SyncSpaceEntity.PERSONAL }) throw AccountException(AccountProblem.Rejected)
        }
    }

    /**
     * Fetches the keys this phone does not have yet, and creates a space for every new group. False
     * if that did not work for a group.
     */
    private suspend fun openSpaces(
        database: ExpenseDatabase,
        userId: String,
        key: AccountKey,
        found: List<ServerSpace>,
        created: MutableSet<String>,
    ): Boolean {
        var isComplete = true
        suspend fun attempt(isPersonal: Boolean, block: suspend () -> Unit) = try {
            block()
        } catch (e: AccountException) {
            if (isPersonal || e.problem == AccountProblem.Offline) throw e
            isComplete = false
        }
        // A group the user left and then joined again starts over.
        val known = database.sync().spaces().filter { !it.isLeft }.map { it.spaceId }.toSet()
        for (space in found.filter { it.id !in known }) {
            attempt(isPersonal = space.kind == SyncSpaceEntity.PERSONAL) {
                val keys = key.unlock(server.lockedKey(space.id))
                if (keys == null || !hasKeys(keys, space.keyVersion)) throw AccountException(AccountProblem.Rejected)
                database.sync().saveSpace(SyncSpaceEntity(space.id, space.kind, userId, keys))
            }
        }
        for (groupId in database.sync().newGroups().filter { id -> found.none { it.id == id } }) {
            attempt(isPersonal = false) {
                val spaceKey = newKey()
                server.createSpace(groupId, SyncSpaceEntity.GROUP, key.lock(spaceKey))
                database.sync().saveSpace(SyncSpaceEntity(groupId, SyncSpaceEntity.GROUP, userId, spaceKey, role = SyncSpaceEntity.ADMIN))
                created += groupId
            }
        }
        return isComplete
    }

    private fun hasKeys(keys: ByteArray, version: Int) = keys.size % SyncSpaceEntity.KEY_SIZE == 0 &&
        keys.size / SyncSpaceEntity.KEY_SIZE >= version

    /**
     * Fetches a key that another phone made, and makes a new one after someone left. Without that,
     * a copy of the old key would still open everything saved from now on.
     */
    private suspend fun updateKeys(
        database: ExpenseDatabase,
        key: AccountKey,
        space: SyncSpaceEntity,
        group: ServerSpace,
    ): SyncSpaceEntity {
        var current = space
        if (group.keyVersion > current.keyVersion) {
            val keys = key.unlock(server.lockedKey(space.spaceId))
            if (keys == null || !hasKeys(keys, group.keyVersion)) throw AccountException(AccountProblem.Rejected)
            // The keys this phone has stay as they are: only the new ones are added.
            current = current.copy(keyBytes = current.keyBytes + keys.copyOfRange(current.keyBytes.size, keys.size))
            database.sync().setKeys(space.spaceId, current.keyBytes)
        }
        if (group.needsNewKey && group.keyVersion == current.keyVersion) {
            // The server says who is in the group. Their keys come from the group's own locked data where
            // possible, which the server cannot change: its copy is only for someone whose phone has not
            // added theirs yet.
            val members = server.publicKeys(space.spaceId)
            val inGroup = database.groups().members(space.spaceId)
                .mapNotNull { member -> member.publicKey?.let { key -> member.userId?.let { it to key.fromHex() } } }.toMap()
            // Everyone gets all keys, so that people who join later can read what came before.
            val keys = current.keyBytes + newKey()
            val locked = members.mapValues { (user, fromServer) -> AccountKey.lockFor(inGroup[user] ?: fromServer, keys) }
            server.replaceKey(space.spaceId, current.keyVersion + 1, locked)
            current = current.copy(keyBytes = keys)
            database.withTransaction {
                database.sync().setKeys(space.spaceId, keys)
                database.sync().unlinkMembers(space.spaceId, members.keys.toList(), now())
            }
        }
        return current
    }

    private fun newKey() = ByteArray(SyncSpaceEntity.KEY_SIZE).also(SecureRandom()::nextBytes)

    /** True if this phone and the server agree on everything in [space]. */
    private suspend fun sync(database: ExpenseDatabase, space: SyncSpaceEntity, lastSeq: Long?): Boolean {
        // A refused upload means something newer is on the server: fetch it and try again.
        repeat(MAX_ROUNDS) { round ->
            // Most groups did not change, and then there is nothing to ask for.
            if (round > 0 || lastSeq == null || lastSeq > space.pulledSeq) pull(database, space)
            if (push(database, space)) return true
        }
        return false
    }

    private suspend fun pull(database: ExpenseDatabase, space: SyncSpaceEntity) {
        while (true) {
            val after = database.sync().spaces().first { it.spaceId == space.spaceId }.pulledSeq
            val records = server.changes(space.spaceId, after, PAGE)
            if (records.isEmpty()) return
            // A group seen for the first time brings its whole history, which is not news.
            val unknown = if (space.isPersonal || after == 0L) emptyList() else records.filter { database.sync().record(it.id) == null }
            // Saved together with the position, so nothing is skipped if the app is stopped here.
            database.withTransaction {
                for (record in records) apply(database, space, record)
                if (!space.isPersonal) {
                    database.sync().memberOf(space.spaceId, space.userId)?.let { database.sync().setMyMember(space.spaceId, it) }
                    // Someone who came back may have just fetched the record that says they left.
                    database.sync().claimMember(space.spaceId, space.userId, publicKey, now())
                }
                for (record in records) {
                    // Either half can arrive first: the expense, or the payment that belongs to it.
                    val payment = if (space.isPersonal) database.transactions().find(record.id) else null
                    val recordId = if (space.isPersonal) payment?.expenseId ?: payment?.settlementId else record.id
                    if (recordId != null) database.matchMoney(recordId, now)
                }
                database.sync().setPulled(space.spaceId, records.last().seq)
            }
            val me = database.groups().group(space.spaceId)?.myMemberId
            news += unknown.mapNotNull { database.activities().find(it.id) }.filter { it.memberId != me }
        }
    }

    private suspend fun apply(database: ExpenseDatabase, space: SyncSpaceEntity, record: ServerRecord) {
        // Saved with a key that this phone does not have yet: fetched next time, nothing is skipped.
        if (record.keyVersion > space.keyVersion) throw AccountException(AccountProblem.Rejected)
        // A damaged record is left out rather than stopping everything else.
        val document = open(space, record) ?: return
        if (document.v > SyncDocument.FORMAT) throw NewerFormatException()
        if (!document.fits(space, record.id) || document.isTakenElsewhere(database, space)) return

        val saved = database.sync().record(record.id)
        val known = saved?.takeIf { it.isAbout(document) }
        // Something else already has this ID. Only the user's own data does not give way to a group's.
        if (saved != null && known == null && !space.isPersonal) return
        if (known != null && known.rev >= record.rev) return // our own upload coming back

        val type = if (document.gone) known?.type ?: document.type else document.type
        val synced = SyncRecordEntity(record.id, type, record.rev, document.updatedAt, document.gone)
        val local = localUpdatedAt(database, type, record.id)
        // History is never edited. Two phones that noted the same conflict keep the copy that was saved first.
        val hasLocalChange = type != SyncDocument.ACTIVITY && local != null && local != known?.syncedAt
        val isLocalLater = hasLocalChange && checkNotNull(local) > document.updatedAt
        // Without a known version this phone never saw the other one, as after restoring a backup.
        if (hasLocalChange && known != null && !document.gone) keepLoser(database, space, record, document, isLocalLater)
        if (isLocalLater) {
            // The edit made here is later, so it wins. Noting the revision lets it be uploaded on top.
            database.sync().saveRecord(synced.copy(gone = false))
            return
        }
        save(database, record.id, document)
        database.sync().saveRecord(synced)
    }

    /** False if another kind of record happens to have, or was given, the same ID. */
    private fun SyncRecordEntity.isAbout(document: SyncDocument) =
        if (document.gone) type == SyncDocument.TRANSACTION || type == SyncDocument.ACTIVITY else type == document.type

    private suspend fun save(database: ExpenseDatabase, id: String, document: SyncDocument) {
        if (document.gone) {
            database.sync().removeTransaction(id)
            database.activities().remove(id)
        }
        document.account?.let { database.accounts().save(it) }
        document.category?.let { database.categories().save(it) }
        document.rule?.let { database.planning().saveRule(it) }
        document.budget?.let { database.planning().saveBudget(it) }
        document.loan?.let { database.loans().save(it) }
        document.transaction?.let { database.saveTransaction(it, document.tags) }
        document.group?.let {
            // Which member this phone belongs to is only known here.
            val mine = database.groups().group(it.id)?.myMemberId.orEmpty()
            database.groups().saveGroup(it.copy(myMemberId = mine))
        }
        document.member?.let { member ->
            val before = database.groups().members(member.groupId).find { it.id == member.id }
            if (before != null && before.userId == null && member.userId != null) joined += member.groupId to member.id
            database.groups().saveMembers(listOf(member))
        }
        document.expense?.let { database.groups().saveExpense(it) }
        document.settlement?.let { database.groups().saveSettlement(it) }
        document.activity?.let { database.activities().save(it) }
    }

    /** When two phones changed the same thing, the version that is not kept goes into the history. */
    private suspend fun keepLoser(
        database: ExpenseDatabase,
        space: SyncSpaceEntity,
        record: ServerRecord,
        remote: SyncDocument,
        isLocalLater: Boolean,
    ) {
        val local = when (remote.type) {
            SyncDocument.EXPENSE -> database.groups().expense(record.id)?.let { SyncDocument.of(it) }
            SyncDocument.SETTLEMENT -> database.groups().settlement(record.id)?.let { SyncDocument.of(it) }
            // Payments for a group follow the group's own records.
            SyncDocument.TRANSACTION ->
                database.sync().transaction(record.id)?.takeIf { it.transaction.isOwnEntry }?.let { SyncDocument.of(it) }
            else -> null
        }
        if (local == null || local.hasSameContent(remote)) return
        database.activities().save(
            ActivityEntity(
                // The same if this is repeated after being interrupted.
                id = stableId("conflict:${space.spaceId}:${record.id}:${record.rev}"),
                groupId = if (space.isPersonal) "" else space.spaceId,
                recordId = record.id,
                action = ActivityEntity.CONFLICT,
                memberId = if (space.isPersonal) "" else database.groups().group(space.spaceId)?.myMemberId.orEmpty(),
                version = (if (isLocalLater) remote else local).toText(),
                at = now(),
            ),
        )
    }

    /** True if everything was accepted. */
    private suspend fun push(database: ExpenseDatabase, space: SyncSpaceEntity): Boolean {
        while (true) {
            val changes = changes(database, space)
            if (changes.isEmpty()) return true
            val accounts = if (space.isPersonal) emptyMap() else database.groups().members(space.spaceId).associate { it.id to it.userId }
            val results = server.push(
                space.spaceId,
                space.keyVersion,
                changes.map {
                    val owners = if (space.isPersonal) null else database.owners(it.id, it.document, accounts)
                    PushRecord(it.id, it.baseRev, lock(space, it.id, it.baseRev + 1, it.document), owners)
                },
            ).associateBy { it.id }
            for (change in changes) if (results[change.id]?.isRefused == true) undo(database, space, change)
            if (!space.isPersonal && results.values.any { it.isSaved }) changedGroups += space.spaceId
            database.withTransaction {
                for (change in changes) {
                    if (results[change.id]?.isSaved != true) continue
                    // Compared with the time that was sent: a change made meanwhile is still uploaded.
                    val document = change.document
                    database.sync().saveRecord(
                        SyncRecordEntity(change.id, change.type, change.baseRev + 1, document.updatedAt, document.gone),
                    )
                }
            }
            if (changes.any { results[it.id]?.isSaved != true && results[it.id]?.isRefused != true }) return false
        }
    }

    /**
     * Puts back the server's version of a record the user may not change. The change made here goes
     * into the history, so it is not lost, and it can be suggested to whoever owns the record.
     */
    private suspend fun undo(database: ExpenseDatabase, space: SyncSpaceEntity, change: Change) {
        val record = server.record(space.spaceId, change.id)
        val document = record?.let { open(space, it) }
        if (document != null && document.v > SyncDocument.FORMAT) throw NewerFormatException()
        database.withTransaction {
            if (change.type == SyncDocument.EXPENSE || change.type == SyncDocument.SETTLEMENT) {
                database.activities().save(
                    ActivityEntity(
                        id = stableId("refused:${space.spaceId}:${change.id}:${change.document.updatedAt}"),
                        groupId = space.spaceId,
                        recordId = change.id,
                        action = ActivityEntity.REFUSED,
                        memberId = database.groups().group(space.spaceId)?.myMemberId.orEmpty(),
                        version = change.document.toText(),
                        at = now(),
                    ),
                )
            }
            if (record == null || document == null || document.type != change.type || !document.fits(space, change.id)) {
                // Nothing to go back to: keep it here, but stop offering it to the server.
                database.sync().saveRecord(SyncRecordEntity(change.id, change.type, record?.rev ?: 0, change.document.updatedAt))
            } else {
                save(database, record.id, document)
                database.sync().saveRecord(SyncRecordEntity(record.id, change.type, record.rev, document.updatedAt, document.gone))
                database.matchMoney(record.id, now)
            }
        }
    }

    /**
     * Someone the group had added by name joined: they now own what this user added and they paid
     * for, as if they had had the app from the start. Only the phone of whoever added it may say so.
     */
    private suspend fun shareOwnership(database: ExpenseDatabase, space: SyncSpaceEntity) {
        val newcomers = joined.filter { it.first == space.spaceId }.map { it.second }.toSet()
        if (newcomers.isEmpty()) return
        joined.removeAll { it.first == space.spaceId }
        val me = database.groups().group(space.spaceId)?.myMemberId?.takeIf { it.isNotEmpty() } ?: return
        val accounts = database.groups().members(space.spaceId).associate { it.id to it.userId }
        val mine = database.groups().expensesOf(space.spaceId)
            .filter { (it.createdBy ?: database.activities().creatorOf(it.id)) == me }
            .filter { expense -> ExpenseParts.of(expense.parts).paid.any { it.member in newcomers } }
            .map { it.id } +
            database.groups().settlementsOf(space.spaceId)
                .filter { (it.createdBy ?: database.activities().creatorOf(it.id)) == me }
                .filter { it.fromMemberId in newcomers || it.toMemberId in newcomers }
                .map { it.id }
        val owners = mine.mapNotNull { id -> database.owners(id, null, accounts)?.let { id to it } }
        try {
            for (batch in owners.chunked(BATCH)) server.setOwners(space.spaceId, batch.toMap())
        } catch (e: AccountException) {
            // The others can still ask the creator; nothing is lost.
            if (e.problem == AccountProblem.Offline) throw e
        }
    }

    /**
     * Gives owners to the records saved before there were owners: whoever first added them, from the
     * history, and whoever paid. Records whose history doesn't say stay open to everyone.
     */
    private suspend fun fillOwners(database: ExpenseDatabase, space: SyncSpaceEntity) {
        try {
            val accounts = database.groups().members(space.spaceId).associate { it.id to it.userId }
            val owners = server.recordsWithoutOwners(space.spaceId).mapNotNull { id ->
                database.owners(id, null, accounts)?.takeIf { it.isNotEmpty() }?.let { id to it }
            }
            for (batch in owners.chunked(BATCH)) server.setOwners(space.spaceId, batch.toMap())
            database.sync().setOwnersFilled(space.spaceId)
        } catch (e: AccountException) {
            // Tried again at the next sync.
            if (e.problem == AccountProblem.Offline) throw e
        }
    }

    private class Change(val id: String, val type: String, val baseRev: Int, val document: SyncDocument)

    private suspend fun changes(database: ExpenseDatabase, space: SyncSpaceEntity): List<Change> {
        val sync = database.sync()
        val documents = if (space.isPersonal) personalChanges(sync) else groupChanges(sync, space.spaceId)
        val changed = documents.take(BATCH).map {
            val id = checkNotNull(it.id)
            Change(id, it.type, sync.record(id)?.takeIf { saved -> saved.isAbout(it) }?.rev ?: 0, it)
        }
        if (changed.isNotEmpty() || !space.isPersonal) return changed
        return (sync.purgedTransactions(BATCH) + sync.purgedActivities(BATCH)).take(BATCH)
            .map { Change(it.recordId, it.type, it.rev, SyncDocument(gone = true)) }
    }

    private suspend fun personalChanges(sync: SyncDao): List<SyncDocument> =
        sync.changedAccounts(BATCH).map { SyncDocument.of(it) } +
            sync.changedCategories(BATCH).map { SyncDocument(category = it) } +
            sync.changedRules(BATCH).map { SyncDocument(rule = it) } +
            sync.changedBudgets(BATCH).map { SyncDocument(budget = it) } +
            sync.changedLoans(BATCH).map { SyncDocument.of(it) } +
            sync.changedTransactions(BATCH).map { SyncDocument.of(it) } +
            sync.newActivities(groupId = "", BATCH).map { SyncDocument.of(it) }

    private suspend fun groupChanges(sync: SyncDao, groupId: String): List<SyncDocument> =
        sync.changedGroup(groupId).map { SyncDocument.of(it) } +
            sync.changedMembers(groupId, BATCH).map { SyncDocument.of(it) } +
            sync.changedExpenses(groupId, BATCH).map { SyncDocument.of(it) } +
            sync.changedSettlements(groupId, BATCH).map { SyncDocument.of(it) } +
            sync.newActivities(groupId, BATCH).map { SyncDocument.of(it) }

    private suspend fun localUpdatedAt(database: ExpenseDatabase, type: String, id: String): Long? =
        when (type) {
            SyncDocument.ACCOUNT -> database.sync().accountUpdatedAt(id)
            SyncDocument.CATEGORY -> database.sync().categoryUpdatedAt(id)
            SyncDocument.RULE -> database.sync().ruleUpdatedAt(id)
            SyncDocument.BUDGET -> database.sync().budgetUpdatedAt(id)
            SyncDocument.LOAN -> database.loans().find(id)?.updatedAt
            SyncDocument.GROUP -> database.sync().groupUpdatedAt(id)
            SyncDocument.MEMBER -> database.sync().memberUpdatedAt(id)
            SyncDocument.EXPENSE -> database.groups().expense(id)?.updatedAt
            SyncDocument.SETTLEMENT -> database.groups().settlement(id)?.updatedAt
            SyncDocument.ACTIVITY -> database.activities().find(id)?.at
            else -> database.sync().transactionUpdatedAt(id)
        }

    private fun lock(space: SyncSpaceEntity, id: String, rev: Int, document: SyncDocument): ByteArray =
        AesGcmJce(checkNotNull(space.key(space.keyVersion))).encrypt(document.toText().toByteArray(), label(space, id, rev))

    private fun open(space: SyncSpaceEntity, record: ServerRecord): SyncDocument? {
        val key = space.key(record.keyVersion) ?: return null
        return try {
            val text = AesGcmJce(key).decrypt(record.data, label(space, record.id, record.rev))
            documentJson.decodeFromString(SyncDocument.serializer(), text.decodeToString())
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: SerializationException) {
            null
        }
    }

    /** Ties the content to its place, so the server cannot swap records or bring back an old one. */
    private fun label(space: SyncSpaceEntity, id: String, rev: Int) = "${space.spaceId}|$id|$rev".toByteArray()

    private companion object {
        const val MAX_ROUNDS = 5
        const val PAGE = 200
        const val BATCH = 100
    }
}

/**
 * The accounts that own a group record: whoever added it and whoever it concerns, as user IDs. Null
 * for records without owners, such as people and the group itself, and when it is unknown who added
 * it. [document] is the version being sent; without it the version on this phone is used.
 */
internal suspend fun ExpenseDatabase.owners(id: String, document: SyncDocument?, accounts: Map<String, String?>): List<String>? {
    val expense = document?.expense ?: if (document == null) groups().expense(id) else null
    val settlement = document?.settlement ?: if (document == null) groups().settlement(id) else null
    val activity = document?.activity ?: if (document == null) activities().find(id)?.takeIf { it.groupId.isNotEmpty() } else null
    val (creator, people) = when {
        expense != null -> (expense.createdBy ?: activities().creatorOf(id)) to ExpenseParts.of(expense.parts).paid.map { it.member }
        settlement != null -> (settlement.createdBy ?: activities().creatorOf(id)) to listOf(settlement.fromMemberId, settlement.toMemberId)
        activity != null -> activity.memberId to emptyList()
        else -> return null
    }
    val creatorAccount = accounts[creator ?: return null]
    // A record added by someone whose account is unknown here is better left open than given to nobody.
    if (creatorAccount == null && document == null) return null
    return (listOfNotNull(creatorAccount) + people.mapNotNull { accounts[it] }).distinct()
}

/** Saves a transaction together with its tags. Call inside a database transaction. */
internal suspend fun ExpenseDatabase.saveTransaction(transaction: TransactionEntity, tagNames: List<String>) {
    transactions().save(transaction)
    val tags = tagNames.map(::tagEntity).distinctBy { it.id }
    tags().addMissing(tags)
    tags().clear(transaction.id)
    tags().attach(tags.map { TransactionTagEntity(transaction.id, it.id) })
}
