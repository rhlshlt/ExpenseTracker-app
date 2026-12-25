package io.github.rhlshlt.expensetracker.data

import android.app.PendingIntent
import android.content.SharedPreferences
import android.util.Base64
import androidx.core.content.edit
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
import io.github.rhlshlt.expensetracker.domain.RecoveryCode
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

sealed interface AccountStatus {
    data object Loading : AccountStatus
    data object SignedOut : AccountStatus
    /**
     * [keyInDrive]: a new phone needs only the Google account, no recovery code. [name] is the full
     * name in the Google account, if it has one.
     */
    data class SignedIn(
        val email: String,
        val keys: KeyStatus,
        val keyInDrive: Boolean = false,
        val name: String? = null,
    ) : AccountStatus
}

enum class KeyStatus {
    /** Not known yet, for example because the phone is offline. Call [AccountRepository.checkKeys]. */
    Unknown,

    /** A new account: keep the key in Google Drive, or save a recovery code. */
    NeedsNewCode,

    /** The account was set up on another phone: Google Drive, the other phone or the recovery code unlocks it. */
    NeedsExistingCode,
    Ready,
}

enum class AccountProblem {
    Offline,
    Rejected,

    /** Text that is not a code from the "Use your other phone" screen. */
    NotATransfer,

    /** Google has to be asked for the Drive permission first: see [AccountRepository.drivePermission]. */
    NeedsDrive,

    /** Every place for an account with sync is taken. The app still works on this phone. */
    SyncFull,

    /** What an account may store on the server is used up. */
    SpaceFull,
}

class AccountException(val problem: AccountProblem, cause: Throwable? = null) : Exception(problem.name, cause)

/** Signing in is optional. Everything personal works without it. */
interface AccountRepository {
    val status: Flow<AccountStatus>

    /** [idToken] comes from Google. [nonce] proves it was made for this one attempt. */
    suspend fun signIn(idToken: String, nonce: String)
    suspend fun checkKeys()

    /**
     * An invitation the user opened before having an account. Places are kept for invited people, so it
     * is shown to the server when the account is set up. Forgotten when the app is closed.
     */
    fun rememberInvitation(link: String)

    /** Sets up a new account, or replaces the recovery code of one that is ready. */
    suspend fun useNewCode(code: RecoveryCode)

    /** False if [code] is not the one for this account. */
    suspend fun unlock(code: RecoveryCode): Boolean

    /** What to show the user before Google allows the app's hidden Drive folder, or null if it already does. */
    suspend fun drivePermission(): PendingIntent?

    /**
     * Sets up a new account, or moves a ready one, so its key opens with the Google account alone: a
     * hidden code goes to Google Drive, and any old recovery code stops working.
     *
     * @throws AccountException with [AccountProblem.NeedsDrive] without the Drive permission
     */
    suspend fun keepInDrive()

    /** False if Google Drive holds nothing that opens this account's key. */
    suspend fun unlockFromDrive(): Boolean

    /**
     * Entries on this phone stay. So does the account key, unless [removeKeys]: signing in again then
     * needs no recovery code. Removing it is for a phone that is sold or lent.
     */
    suspend fun signOut(removeKeys: Boolean = false)

    /** On a new phone: a code to show as a QR code, for a phone of the same account to scan. */
    suspend fun startTransfer(): String

    /** On the new phone: true once the key arrived and this phone is unlocked, false while waiting. */
    suspend fun takeTransfer(): Boolean

    /** On a phone that is ready: sends its key, locked, to the new phone that shows [code]. */
    suspend fun sendTransfer(code: String)

    /** Deletes the account and everything it has on the server. Entries on this phone stay. */
    suspend fun deleteAccount()
}

internal class SupabaseAccountRepository(
    private val connection: SupabaseConnection,
    private val drive: Drive,
    /** Remembers whether the key is kept in Drive. Only for what the screens show. */
    private val preferences: SharedPreferences,
    /** Lets this phone sync with a new account after the old one is deleted. */
    private val forgetSync: suspend () -> Unit,
    /** Stops messages about this account's groups. */
    private val stopPush: suspend () -> Unit,
) : AccountRepository {

    private val client get() = connection.client
    private val keys = MutableStateFlow(KeyStatus.Unknown)
    private val keyInDrive = MutableStateFlow(preferences.getBoolean(KEY_IN_DRIVE, false))
    private val driveKey = DriveKey(drive)

    /** The transfer this phone started, with its one-time key. Kept in memory only. */
    private var transfer: Pair<String, AccountKey>? = null

    private var invitation: InviteCode? = null

    override val status: Flow<AccountStatus> = flow {
        emitAll(
            combine(client.auth.sessionStatus, keys, keyInDrive) { session, keys, inDrive ->
                when (session) {
                    SessionStatus.Initializing -> AccountStatus.Loading
                    is SessionStatus.NotAuthenticated -> AccountStatus.SignedOut
                    // Offline for a while: still signed in, the session is renewed later.
                    is SessionStatus.Authenticated, is SessionStatus.RefreshFailure -> {
                        val user = client.auth.currentUserOrNull()
                        val name = (user?.userMetadata?.get("full_name") as? JsonPrimitive)?.contentOrNull
                        AccountStatus.SignedIn(user?.email.orEmpty(), keys, inDrive, name)
                    }
                }
            },
        )
    }.flowOn(Dispatchers.IO)

    override suspend fun signIn(idToken: String, nonce: String) {
        connection.online {
            client.auth.signInWith(IDToken) {
                this.idToken = idToken
                provider = Google
                this.nonce = nonce
            }
        }
        checkKeys()
    }

    override suspend fun checkKeys() = connection.online {
        val stored = connection.storedKeys()
        val local = connection.accountKey()
        keys.value = when {
            stored == null -> KeyStatus.NeedsNewCode
            local != null && local.publicKey.contentEquals(stored.publicKey.fromHex()) -> KeyStatus.Ready
            else -> KeyStatus.NeedsExistingCode
        }
    }

    override fun rememberInvitation(link: String) {
        invitation = InviteCode.parse(link)
    }

    override suspend fun useNewCode(code: RecoveryCode) = connection.online {
        val key = if (keys.value == KeyStatus.Ready) {
            connection.accountKey() ?: throw AccountException(AccountProblem.Rejected)
        } else {
            AccountKey.create()
        }
        // The server first: a key that exists only on this phone could never be recovered.
        sendKeys(key, code, connection.userId())
        connection.saveAccountKey(key)
        keys.value = KeyStatus.Ready
        // The hidden code in Drive no longer opens anything; it goes so nobody wonders about it.
        if (keyInDrive.value) removeDriveFile()
        setKeyInDrive(false)
    }

    override suspend fun unlock(code: RecoveryCode): Boolean = connection.online {
        val stored = connection.storedKeys() ?: throw AccountException(AccountProblem.Rejected)
        val key = AccountKey.unlock(stored.lockedPrivateKey.fromHex(), code, connection.userId()) ?: return@online false
        connection.saveAccountKey(key)
        keys.value = KeyStatus.Ready
        setKeyInDrive(false)
        true
    }

    override suspend fun drivePermission(): PendingIntent? = withContext(Dispatchers.IO) {
        when (val grant = driveCall { drive.authorize(client.auth.currentUserOrNull()?.email) }) {
            is DriveGrant.Ask -> grant.question
            is DriveGrant.Token -> null
        }
    }

    override suspend fun keepInDrive() = connection.online {
        val key = when (keys.value) {
            KeyStatus.Ready -> connection.accountKey() ?: throw AccountException(AccountProblem.Rejected)
            KeyStatus.NeedsNewCode -> AccountKey.create()
            // Another phone made the key: it has to be unlocked here first, never replaced.
            else -> throw AccountException(AccountProblem.Rejected)
        }
        val userId = connection.userId()
        val hidden = RecoveryCode.create()
        // Drive first: the server must never hold a key locked with a code that is nowhere.
        driveCall { driveKey.save(token(), userId, hidden) }
        try {
            sendKeys(key, hidden, userId)
        } catch (e: RestException) {
            // There is no account, so a code for it would only be left lying in Drive.
            if (accountProblem(e) == AccountProblem.SyncFull) removeDriveFile()
            throw e
        }
        connection.saveAccountKey(key)
        keys.value = KeyStatus.Ready
        setKeyInDrive(true)
    }

    private suspend fun sendKeys(key: AccountKey, code: RecoveryCode, userId: String) {
        client.postgrest.rpc(
            "save_account_keys",
            buildJsonObject {
                put("p_public_key", key.publicKey.toHex())
                put("p_wrapped_private_key", key.lockedWith(code, userId).toHex())
                invitation?.takeIf { keys.value == KeyStatus.NeedsNewCode }?.let {
                    put("p_invite", it.id)
                    put("p_token", it.token.toHex())
                }
            },
        )
    }

    override suspend fun unlockFromDrive(): Boolean = connection.online {
        val stored = connection.storedKeys() ?: throw AccountException(AccountProblem.Rejected)
        val userId = connection.userId()
        val hidden = driveCall { driveKey.read(token(), userId) } ?: return@online false
        val key = AccountKey.unlock(stored.lockedPrivateKey.fromHex(), hidden, userId) ?: return@online false
        connection.saveAccountKey(key)
        keys.value = KeyStatus.Ready
        setKeyInDrive(true)
        true
    }

    override suspend fun signOut(removeKeys: Boolean) = withContext(Dispatchers.IO) {
        // Before the session is gone, but a slow connection must not keep anyone signed in.
        withTimeoutOrNull(STOP_PUSH_MILLIS) { stopPush() }
        try {
            client.auth.signOut()
        } catch (_: Exception) {
            client.auth.clearSession() // offline: this phone is signed out all the same
        }
        if (removeKeys) forget() else keys.value = KeyStatus.Unknown
    }

    override suspend fun startTransfer(): String = connection.online {
        val id = UUID.randomUUID().toString()
        val oneTime = AccountKey.create()
        client.postgrest.rpc(
            "start_transfer",
            buildJsonObject {
                put("p_id", id)
                put("p_public_key", oneTime.publicKey.toHex())
            },
        )
        transfer = id to oneTime
        TransferCode(id, oneTime.publicKey).toText()
    }

    override suspend fun takeTransfer(): Boolean = connection.online {
        val (id, oneTime) = transfer ?: throw AccountException(AccountProblem.Rejected)
        val answer = client.postgrest.rpc("take_transfer", buildJsonObject { put("p_id", id) }).data.trim()
        if (answer == "null" || answer.isEmpty()) return@online false
        val locked = Json.decodeFromString(String.serializer(), answer).fromHex()
        val key = oneTime.unlock(locked)?.let { bytes ->
            try {
                AccountKey.fromBytes(bytes)
            } catch (_: Exception) {
                null
            }
        }
        // It must be this account's key, which the server also has, locked with the recovery code.
        val stored = connection.storedKeys()
        if (key == null || stored == null || !key.publicKey.contentEquals(stored.publicKey.fromHex())) {
            throw AccountException(AccountProblem.Rejected)
        }
        connection.saveAccountKey(key)
        transfer = null
        keys.value = KeyStatus.Ready
        true
    }

    override suspend fun sendTransfer(code: String) {
        val target = TransferCode.parse(code) ?: throw AccountException(AccountProblem.NotATransfer)
        connection.online {
            val key = connection.accountKey() ?: throw AccountException(AccountProblem.Rejected)
            client.postgrest.rpc(
                "complete_transfer",
                buildJsonObject {
                    put("p_id", target.id)
                    put("p_locked_key", AccountKey.lockFor(target.publicKey, key.toBytes()).toHex())
                },
            )
        }
    }

    override suspend fun deleteAccount() {
        connection.online { client.postgrest.rpc("delete_my_account") }
        removeDriveFile()
        withContext(Dispatchers.IO) {
            client.auth.clearSession()
            forget()
            forgetSync()
        }
    }

    private fun forget() {
        connection.forgetAccountKey()
        keys.value = KeyStatus.Unknown
        setKeyInDrive(false)
    }

    private fun setKeyInDrive(value: Boolean) {
        preferences.edit { putBoolean(KEY_IN_DRIVE, value) }
        keyInDrive.value = value
    }

    private suspend fun token(): String = when (val grant = drive.authorize(client.auth.currentUserOrNull()?.email)) {
        is DriveGrant.Token -> grant.value
        is DriveGrant.Ask -> throw AccountException(AccountProblem.NeedsDrive)
    }

    /** Only if Google allows it without asking. A file left behind opens nothing on its own. */
    private suspend fun removeDriveFile() {
        try {
            driveCall { driveKey.delete(token()) }
        } catch (_: AccountException) {
            // Left for now.
        }
    }

    private suspend fun <T> driveCall(block: suspend () -> T): T = try {
        block()
    } catch (e: DriveException) {
        throw AccountException(
            when (e.problem) {
                DriveProblem.Offline -> AccountProblem.Offline
                DriveProblem.NeedsPermission -> AccountProblem.NeedsDrive
                else -> AccountProblem.Rejected
            },
            e,
        )
    }

    private companion object {
        const val KEY_IN_DRIVE = "key-in-drive"
        const val STOP_PUSH_MILLIS = 5_000L
    }
}

/** What the new phone shows: the transfer and its one-time public key. Never anything secret. */
internal class TransferCode(val id: String, val publicKey: ByteArray) {
    fun toText() = "$PREFIX${id.replace("-", "")}.${Base64.encodeToString(publicKey, URL_SAFE)}"

    companion object {
        private const val PREFIX = "evenup-phone:"
        private const val URL_SAFE = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        private val CODE = Regex("""^evenup-phone:([0-9a-f]{32})\.([A-Za-z0-9_-]{40,1400})$""")

        fun parse(text: String): TransferCode? {
            val match = CODE.matchEntire(text.trim()) ?: return null
            val hex = match.groupValues[1]
            val id = "${hex.take(8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.drop(20)}"
            val key = try {
                Base64.decode(match.groupValues[2], URL_SAFE)
            } catch (_: IllegalArgumentException) {
                return null
            }
            return TransferCode(id, key)
        }
    }
}
