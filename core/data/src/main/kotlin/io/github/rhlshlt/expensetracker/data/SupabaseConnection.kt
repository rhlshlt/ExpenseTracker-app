package io.github.rhlshlt.expensetracker.data

import android.content.Context
import androidx.core.content.edit
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.NoSessionFoundException
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.functions.Functions
import io.github.jan.supabase.functions.functions
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Both values are public by design: the server's access rules protect the data. */
private const val URL = "https://mcbdhhzizetexiebsmyj.supabase.co"
private const val PUBLISHABLE_KEY = "sb_publishable_bAtky0gEGwsAp90Nlu_W0w_-aHW_EfG"

/** The signed-in connection and the account key, shared by the account and sync. */
internal class SupabaseConnection(context: Context) : BackupAccount, InviteAccount {

    private val keyFile = KeystoreFile(File(context.noBackupFilesDir, "account.key"), "account-key-v1")
    private val lockedKeyFile = File(context.noBackupFilesDir, "account-key-locked")
    private val sessionPath = File(context.noBackupFilesDir, "session")
    private val sessionFile = KeystoreFile(sessionPath, "session-key-v1")

    // Created on first use, so an app without an account never contacts the server.
    val client by lazy {
        createSupabaseClient(URL, PUBLISHABLE_KEY) {
            install(Auth) { sessionManager = EncryptedSessions(sessionFile) }
            install(Postgrest)
            install(Functions)
        }
    }

    fun mayBeSignedIn() = sessionPath.exists()

    override fun accountKey(): AccountKey? = keyFile.read()?.let(AccountKey::fromBytes)

    fun saveAccountKey(key: AccountKey) = keyFile.write(key.toBytes())

    fun forgetAccountKey() {
        keyFile.delete()
        lockedKeyFile.delete()
    }

    suspend fun storedKeys(): StoredKeys? =
        client.postgrest.from("account_keys").select().decodeList<StoredKeys>().singleOrNull()

    override suspend fun email(): String? {
        if (!mayBeSignedIn()) return null
        client.auth.awaitInitialization()
        return client.auth.currentUserOrNull()?.email
    }

    override suspend fun signedInUser(): String? {
        if (!mayBeSignedIn()) return null
        client.auth.awaitInitialization()
        return client.auth.currentUserOrNull()?.id
    }

    /** The name from the Google account, or the first part of the email address. */
    override suspend fun displayName(): String {
        if (!mayBeSignedIn()) return ""
        client.auth.awaitInitialization()
        val user = client.auth.currentUserOrNull() ?: return ""
        val name = listOf("full_name", "name").firstNotNullOfOrNull { user.userMetadata?.get(it)?.jsonPrimitive?.contentOrNull }
        return name?.trim()?.take(40) ?: user.email?.substringBefore('@').orEmpty()
    }

    override suspend fun key(): AccountKey? = withContext(Dispatchers.IO) { accountKey() }

    /** Without a connection, the copy from last time. It is as safe here as on the server. */
    override suspend fun lockedKey(): LockedAccountKey? {
        val fresh = try {
            online {
                client.auth.awaitInitialization()
                storedKeys()?.let { LockedAccountKey(userId(), it.lockedPrivateKey) }
            }
        } catch (_: AccountException) {
            null
        }
        return withContext(Dispatchers.IO) {
            if (fresh != null) {
                lockedKeyFile.writeText(Json.encodeToString(LockedAccountKey.serializer(), fresh))
                fresh
            } else {
                savedLockedKey()
            }
        }
    }

    private fun savedLockedKey(): LockedAccountKey? = try {
        Json.decodeFromString(LockedAccountKey.serializer(), lockedKeyFile.readText())
    } catch (_: IOException) {
        null
    } catch (_: SerializationException) {
        null
    }

    fun userId(): String =
        client.auth.currentUserOrNull()?.id ?: throw AccountException(AccountProblem.Rejected)

    suspend fun <T> online(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: RestException) {
            throw AccountException(accountProblem(e), e)
        } catch (e: SerializationException) {
            throw AccountException(AccountProblem.Rejected, e)
        } catch (e: HttpRequestException) {
            throw AccountException(AccountProblem.Offline, e)
        } catch (e: IOException) {
            throw AccountException(AccountProblem.Offline, e)
        }
    }
}

/** The server's reasons are words in its error messages, see backend/supabase/migrations/0012_limits.sql. */
internal fun accountProblem(e: RestException): AccountProblem {
    val reason = e.message.orEmpty()
    return when {
        "sync_full" in reason -> AccountProblem.SyncFull
        "space_full" in reason -> AccountProblem.SpaceFull
        else -> AccountProblem.Rejected
    }
}

/** Keeps the sign-in encrypted on the phone. The library would otherwise store it as plain text. */
private class EncryptedSessions(private val file: KeystoreFile) : SessionManager {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun saveSession(session: UserSession) =
        file.write(json.encodeToString(UserSession.serializer(), session).toByteArray())

    override suspend fun loadSession(): UserSession =
        file.read()?.let { json.decodeFromString(UserSession.serializer(), it.decodeToString()) }
            ?: throw NoSessionFoundException()

    override suspend fun deleteSession() = file.delete()
}

internal class SupabaseSyncServer(private val connection: SupabaseConnection) : SyncServer {

    private val client get() = connection.client

    override suspend fun userId(): String? {
        if (!connection.mayBeSignedIn()) return null
        client.auth.awaitInitialization()
        return client.auth.currentUserOrNull()?.id
    }

    override suspend fun spaces(): List<ServerSpace> = connection.online {
        client.postgrest.rpc("my_spaces").decodeList<SpaceRow>()
            .map { ServerSpace(it.id, it.kind, it.lastSeq, it.time, it.keyVersion, it.needsNewKey, it.role) }
    }

    override suspend fun lockedKey(spaceId: String): ByteArray = connection.online {
        val key = client.postgrest.from("space_keys").select {
            filter { eq("space_id", spaceId) }
            order("key_version", Order.DESCENDING)
            limit(1)
        }.decodeList<SpaceKeyRow>().firstOrNull() ?: throw AccountException(AccountProblem.Rejected)
        key.lockedKey.fromHex()
    }

    override suspend fun createSpace(id: String, kind: String, lockedKey: ByteArray) {
        connection.online {
            client.postgrest.rpc(
                if (kind == SyncSpaceEntity.PERSONAL) "create_personal_space" else "create_group_space",
                buildJsonObject {
                    put("p_id", id)
                    put("p_wrapped_key", lockedKey.toHex())
                },
            )
        }
    }

    override suspend fun changes(spaceId: String, seq: Long, limit: Int): List<ServerRecord> = connection.online {
        client.postgrest.from("records").select {
            filter {
                eq("space_id", spaceId)
                gt("seq", seq)
            }
            order("seq", Order.ASCENDING)
            limit(limit.toLong())
        }.decodeList<RecordRow>().map { ServerRecord(it.id, it.rev, it.seq, it.data.fromHex(), it.keyVersion) }
    }

    override suspend fun push(spaceId: String, keyVersion: Int, records: List<PushRecord>): List<PushResult> = connection.online {
        client.postgrest.rpc(
            "push_records",
            buildJsonObject {
                put("p_space", spaceId)
                put("p_key_version", keyVersion)
                putJsonArray("p_items") {
                    for (record in records) {
                        addJsonObject {
                            put("id", record.id)
                            put("base", record.baseRev)
                            put("data", record.data.toHex().removePrefix("\\x"))
                            record.owners?.let { owners -> putJsonArray("owners") { owners.forEach { add(it) } } }
                        }
                    }
                }
            },
        ).decodeList<PushRow>().map { PushResult(it.id, it.saved, it.refused) }
    }

    override suspend fun record(spaceId: String, id: String): ServerRecord? = connection.online {
        client.postgrest.from("records").select {
            filter {
                eq("space_id", spaceId)
                eq("record_id", id)
            }
        }.decodeList<RecordRow>().firstOrNull()?.let { ServerRecord(it.id, it.rev, it.seq, it.data.fromHex(), it.keyVersion) }
    }

    override suspend fun recordsWithoutOwners(spaceId: String): List<String> = connection.online {
        client.postgrest.rpc("records_without_owners", buildJsonObject { put("p_space", spaceId) }).decodeList<String>()
    }

    override suspend fun setOwners(spaceId: String, owners: Map<String, List<String>>) {
        connection.online {
            client.postgrest.rpc(
                "set_owners",
                buildJsonObject {
                    put("p_space", spaceId)
                    putJsonArray("p_items") {
                        for ((id, users) in owners) {
                            addJsonObject {
                                put("id", id)
                                putJsonArray("owners") { users.forEach { add(it) } }
                            }
                        }
                    }
                },
            )
        }
    }

    override suspend fun announce(spaceId: String): Boolean = connection.online {
        val answer = client.functions.invoke(
            function = "notify",
            body = buildJsonObject { put("space", spaceId) },
            headers = Headers.build { append(HttpHeaders.ContentType, "application/json") },
        )
        "nobody to tell" !in answer.bodyAsText() // the function's words, see backend/supabase/functions/notify
    }

    override suspend fun publicKeys(spaceId: String): Map<String, ByteArray> = connection.online {
        client.postgrest.rpc("space_public_keys", buildJsonObject { put("p_space", spaceId) })
            .decodeList<PublicKeyRow>().associate { it.userId to it.publicKey.fromHex() }
    }

    override suspend fun replaceKey(spaceId: String, keyVersion: Int, lockedKeys: Map<String, ByteArray>) {
        connection.online {
            client.postgrest.rpc(
                "rotate_space_key",
                buildJsonObject {
                    put("p_space", spaceId)
                    put("p_key_version", keyVersion)
                    putJsonArray("p_keys") {
                        for ((userId, lockedKey) in lockedKeys) {
                            addJsonObject {
                                put("user", userId)
                                put("key", lockedKey.toHex().removePrefix("\\x"))
                            }
                        }
                    }
                },
            )
        }
    }
}

internal class SupabaseInviteServer(private val connection: SupabaseConnection) : InviteServer {

    private val client get() = connection.client

    override suspend fun createInvite(id: String, spaceId: String, tokenHash: ByteArray, lockedKeyring: ByteArray, forMember: String?) {
        call {
            client.postgrest.rpc(
                "create_invite",
                buildJsonObject {
                    put("p_id", id)
                    put("p_space", spaceId)
                    put("p_token_hash", tokenHash.toHex())
                    put("p_wrapped_keyring", lockedKeyring.toHex())
                    put("p_max_uses", MAX_USES)
                    // Left out for ordinary links, so they also work before the server has step 9.
                    forMember?.let { put("p_for_member", it) }
                },
            )
        }
    }

    override suspend fun revokeInvites(spaceId: String) {
        call { client.postgrest.rpc("revoke_invites", buildJsonObject { put("p_space", spaceId) }) }
    }

    override suspend fun revokeInvite(spaceId: String, id: String) {
        call {
            client.postgrest.rpc(
                "revoke_invite",
                buildJsonObject {
                    put("p_space", spaceId)
                    put("p_id", id)
                },
            )
        }
    }

    override suspend fun openInvites(spaceId: String): List<OpenInvite> = call {
        client.postgrest.rpc("open_invites", buildJsonObject { put("p_space", spaceId) }).decodeList<OpenInviteRow>().map {
            OpenInvite(it.id, it.forMember, it.usesLeft, java.time.OffsetDateTime.parse(it.expiresAt).toInstant().toEpochMilli())
        }
    }

    override suspend fun admins(spaceId: String): Set<String> = call {
        client.postgrest.from("space_members").select {
            filter {
                eq("space_id", spaceId)
                eq("status", "active")
                eq("role", SyncSpaceEntity.ADMIN)
            }
        }.decodeList<MemberRow>().map { it.userId }.toSet()
    }

    override suspend fun setRole(spaceId: String, userId: String, role: String) {
        call {
            client.postgrest.rpc(
                "set_role",
                buildJsonObject {
                    put("p_space", spaceId)
                    put("p_user", userId)
                    put("p_role", role)
                },
            )
        }
    }

    override suspend fun peekInvite(id: String, token: ByteArray) = invite("peek_invite", id, token)

    override suspend fun acceptInvite(id: String, token: ByteArray) = invite("accept_invite", id, token)

    private suspend fun invite(function: String, id: String, token: ByteArray): Pair<String, ByteArray> = call {
        val row = client.postgrest.rpc(
            function,
            buildJsonObject {
                put("p_id", id)
                put("p_token", token.toHex())
            },
        ).decodeList<InviteRow>().singleOrNull() ?: throw InviteException(InviteProblem.NotValid)
        row.spaceId to row.keyring.fromHex()
    }

    override suspend fun removeMember(spaceId: String, userId: String) {
        call {
            client.postgrest.rpc(
                "remove_member",
                buildJsonObject {
                    put("p_space", spaceId)
                    put("p_user", userId)
                },
            )
        }
    }

    override suspend fun leaveSpace(spaceId: String) {
        call { client.postgrest.rpc("leave_space", buildJsonObject { put("p_space", spaceId) }) }
    }

    override suspend fun saveSpaceKey(spaceId: String, lockedKey: ByteArray) {
        call {
            client.postgrest.rpc(
                "save_my_space_key",
                buildJsonObject {
                    put("p_space", spaceId)
                    put("p_wrapped_key", lockedKey.toHex())
                },
            )
        }
    }

    /** The server's reasons are words in its error messages. */
    private suspend fun <T> call(block: suspend () -> T): T = try {
        connection.online(block)
    } catch (e: AccountException) {
        val reason = e.cause?.message.orEmpty()
        throw InviteException(
            when {
                e.problem == AccountProblem.Offline -> InviteProblem.Offline
                "invite_not_valid" in reason -> InviteProblem.NotValid
                "not_an_admin" in reason -> InviteProblem.NotAdmin
                "too_many" in reason -> InviteProblem.TooMany
                "last_admin" in reason -> InviteProblem.LastAdmin
                else -> InviteProblem.Rejected
            },
        )
    }

    private companion object {
        const val MAX_USES = 10
    }
}

@Serializable
private data class InviteRow(@SerialName("space_id") val spaceId: String, @SerialName("wrapped_keyring") val keyring: String)

@Serializable
private data class OpenInviteRow(
    val id: String,
    @SerialName("for_member") val forMember: String? = null,
    @SerialName("uses_left") val usesLeft: Int,
    @SerialName("expires_at") val expiresAt: String,
)

@Serializable
private data class MemberRow(@SerialName("user_id") val userId: String)

@Serializable
internal data class StoredKeys(
    @SerialName("public_key") val publicKey: String,
    @SerialName("wrapped_private_key") val lockedPrivateKey: String,
)

@Serializable
private data class SpaceRow(
    val id: String,
    val kind: String,
    @SerialName("last_seq") val lastSeq: Long,
    @SerialName("server_time") val time: Long,
    @SerialName("key_version") val keyVersion: Int = 1,
    // Missing until the setup file of step 5 has run.
    @SerialName("needs_new_key") val needsNewKey: Boolean = false,
    // Missing until the setup file of Version 2, phase 1 has run.
    val role: String? = null,
)

@Serializable
private data class PublicKeyRow(@SerialName("user_id") val userId: String, @SerialName("public_key") val publicKey: String)

@Serializable
private data class SpaceKeyRow(@SerialName("wrapped_key") val lockedKey: String)

@Serializable
private data class RecordRow(
    @SerialName("record_id") val id: String,
    val rev: Int,
    val seq: Long,
    @SerialName("ciphertext") val data: String,
    @SerialName("key_version") val keyVersion: Int = 1,
)

@Serializable
private data class PushRow(@SerialName("record_id") val id: String, val saved: Boolean, val refused: Boolean = false)

// The way Postgres writes binary values.
internal fun ByteArray.toHex() = joinToString(separator = "", prefix = "\\x") { "%02x".format(it) }

internal fun String.fromHex(): ByteArray =
    removePrefix("\\x").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

/** Where Firebase can reach this phone, kept on the server so that group changes can be announced. */
interface PushRepository {
    /** Does nothing when signed out, or when the server already has [token] for this account. */
    suspend fun register(token: String)

    /** The server, or Firebase, may still know where to reach this phone. */
    val isRegistered: Boolean

    /** Tells the server not to reach this phone any more. Only works while still signed in. */
    suspend fun unregister()

    /** After Firebase itself stopped delivering to this phone. */
    fun onStopped()
}

internal class SupabasePushRepository(
    private val connection: SupabaseConnection,
    private val preferences: android.content.SharedPreferences,
) : PushRepository {

    override suspend fun register(token: String) {
        val user = connection.signedInUser() ?: return
        val known = "$user|$token"
        if (preferences.getString(KEY, null) == known) return
        try {
            connection.online { connection.client.postgrest.rpc("save_push_token", buildJsonObject { put("p_token", token) }) }
            preferences.edit { putString(KEY, known) }
        } catch (_: AccountException) {
            // Tried again the next time the app starts.
        }
    }

    override val isRegistered: Boolean get() = preferences.contains(KEY)

    override suspend fun unregister() {
        val token = preferences.getString(KEY, null)?.substringAfter('|') ?: return
        try {
            connection.online { connection.client.postgrest.rpc("forget_push_token", buildJsonObject { put("p_token", token) }) }
            onStopped()
        } catch (_: AccountException) {
            // The app asks Firebase to stop instead, which needs no account.
        }
    }

    override fun onStopped() = preferences.edit { remove(KEY) }

    private companion object {
        const val KEY = "registered"
    }
}
