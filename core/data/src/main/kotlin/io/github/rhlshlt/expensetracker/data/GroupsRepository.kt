package io.github.rhlshlt.expensetracker.data

import androidx.room.withTransaction
import io.github.rhlshlt.expensetracker.domain.Activity
import io.github.rhlshlt.expensetracker.domain.ActivityAction
import io.github.rhlshlt.expensetracker.domain.BillItem
import io.github.rhlshlt.expensetracker.domain.Comment
import io.github.rhlshlt.expensetracker.domain.Group
import io.github.rhlshlt.expensetracker.domain.GroupLedger
import io.github.rhlshlt.expensetracker.domain.GroupMode
import io.github.rhlshlt.expensetracker.domain.ItemKind
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.domain.Paid
import io.github.rhlshlt.expensetracker.domain.Settlement
import io.github.rhlshlt.expensetracker.domain.Share
import io.github.rhlshlt.expensetracker.domain.SharedExpense
import io.github.rhlshlt.expensetracker.domain.SplitType
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * Shared expenses. Paying for a group also takes money from one of the user's accounts. That part is
 * private: it is stored with the personal entries and never becomes part of the group.
 */
interface GroupsRepository {
    /** Newest first, with everyone who was ever used in an expense. */
    val groups: Flow<List<Group>>

    /** Of all groups, newest first. */
    val expenses: Flow<List<SharedExpense>>
    val settlements: Flow<List<Settlement>>

    /**
     * Adds or changes a group. Members missing from the list are removed.
     *
     * [before] is the group as the user saw it when they started editing. Only what they changed since
     * then is saved, so that someone who joined in the meantime stays.
     */
    suspend fun saveGroup(group: Group, before: Group? = null)

    /**
     * Takes out someone who was only added by name. They stay in the history if any expense or payment
     * refers to them. Does nothing for people with the app: see [MembersRepository.remove].
     */
    suspend fun removeGuest(groupId: String, memberId: String)

    /** Also undoes what the group did to the user's accounts and spending. */
    suspend fun deleteGroup(id: String)

    /** [accountId] is where the user's own part was paid from, if they paid. */
    suspend fun saveExpense(expense: SharedExpense, accountId: String?)

    /** [accountId] is where the money came from or went to, if the user was involved. */
    suspend fun saveSettlement(settlement: Settlement, accountId: String?)

    /** The account used for an expense or settlement, or null. */
    suspend fun accountOf(recordId: String): String?

    /** Deletes an expense or settlement. It can be brought back with [restoreRecord]. */
    suspend fun deleteRecord(id: String)
    suspend fun restoreRecord(id: String)

    /** Everything that happened in all groups, newest first. */
    val activity: Flow<List<Activity>>

    /** Makes an earlier version current again. The version it replaces stays in the history. */
    suspend fun restoreVersion(activityId: String)

    /** About an expense or settlement, oldest first. */
    fun comments(recordId: String): Flow<List<Comment>>

    suspend fun addComment(groupId: String, recordId: String, text: String)

    /** Only the user's own comments can be taken back. */
    suspend fun removeComment(commentId: String)
}

internal class RoomGroupsRepository(
    private val provider: DatabaseProvider,
    private val now: () -> Long = System::currentTimeMillis,
) : GroupsRepository {

    override val groups: Flow<List<Group>> = observe { database ->
        combine(
            database.groups().observeGroups(),
            database.groups().observeMembers(),
            database.sync().observeGroupSpaces(),
        ) { groups, members, spaces ->
            val byGroup = members.groupBy { it.groupId }
            val byId = spaces.associateBy { it.spaceId }
            groups.map {
                val space = byId[it.id]
                // A group that is only on this phone so far was made here, by its admin.
                val isAdmin = space == null || space.role == SyncSpaceEntity.ADMIN
                it.toGroup(byGroup[it.id].orEmpty(), isLeft = space?.kind == SyncSpaceEntity.LEFT, isAdmin = isAdmin)
            }
        }
    }

    override val expenses: Flow<List<SharedExpense>> = observe { database ->
        combine(database.groups().observeExpenses(), database.activities().observeCreators()) { rows, creators ->
            val byRecord = creators.associate { it.recordId to it.memberId }
            rows.mapNotNull { it.toExpense(byRecord[it.id]) }
        }
    }

    override val settlements: Flow<List<Settlement>> = observe { database ->
        combine(database.groups().observeSettlements(), database.activities().observeCreators()) { rows, creators ->
            val byRecord = creators.associate { it.recordId to it.memberId }
            rows.mapNotNull { it.toSettlement(byRecord[it.id]) }
        }
    }

    override val activity: Flow<List<Activity>> = observe { database ->
        database.activities().observeGroups().map { rows -> rows.mapNotNull { it.toActivity() } }
    }

    override suspend fun saveGroup(group: Group, before: Group?) {
        val me = requireNotNull(group.me) { "The user is always a member" }
        val database = provider.get()
        database.withTransaction {
            val time = now()
            val existing = database.groups().group(group.id)
            val entity = GroupEntity(
                id = group.id,
                name = newest(group.name, before?.name, existing?.name).trim(),
                icon = newest(group.icon, before?.icon, existing?.icon),
                currency = existing?.currency ?: "INR",
                hasFewestPayments = newest(group.hasFewestPayments, before?.hasFewestPayments, existing?.hasFewestPayments),
                myMemberId = newest(me.id, before?.me?.id, existing?.myMemberId),
                createdAt = existing?.createdAt ?: time,
                updatedAt = time,
                mode = newest(group.mode.key, before?.mode?.key, existing?.mode),
            )
            // Only a real change is sent: changing the group itself is for admins, adding people is not.
            val unchanged = existing != null && entity.copy(updatedAt = existing.updatedAt, myMemberId = existing.myMemberId) == existing
            if (!unchanged) database.groups().saveGroup(entity)
            // Everyone sees when a group starts or stops splitting.
            if (existing != null && existing.mode != entity.mode) {
                val action = if (entity.mode == GroupEntity.TRACKING) ActivityEntity.TO_TRACKING else ActivityEntity.TO_SPLIT
                database.activities().save(ActivityEntity(UUID.randomUUID().toString(), group.id, group.id, action, me.id, "", time))
            }
            val known = database.groups().members(group.id).associateBy { it.id }
            val seen = (before?.members ?: known.values.filter { it.deletedAt == null }.map { it.toMember(entity.myMemberId) }).associateBy { it.id }
            // Added by name when the user looked, and joined with the app since: they still have access, so they stay.
            fun hasJoined(member: MemberEntity) = member.userId != null && seen[member.id]?.hasAccount == false
            val current = group.members.mapIndexedNotNull { index, member ->
                val status = if (member.isActive) "active" else "removed"
                val latest = known[member.id]
                    // Added together, but still shown in the order they were typed.
                    ?: return@mapIndexedNotNull MemberEntity(member.id, group.id, member.name.trim(), status, time + index, time)
                val old = seen[member.id]
                val isSame = old != null && old.name == member.name && old.isActive == member.isActive
                if (isSame || (!member.isActive && hasJoined(latest))) return@mapIndexedNotNull null
                val after = latest.copy(
                    name = newest(member.name, old?.name, latest.name).trim(),
                    status = if (member.isActive == old?.isActive) latest.status else status,
                    deletedAt = null,
                )
                // Nothing to send for people who stayed the same.
                if (after == latest) null else after.copy(updatedAt = time)
            }
            val staying = group.members.map { it.id }.toSet()
            val removed = (seen.keys - staying).mapNotNull { known[it] }
                .filter { it.deletedAt == null && !hasJoined(it) }
                .map { database.withoutMember(it, time) }
            database.groups().saveMembers(current + removed)
        }
    }

    /** What the user chose, or what is there by now if they left it as they [seen] it. */
    private fun <T : Any> newest(chosen: T, seen: T?, current: T?): T = if (current != null && chosen == seen) current else chosen

    /** [member] after being taken out. Someone an expense or payment refers to stays in the history. */
    private suspend fun ExpenseDatabase.withoutMember(member: MemberEntity, time: Long): MemberEntity {
        val isUsed = groups().settlementsOf(member.groupId).any { it.fromMemberId == member.id || it.toMemberId == member.id } ||
            groups().expensesOf(member.groupId).map { ExpenseParts.of(it.parts) }
                .any { parts -> (parts.paid + parts.shares).any { it.member == member.id } }
        return member.copy(status = "removed", updatedAt = time, deletedAt = if (isUsed) null else time)
    }

    override suspend fun removeGuest(groupId: String, memberId: String) {
        val database = provider.get()
        database.withTransaction {
            val guest = database.groups().members(groupId).find { it.id == memberId } ?: return@withTransaction
            // They may have joined with the app a moment ago.
            if (guest.userId != null || guest.deletedAt != null || memberId == database.myMemberId(groupId)) return@withTransaction
            database.groups().saveMembers(listOf(database.withoutMember(guest, now())))
        }
    }

    override suspend fun deleteGroup(id: String) {
        val database = provider.get()
        database.withTransaction {
            val time = now()
            database.groups().deleteMoneyOfGroup(id, time)
            database.groups().deleteGroup(id, time)
        }
    }

    override suspend fun saveExpense(expense: SharedExpense, accountId: String?) =
        saveExpense(expense, accountId, ActivityEntity.CHANGED)

    private suspend fun saveExpense(expense: SharedExpense, accountId: String?, action: String) {
        val database = provider.get()
        database.withTransaction {
            val time = now()
            val existing = database.groups().expense(expense.id)
            database.groups().saveExpense(
                ExpenseEntity(
                    id = expense.id,
                    groupId = expense.groupId,
                    title = expense.title.trim(),
                    categoryId = expense.categoryId,
                    totalMinor = expense.totalPaise,
                    currency = existing?.currency ?: "INR",
                    splitType = expense.splitType.key,
                    parts = ExpenseParts(
                        paid = expense.paid.map { ExpenseParts.Part(it.memberId, it.paise) },
                        shares = expense.shares.map { ExpenseParts.Part(it.memberId, it.paise, it.input) },
                        items = expense.items.map { ExpenseParts.Item(it.id, it.kind.key, it.name.trim(), it.paise, it.portions) },
                    ).toText(),
                    spentOn = expense.date.toString(),
                    createdAt = existing?.createdAt ?: time,
                    updatedAt = time,
                    // Older records keep no creator: their history says who added them.
                    createdBy = if (existing == null) database.myMemberId(expense.groupId) else existing.createdBy,
                ),
            )
            database.note(expense.groupId, expense.id, action, existing?.let { SyncDocument.of(it) }, time)
            val paid = expense.paidBy(database.myMemberId(expense.groupId))
            database.saveMoney(expense.id, "group_payment", paid, accountId, expense.date, expense.title, time)
        }
    }

    override suspend fun saveSettlement(settlement: Settlement, accountId: String?) =
        saveSettlement(settlement, accountId, ActivityEntity.CHANGED)

    private suspend fun saveSettlement(settlement: Settlement, accountId: String?, action: String) {
        val database = provider.get()
        database.withTransaction {
            val time = now()
            val existing = database.groups().settlement(settlement.id)
            database.groups().saveSettlement(
                SettlementEntity(
                    id = settlement.id,
                    groupId = settlement.groupId,
                    fromMemberId = settlement.fromId,
                    toMemberId = settlement.toId,
                    amountMinor = settlement.paise,
                    currency = existing?.currency ?: "INR",
                    settledOn = settlement.date.toString(),
                    createdAt = existing?.createdAt ?: time,
                    updatedAt = time,
                    createdBy = if (existing == null) database.myMemberId(settlement.groupId) else existing.createdBy,
                ),
            )
            database.note(settlement.groupId, settlement.id, action, existing?.let { SyncDocument.of(it) }, time)
            val me = database.myMemberId(settlement.groupId)
            val type = if (settlement.toId == me) "settlement_in" else "settlement_out"
            val mine = if (settlement.fromId == me || settlement.toId == me) settlement.paise else 0
            database.saveMoney(settlement.id, type, mine, accountId, settlement.date, "", time)
        }
    }

    override suspend fun accountOf(recordId: String): String? =
        provider.get().transactions().find(moneyId(recordId))?.takeIf { it.deletedAt == null }?.accountId

    override suspend fun deleteRecord(id: String) {
        val database = provider.get()
        database.withTransaction {
            val time = now()
            val before = database.version(id) ?: return@withTransaction
            database.groups().setExpenseDeleted(id, time, time)
            database.groups().setSettlementDeleted(id, time, time)
            database.groups().deleteMoney(id, time)
            database.note(before.groupId, id, ActivityEntity.DELETED, before, time)
        }
    }

    override suspend fun restoreRecord(id: String) {
        val database = provider.get()
        database.withTransaction {
            val time = now()
            val before = database.version(id) ?: return@withTransaction
            val deletedAt = before.expense?.deletedAt ?: before.settlement?.deletedAt ?: return@withTransaction
            database.groups().setExpenseDeleted(id, null, time)
            database.groups().setSettlementDeleted(id, null, time)
            database.groups().restoreMoney(id, deletedAt, time)
            database.note(before.groupId, id, ActivityEntity.RESTORED, before, time)
        }
    }

    override suspend fun restoreVersion(activityId: String) {
        val database = provider.get()
        val activity = database.activities().find(activityId)?.toActivity() ?: return
        // The account used for it last, also if that payment was dropped since.
        val accountId = database.transactions().find(moneyId(activity.recordId))?.accountId
            ?: database.accounts().firstActive()
        activity.expense?.let { saveExpense(it, accountId, ActivityEntity.RESTORED) }
        activity.settlement?.let { saveSettlement(it, accountId, ActivityEntity.RESTORED) }
    }

    override fun comments(recordId: String): Flow<List<Comment>> = observe { database ->
        database.activities().observeComments(recordId).map { rows ->
            // Taking back counts only when the author does it.
            val removed = rows.filter { it.action == ActivityEntity.COMMENT_REMOVED }.map { it.version to it.memberId }.toSet()
            rows.filter { it.action == ActivityEntity.COMMENT && (it.id to it.memberId) !in removed }
                .map { Comment(it.id, it.recordId, it.memberId, it.version, it.at) }
        }
    }

    override suspend fun addComment(groupId: String, recordId: String, text: String) {
        val trimmed = text.trim().take(Comment.MAX_LENGTH)
        if (trimmed.isEmpty()) return
        val database = provider.get()
        val me = database.myMemberId(groupId)
        database.activities().save(ActivityEntity(UUID.randomUUID().toString(), groupId, recordId, ActivityEntity.COMMENT, me, trimmed, now()))
    }

    override suspend fun removeComment(commentId: String) {
        val database = provider.get()
        val comment = database.activities().find(commentId)?.takeIf { it.action == ActivityEntity.COMMENT } ?: return
        val me = database.myMemberId(comment.groupId)
        if (comment.memberId != me) return
        database.activities().save(
            ActivityEntity(UUID.randomUUID().toString(), comment.groupId, comment.recordId, ActivityEntity.COMMENT_REMOVED, me, commentId, now()),
        )
    }

    private suspend fun ExpenseDatabase.version(recordId: String): SyncDocument? =
        groups().expense(recordId)?.let { SyncDocument.of(it) } ?: groups().settlement(recordId)?.let { SyncDocument.of(it) }

    private val SyncDocument.groupId: String get() = expense?.groupId ?: checkNotNull(settlement).groupId

    /** Adds the current version of a record to the history. Call after saving it. */
    private suspend fun ExpenseDatabase.note(groupId: String, recordId: String, action: String, before: SyncDocument?, time: Long) {
        val current = checkNotNull(version(recordId))
        if (before != null && before.hasSameContent(current)) return // saved without changing anything
        val me = myMemberId(groupId)
        suspend fun add(action: String, version: SyncDocument, at: Long) = activities().save(
            ActivityEntity(UUID.randomUUID().toString(), groupId, recordId, action, me, version.toText(), at),
        )
        // Something from before there was a history: start with how it was.
        if (before != null && !activities().existsFor(recordId)) {
            add(ActivityEntity.ADDED, before, before.expense?.createdAt ?: before.settlement?.createdAt ?: time)
        }
        add(if (before == null) ActivityEntity.ADDED else action, current, time)
    }

    private suspend fun ExpenseDatabase.myMemberId(groupId: String): String =
        checkNotNull(groups().group(groupId)) { "The group does not exist" }.myMemberId

    /** Keeps exactly one payment for each record, or none if the user paid nothing. */
    private suspend fun ExpenseDatabase.saveMoney(
        recordId: String,
        type: String,
        paise: Long,
        accountId: String?,
        date: LocalDate,
        title: String,
        time: Long,
    ) {
        val existing = transactions().find(moneyId(recordId))
        if (paise == 0L || accountId == null) {
            if (existing != null) groups().deleteMoney(recordId, time)
            return
        }
        transactions().save(
            TransactionEntity(
                id = moneyId(recordId),
                type = type,
                accountId = accountId,
                toAccountId = null,
                amountMinor = paise,
                currency = "INR",
                categoryId = null,
                merchant = title.trim().ifEmpty { null },
                occurredOn = date.toString(),
                source = "manual",
                expenseId = recordId.takeIf { type == "group_payment" },
                settlementId = recordId.takeIf { type != "group_payment" },
                createdAt = existing?.createdAt ?: time,
                updatedAt = time,
            ),
        )
    }

    private fun <T> observe(query: (ExpenseDatabase) -> Flow<T>): Flow<T> =
        flow { emitAll(query(provider.get())) }.flowOn(Dispatchers.Default)
}

/**
 * Makes the user's own payment fit an expense or settlement that was changed on another phone. The
 * group's record decides how much was paid, and the payment only adds which account was used.
 */
internal suspend fun ExpenseDatabase.matchMoney(recordId: String, now: () -> Long) {
    val payment = transactions().find(moneyId(recordId)) ?: return // the account is not known
    val expense = groups().expense(recordId)
    val settlement = groups().settlement(recordId)
    val me = groups().group(expense?.groupId ?: settlement?.groupId ?: return)?.myMemberId.orEmpty()
    if (me.isEmpty()) return

    val paise = when {
        expense != null && expense.deletedAt == null -> ExpenseParts.of(expense.parts).paid.find { it.member == me }?.amount ?: 0
        settlement != null && settlement.deletedAt == null && (settlement.fromMemberId == me || settlement.toMemberId == me) ->
            settlement.amountMinor
        else -> 0
    }
    val wanted = when {
        paise == 0L -> payment.copy(deletedAt = payment.deletedAt ?: now())
        expense != null -> payment.copy(amountMinor = paise, occurredOn = expense.spentOn, deletedAt = null)
        else -> payment.copy(
            type = if (settlement?.toMemberId == me) "settlement_in" else "settlement_out",
            amountMinor = paise,
            occurredOn = checkNotNull(settlement).settledOn,
            deletedAt = null,
        )
    }
    if (wanted != payment) transactions().save(wanted.copy(updatedAt = now()))
}

private val peopleActions = mapOf(
    ActivityEntity.JOINED to ActivityAction.Joined,
    ActivityEntity.LEFT to ActivityAction.Left,
    ActivityEntity.REMOVED to ActivityAction.Removed,
    ActivityEntity.MADE_ADMIN to ActivityAction.MadeAdmin,
    ActivityEntity.NOT_ADMIN to ActivityAction.NoLongerAdmin,
    ActivityEntity.TO_TRACKING to ActivityAction.SwitchedToTracking,
    ActivityEntity.TO_SPLIT to ActivityAction.SwitchedToSplit,
)

private fun ActivityEntity.toActivity(): Activity? {
    peopleActions[action]?.let { return Activity(id, groupId, recordId, it, memberId, at) }
    val document = document() ?: return null
    val action = when (this.action) {
        ActivityEntity.ADDED -> ActivityAction.Added
        ActivityEntity.CHANGED -> ActivityAction.Changed
        ActivityEntity.DELETED -> ActivityAction.Deleted
        ActivityEntity.RESTORED -> ActivityAction.Restored
        ActivityEntity.CONFLICT -> ActivityAction.Conflict
        ActivityEntity.REFUSED -> ActivityAction.Refused
        else -> return null // from a newer version of the app
    }
    // Using an old version again saves it, so it has to be a version of this very record.
    val expense = document.expense?.takeIf { it.id == recordId && it.groupId == groupId }?.toExpense()
    val settlement = document.settlement?.takeIf { it.id == recordId && it.groupId == groupId }?.toSettlement()
    if ((expense == null) == (settlement == null)) return null
    return Activity(id, groupId, recordId, action, memberId, at, expense, settlement)
}

private fun moneyId(recordId: String) = stableId("group-money:$recordId")

private val SplitType.key: String
    get() = when (this) {
        SplitType.Equal -> "equal"
        SplitType.Exact -> "exact"
        SplitType.Percent -> "percent"
        SplitType.Shares -> "shares"
        SplitType.Items -> "items"
    }

private val ItemKind.key: String
    get() = when (this) {
        ItemKind.Item -> "item"
        ItemKind.Tax -> "tax"
        ItemKind.Tip -> "tip"
        ItemKind.Discount -> "discount"
    }

internal val GroupMode.key: String
    get() = when (this) {
        GroupMode.Split -> GroupEntity.SPLIT
        GroupMode.Tracking -> GroupEntity.TRACKING
    }

private fun MemberEntity.toMember(myMemberId: String) =
    Member(id, name, isMe = id == myMemberId, isActive = status == "active", hasAccount = userId != null)

private fun GroupEntity.toGroup(members: List<MemberEntity>, isLeft: Boolean, isAdmin: Boolean) = Group(
    id = id,
    name = name,
    icon = icon,
    members = members.map { it.toMember(myMemberId) }.sortedByDescending { it.isMe },
    hasFewestPayments = hasFewestPayments,
    isLeft = isLeft,
    mode = if (mode == GroupEntity.TRACKING) GroupMode.Tracking else GroupMode.Split,
    isAdmin = isAdmin && !isLeft,
)

/** Null if it cannot be read. [creator] from the history, for records that do not say who added them. */
internal fun ExpenseEntity.toExpense(creator: String? = null): SharedExpense? = readable {
    val saved = ExpenseParts.of(parts)
    val everyone = saved.paid + saved.shares
    require(everyone.size <= MAX_PARTS && saved.items.size <= MAX_PARTS) { "Too many parts" }
    require(everyone.all { it.amount in 0..MAX_PAISE && (it.input ?: 0) in 0..MAX_PAISE }) { "Not a real amount" }
    require(saved.items.all { it.amount in 0..MAX_PAISE }) { "Not a real price" }
    SharedExpense(
        id = id,
        groupId = groupId,
        title = title,
        categoryId = categoryId,
        totalPaise = totalMinor,
        date = savedDate(spentOn),
        splitType = SplitType.entries.first { it.key == splitType },
        paid = saved.paid.map { Paid(it.member, it.amount) },
        shares = saved.shares.map { Share(it.member, it.amount, it.input) },
        items = saved.items.map { item ->
            BillItem(item.id, ItemKind.entries.first { it.key == item.kind }, item.name, item.amount, item.people)
        },
        createdBy = createdBy ?: creator,
    )
}

/** Null if it cannot be read. */
internal fun SettlementEntity.toSettlement(creator: String? = null): Settlement? = readable {
    require(amountMinor <= MAX_PAISE) { "Not a real amount" }
    Settlement(id, groupId, fromMemberId, toMemberId, amountMinor, savedDate(settledOn), createdBy ?: creator)
}

/** Every group with its money worked out. */
fun GroupsRepository.ledgers(): Flow<List<GroupLedger>> =
    combine(groups, expenses, settlements) { groups, expenses, settlements ->
        val expensesByGroup = expenses.groupBy { it.groupId }
        val settlementsByGroup = settlements.groupBy { it.groupId }
        groups.map { GroupLedger(it, expensesByGroup[it.id].orEmpty(), settlementsByGroup[it.id].orEmpty()) }
    }
