package io.github.rhlshlt.expensetracker.data

import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Who stays in a group. Someone who leaves or is removed keeps their part of the history, and the
 * group gets a new key, so that they cannot open anything added afterwards.
 */
interface MembersRepository {
    /** Takes someone out of a group. For someone without the app there is nothing to do here. */
    suspend fun remove(groupId: String, memberId: String)

    /** Stops sharing the group. What is in it stays on this phone as it was. */
    suspend fun leave(groupId: String)

    /** The members who are admins, asked from the server. */
    suspend fun admins(groupId: String): Set<String>

    /** Makes someone an admin, or not. A group always keeps one. */
    suspend fun setAdmin(groupId: String, memberId: String, isAdmin: Boolean)
}

internal class EncryptedMembersRepository(
    private val provider: DatabaseProvider,
    private val server: InviteServer,
    private val sync: SyncRepository,
    private val now: () -> Long = System::currentTimeMillis,
) : MembersRepository {

    override suspend fun remove(groupId: String, memberId: String) {
        val isRemoved = working {
            val database = provider.get()
            val member = database.groups().members(groupId).find { it.id == memberId }
            val userId = member?.userId ?: return@working false
            if (!isShared(database, groupId)) throw InviteException(InviteProblem.NotSynced)
            server.removeMember(groupId, userId)
            database.note(groupId, memberId, ActivityEntity.REMOVED)
            true
        }
        // Makes the new key straight away, and tells the other phones.
        if (isRemoved) sync.syncNow()
    }

    override suspend fun leave(groupId: String) = working {
        val database = provider.get()
        if (!isShared(database, groupId)) throw InviteException(InviteProblem.NotSynced)
        database.groups().group(groupId)?.myMemberId?.takeIf { it.isNotEmpty() }?.let { database.note(groupId, it, ActivityEntity.LEFT) }
        // Everything changed here reaches the others before the user is gone.
        sync.syncNow()
        when (sync.status.first().state) {
            SyncState.Synced -> Unit
            SyncState.Waiting -> throw InviteException(InviteProblem.Offline)
            SyncState.Off -> throw InviteException(InviteProblem.NotSignedIn)
            else -> throw InviteException(InviteProblem.NotSynced)
        }
        server.leaveSpace(groupId)
        database.sync().markLeft(groupId)
    }

    override suspend fun admins(groupId: String): Set<String> = working {
        val accounts = server.admins(groupId)
        provider.get().groups().members(groupId).filter { it.userId in accounts }.map { it.id }.toSet()
    }

    override suspend fun setAdmin(groupId: String, memberId: String, isAdmin: Boolean) {
        working {
            val database = provider.get()
            val userId = database.groups().members(groupId).find { it.id == memberId }?.userId
                ?: throw InviteException(InviteProblem.Rejected)
            server.setRole(groupId, userId, if (isAdmin) SyncSpaceEntity.ADMIN else SyncSpaceEntity.MEMBER)
            database.note(groupId, memberId, if (isAdmin) ActivityEntity.MADE_ADMIN else ActivityEntity.NOT_ADMIN)
        }
        sync.syncNow()
    }

    /** Adds to the group's history who did something about [memberId]. */
    private suspend fun ExpenseDatabase.note(groupId: String, memberId: String, action: String) {
        val me = groups().group(groupId)?.myMemberId.orEmpty()
        activities().save(ActivityEntity(UUID.randomUUID().toString(), groupId, memberId, action, me, "", now()))
    }

    private suspend fun isShared(database: ExpenseDatabase, groupId: String) =
        database.sync().spaces().any { it.spaceId == groupId && it.kind == SyncSpaceEntity.GROUP }

    private suspend fun <T> working(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: AccountException) {
            throw InviteException(if (e.problem == AccountProblem.Offline) InviteProblem.Offline else InviteProblem.Rejected)
        }
    }
}
