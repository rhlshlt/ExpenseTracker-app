package io.github.rhlshlt.expensetracker.data

import android.util.Base64
import androidx.room.withTransaction
import com.google.crypto.tink.subtle.AesGcmJce
import com.google.crypto.tink.subtle.Hkdf
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

enum class InviteProblem {
    /** Wrong, expired, used up or stopped. The server does not say which, on purpose. */
    NotValid,
    Offline,

    /** Signing in and saving the recovery code come first. */
    NotSignedIn,

    /** Only the person who created the group can invite and remove people. */
    NotAdmin,

    /** The group is not on the server yet, for example because there was no connection. */
    NotSynced,
    TooMany,

    /** A group always keeps an admin. */
    LastAdmin,
    Rejected,
}

class InviteException(val problem: InviteProblem) : Exception(problem.name)

/**
 * What an invitation is for, shown before joining. A personal invitation names the person the group
 * added by name: [forMemberId] and [forName].
 */
data class InvitePreview(
    val groupId: String,
    val groupName: String,
    val from: String,
    val isMember: Boolean,
    val forMemberId: String? = null,
    val forName: String? = null,
)

/** An invitation that still works. [forMemberId] is null for a link anyone may use. */
data class OpenInvite(val id: String, val forMemberId: String?, val usesLeft: Int, val expiresAt: Long)

/**
 * Invitations to a group. The link contains a secret that only the phones ever see: one part of it
 * proves the invitation to the server, the other opens the group key that the server keeps locked.
 */
interface InviteRepository {
    /**
     * A link that lets up to 10 people join within 7 days. With [forMemberId], a link for that person
     * only, which works once and stops the one made for them before.
     */
    suspend fun create(groupId: String, forMemberId: String? = null): String

    /** Stops every invitation of the group, also those not used yet. */
    suspend fun stopAll(groupId: String)

    /** Stops one invitation. */
    suspend fun stop(groupId: String, inviteId: String)

    /** The invitations that still work. Only admins may ask. */
    suspend fun open(groupId: String): List<OpenInvite>

    suspend fun preview(link: String): InvitePreview

    /** Joins and fetches the whole group. Returns its ID. */
    suspend fun join(link: String): String

    /** Says which member the user is: one the group added by name, or a new one if [memberId] is null. */
    suspend fun claim(groupId: String, memberId: String?, name: String)

    /** The user's name from their Google account, as a suggestion. */
    suspend fun myName(): String
}

/** The few things invitations need from the server, so they can be tested without one. */
internal interface InviteServer {
    suspend fun createInvite(id: String, spaceId: String, tokenHash: ByteArray, lockedKeyring: ByteArray, forMember: String? = null)
    suspend fun revokeInvites(spaceId: String)
    suspend fun revokeInvite(spaceId: String, id: String)
    suspend fun openInvites(spaceId: String): List<OpenInvite>

    /** Admins of a group, as user IDs. */
    suspend fun admins(spaceId: String): Set<String>
    suspend fun setRole(spaceId: String, userId: String, role: String)

    /** The group and its locked key, without joining. */
    suspend fun peekInvite(id: String, token: ByteArray): Pair<String, ByteArray>
    suspend fun acceptInvite(id: String, token: ByteArray): Pair<String, ByteArray>
    suspend fun saveSpaceKey(spaceId: String, lockedKey: ByteArray)

    /** Asking again for someone who is already gone is fine. */
    suspend fun removeMember(spaceId: String, userId: String)
    suspend fun leaveSpace(spaceId: String)
}

internal interface InviteAccount {
    suspend fun signedInUser(): String?
    fun accountKey(): AccountKey?
    suspend fun displayName(): String
}

/** What the link opens. Fields may be added, never renamed. [member] and [name]: who a personal link is for. */
@Serializable
private data class Keyring(
    val v: Int = 1,
    val space: String,
    val key: String,
    val group: String,
    val from: String,
    val member: String? = null,
    val name: String? = null,
)

/** The two parts of a link. */
internal class InviteCode(val id: String, private val secret: ByteArray) {
    val token: ByteArray get() = derive("expense-tracker invite token v1")
    val key: ByteArray get() = derive("expense-tracker invite key v1")
    val tokenHash: ByteArray get() = MessageDigest.getInstance("SHA-256").digest(token)

    private fun derive(purpose: String) = Hkdf.computeHkdf("HmacSha256", secret, id.toByteArray(), purpose.toByteArray(), 32)

    fun toLink(): String = "$LINK${id.replace("-", "")}.${Base64.encodeToString(secret, URL_SAFE)}"

    companion object {
        const val LINK = "https://rhlshlt.github.io/join/#"
        private const val URL_SAFE = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        private val CODE = Regex("""([0-9a-f]{32})\.([A-Za-z0-9_-]{22})""")

        fun create() = InviteCode(UUID.randomUUID().toString(), ByteArray(16).also(SecureRandom()::nextBytes))

        /** Accepts the web link, the link the website hands to the app, and the bare code. Null if it is none. */
        fun parse(text: String): InviteCode? {
            val match = CODE.findAll(text.trim()).lastOrNull() ?: return null
            val hex = match.groupValues[1]
            val id = "${hex.take(8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.drop(20)}"
            val secret = try {
                Base64.decode(match.groupValues[2], URL_SAFE)
            } catch (_: IllegalArgumentException) {
                return null
            }
            return if (secret.size == 16) InviteCode(id, secret) else null
        }
    }
}

internal class EncryptedInviteRepository(
    private val provider: DatabaseProvider,
    private val server: InviteServer,
    private val account: InviteAccount,
    private val sync: SyncRepository,
    private val now: () -> Long = System::currentTimeMillis,
) : InviteRepository {

    override suspend fun create(groupId: String, forMemberId: String?): String = working {
        val database = provider.get()
        val group = database.groups().group(groupId) ?: throw InviteException(InviteProblem.Rejected)
        val name = account.displayName()
        // People who join should see who invited them, so the user gets a name in the group.
        database.groups().nameMember(group.myMemberId, name, now())
        // Also makes sure the group is on the server.
        sync.syncNow()
        val space = spaceOf(database, groupId) ?: throw InviteException(InviteProblem.NotSynced)

        val guest = forMemberId?.let { id ->
            database.groups().members(groupId).find { it.id == id && it.userId == null && it.deletedAt == null }
                ?: throw InviteException(InviteProblem.Rejected)
        }
        val code = InviteCode.create()
        val keyring = Keyring(space = groupId, key = space.keyBytes.toHex(), group = group.name, from = name, member = guest?.id, name = guest?.name)
        val locked = AesGcmJce(code.key).encrypt(documentJson.encodeToString(Keyring.serializer(), keyring).toByteArray(), label(code))
        server.createInvite(code.id, groupId, code.tokenHash, locked, guest?.id)
        code.toLink()
    }

    override suspend fun stopAll(groupId: String) = working { server.revokeInvites(groupId) }

    override suspend fun stop(groupId: String, inviteId: String) = working { server.revokeInvite(groupId, inviteId) }

    override suspend fun open(groupId: String): List<OpenInvite> = working { server.openInvites(groupId) }

    override suspend fun preview(link: String): InvitePreview = working {
        val code = InviteCode.parse(link) ?: throw InviteException(InviteProblem.NotValid)
        signedIn()
        val (spaceId, locked) = server.peekInvite(code.id, code.token)
        val keyring = open(code, spaceId, locked)
        val database = provider.get()
        val group = database.groups().group(spaceId)
        // Someone who left may come back.
        val hasLeft = spaceOf(database, spaceId)?.isLeft == true
        InvitePreview(
            spaceId, keyring.group, keyring.from, isMember = group != null && group.myMemberId.isNotEmpty() && !hasLeft,
            forMemberId = keyring.member, forName = keyring.name,
        )
    }

    override suspend fun join(link: String): String = working {
        val code = InviteCode.parse(link) ?: throw InviteException(InviteProblem.NotValid)
        val key = signedIn()
        val (spaceId, locked) = server.acceptInvite(code.id, code.token)
        val keyring = open(code, spaceId, locked)
        // Kept for the user's other phones, which get into the group with the account key alone.
        server.saveSpaceKey(spaceId, key.lock(keyring.key.fromHex()))
        sync.syncNow()
        spaceId
    }

    override suspend fun claim(groupId: String, memberId: String?, name: String) {
        working {
            val userId = account.signedInUser() ?: throw InviteException(InviteProblem.NotSignedIn)
            val database = provider.get()
            database.withTransaction {
                val time = now()
                val existing = memberId?.let { id -> database.groups().members(groupId).find { it.id == id } }
                val member = existing?.takeIf { it.userId == null || it.userId == userId }
                    ?.copy(name = name.trim(), userId = userId, status = "active", updatedAt = time)
                    ?: MemberEntity(UUID.randomUUID().toString(), groupId, name.trim(), "active", time, time, userId = userId)
                database.groups().saveMembers(listOf(member))
                database.sync().setMyMember(groupId, member.id)
                database.activities().save(
                    ActivityEntity(UUID.randomUUID().toString(), groupId, member.id, ActivityEntity.JOINED, member.id, "", time),
                )
            }
        }
        sync.syncNow()
    }

    override suspend fun myName(): String = working { account.displayName() }

    private suspend fun spaceOf(database: ExpenseDatabase, groupId: String) =
        database.sync().spaces().find { it.spaceId == groupId }

    private suspend fun signedIn(): AccountKey {
        if (account.signedInUser() == null) throw InviteException(InviteProblem.NotSignedIn)
        return account.accountKey() ?: throw InviteException(InviteProblem.NotSignedIn)
    }

    /** The key must be for the group the server named, or the server could send someone elsewhere. */
    private fun open(code: InviteCode, spaceId: String, locked: ByteArray): Keyring {
        val keyring = try {
            val text = AesGcmJce(code.key).decrypt(locked, label(code)).decodeToString()
            documentJson.decodeFromString(Keyring.serializer(), text)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: SerializationException) {
            null
        }
        if (keyring == null || keyring.space != spaceId) throw InviteException(InviteProblem.NotValid)
        return keyring
    }

    private fun label(code: InviteCode) = "invite|${code.id}".toByteArray()

    private suspend fun <T> working(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: AccountException) {
            throw InviteException(if (e.problem == AccountProblem.Offline) InviteProblem.Offline else InviteProblem.Rejected)
        }
    }
}
