package io.github.rhlshlt.expensetracker.data

import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.postgrest
import io.github.rhlshlt.expensetracker.domain.RecoveryCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

sealed interface AccountStatus {
    data object Loading : AccountStatus
    data object SignedOut : AccountStatus
    data class SignedIn(val email: String, val keys: KeyStatus) : AccountStatus
}

enum class KeyStatus {
    /** Not known yet, for example because the phone is offline. Call [AccountRepository.checkKeys]. */
    Unknown,

    /** A new account. The user has to save a recovery code. */
    NeedsNewCode,

    /** The account was set up on another phone. Its recovery code is needed here. */
    NeedsExistingCode,
    Ready,
}

enum class AccountProblem { Offline, Rejected }

class AccountException(val problem: AccountProblem, cause: Throwable? = null) : Exception(problem.name, cause)

/** Signing in is optional. Everything personal works without it. */
interface AccountRepository {
    val status: Flow<AccountStatus>

    /** [idToken] comes from Google. [nonce] proves it was made for this one attempt. */
    suspend fun signIn(idToken: String, nonce: String)
    suspend fun checkKeys()

    /** Sets up a new account, or replaces the recovery code of one that is ready. */
    suspend fun useNewCode(code: RecoveryCode)

    /** False if [code] is not the one for this account. */
    suspend fun unlock(code: RecoveryCode): Boolean

    /** Entries on this phone stay. */
    suspend fun signOut()

    /** Deletes the account and everything it has on the server. Entries on this phone stay. */
    suspend fun deleteAccount()
}

internal class SupabaseAccountRepository(
    private val connection: SupabaseConnection,
    /** Lets this phone sync with a new account after the old one is deleted. */
    private val forgetSync: suspend () -> Unit,
) : AccountRepository {

    private val client get() = connection.client
    private val keys = MutableStateFlow(KeyStatus.Unknown)

    override val status: Flow<AccountStatus> = flow {
        emitAll(
            combine(client.auth.sessionStatus, keys) { session, keys ->
                when (session) {
                    SessionStatus.Initializing -> AccountStatus.Loading
                    is SessionStatus.NotAuthenticated -> AccountStatus.SignedOut
                    // Offline for a while: still signed in, the session is renewed later.
                    is SessionStatus.Authenticated, is SessionStatus.RefreshFailure ->
                        AccountStatus.SignedIn(client.auth.currentUserOrNull()?.email.orEmpty(), keys)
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

    override suspend fun useNewCode(code: RecoveryCode) = connection.online {
        val key = if (keys.value == KeyStatus.Ready) {
            connection.accountKey() ?: throw AccountException(AccountProblem.Rejected)
        } else {
            AccountKey.create()
        }
        // The server first: a key that exists only on this phone could never be recovered.
        client.postgrest.rpc(
            "save_account_keys",
            buildJsonObject {
                put("p_public_key", key.publicKey.toHex())
                put("p_wrapped_private_key", key.lockedWith(code, connection.userId()).toHex())
            },
        )
        connection.saveAccountKey(key)
        keys.value = KeyStatus.Ready
    }

    override suspend fun unlock(code: RecoveryCode): Boolean = connection.online {
        val stored = connection.storedKeys() ?: throw AccountException(AccountProblem.Rejected)
        val key = AccountKey.unlock(stored.lockedPrivateKey.fromHex(), code, connection.userId()) ?: return@online false
        connection.saveAccountKey(key)
        keys.value = KeyStatus.Ready
        true
    }

    override suspend fun signOut() = withContext(Dispatchers.IO) {
        try {
            client.auth.signOut()
        } catch (_: Exception) {
            client.auth.clearSession() // offline: this phone is signed out all the same
        }
        forget()
    }

    override suspend fun deleteAccount() {
        connection.online { client.postgrest.rpc("delete_my_account") }
        withContext(Dispatchers.IO) {
            client.auth.clearSession()
            forget()
            forgetSync()
        }
    }

    private fun forget() {
        connection.forgetAccountKey()
        keys.value = KeyStatus.Unknown
    }
}
