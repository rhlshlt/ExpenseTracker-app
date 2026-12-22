package io.github.rhlshlt.expensetracker.data

import android.app.PendingIntent
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.rhlshlt.expensetracker.domain.RecoveryCode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

enum class DriveState {
    /** Backups are locked with the account key, so an account has to be set up first. */
    NoAccount,
    Off,
    On,

    /** Turned on, but Google wants the user to agree again. Nothing is backed up until then. */
    NeedsPermission,
}

data class DriveStatus(val state: DriveState, val lastSavedAt: Long?)

data class DriveBackup(val id: String, val savedAt: Instant)

enum class DriveProblem {
    Offline,
    NeedsPermission,

    /** Google refused, for example because Drive is not enabled for this app. */
    Rejected,
    DriveFull,
    NoAccount,

    /** This phone does not have the account key, so the recovery code is needed. */
    NeedsCode,
    WrongCode,
}

class DriveException(val problem: DriveProblem, cause: Throwable? = null) : Exception(problem.name, cause)

/**
 * Keeps the last few backups in a part of the user's Google Drive that only this app can see.
 *
 * A backup can be opened with Google Drive and the recovery code alone, so it still works if this
 * app's own server is gone. Google cannot read it.
 */
interface DriveBackupRepository {
    val status: Flow<DriveStatus>

    /** The question Google wants to ask first, or null if the user already agreed. */
    suspend fun permission(): PendingIntent?

    /** Saves a backup now and every week from now on. */
    suspend fun turnOn()

    /** Existing backups stay in Drive. */
    suspend fun turnOff()

    /** Called every day. Failures are not reported, because the next day brings another try. */
    suspend fun backUpIfDue()

    /** True once each time Google starts asking for permission again. */
    suspend fun shouldTellAboutPermission(): Boolean

    /** Newest first. */
    suspend fun backups(): List<DriveBackup>

    /**
     * Like [BackupRepository.prepareRestore], which also has the functions to confirm or cancel.
     *
     * @throws DriveException with [DriveProblem.NeedsCode] if [code] is needed and missing.
     */
    suspend fun prepareRestore(id: String, code: RecoveryCode? = null): BackupInfo
}

/** Makes and checks backup files. */
internal interface BackupFiles {
    suspend fun export(output: OutputStream, password: String): BackupInfo
    suspend fun prepareRestore(input: InputStream, password: String): BackupInfo
}

/** The account key as the server has it, which only opens with the recovery code. */
@Serializable
internal data class LockedAccountKey(val userId: String, val key: String)

internal interface BackupAccount {
    suspend fun email(): String?
    suspend fun key(): AccountKey?
    suspend fun lockedKey(): LockedAccountKey?
}

internal sealed interface DriveGrant {
    class Token(val value: String) : DriveGrant
    class Ask(val question: PendingIntent) : DriveGrant
}

/** Google Drive itself, so the rest can be tested without it. */
internal interface Drive {
    suspend fun authorize(email: String?): DriveGrant

    /** Makes the next [authorize] fetch a new token. */
    suspend fun forget(token: String)

    /** @throws DriveException with [DriveProblem.NeedsPermission] if the token is no longer accepted. */
    suspend fun list(token: String): List<DriveBackup>
    suspend fun upload(token: String, name: String, contents: ByteArray)
    suspend fun download(token: String, id: String): ByteArray
    suspend fun delete(token: String, id: String)

    /** The one file that unlocks the account key with the server, or null. Never in [list]. */
    suspend fun readKeyFile(token: String): ByteArray?

    /** Replaces the key file. */
    suspend fun writeKeyFile(token: String, contents: ByteArray)
    suspend fun deleteKeyFile(token: String)
}

internal class EncryptedDriveBackupRepository(
    private val files: BackupFiles,
    private val drive: Drive,
    private val account: BackupAccount,
    private val preferences: SharedPreferences,
    private val now: () -> Long = System::currentTimeMillis,
) : DriveBackupRepository {

    private val mutex = Mutex()
    private val changes = MutableStateFlow(0)

    override val status: Flow<DriveStatus> = changes.map {
        val state = when {
            account.key() == null -> DriveState.NoAccount
            !preferences.getBoolean(IS_ON, false) -> DriveState.Off
            preferences.getBoolean(NEEDS_PERMISSION, false) -> DriveState.NeedsPermission
            else -> DriveState.On
        }
        DriveStatus(state, lastSaved())
    }.flowOn(Dispatchers.IO)

    override suspend fun permission(): PendingIntent? = withContext(Dispatchers.IO) {
        when (val grant = drive.authorize(account.email())) {
            is DriveGrant.Ask -> grant.question
            is DriveGrant.Token -> null
        }
    }

    override suspend fun turnOn() = working {
        save(allowEmpty = true)
        change { putBoolean(IS_ON, true) }
    }

    override suspend fun turnOff() = working {
        change {
            putBoolean(IS_ON, false)
            putBoolean(NEEDS_PERMISSION, false)
            putBoolean(WAS_TOLD, false)
        }
    }

    override suspend fun backUpIfDue() = working {
        val age = now() - (lastSaved() ?: 0)
        // A negative age means the phone's clock was wrong at some point.
        if (!preferences.getBoolean(IS_ON, false) || age in 0 until INTERVAL) return@working
        try {
            save(allowEmpty = false)
        } catch (_: DriveException) {
            // Tried again tomorrow.
        } catch (_: BackupException) {
            // The same.
        }
    }

    override suspend fun shouldTellAboutPermission(): Boolean = working {
        val shouldTell = preferences.getBoolean(NEEDS_PERMISSION, false) && !preferences.getBoolean(WAS_TOLD, false)
        if (shouldTell) change { putBoolean(WAS_TOLD, true) }
        shouldTell
    }

    override suspend fun backups(): List<DriveBackup> = working { withToken { newestFirst(it) } }

    override suspend fun prepareRestore(id: String, code: RecoveryCode?): BackupInfo = working {
        val sealed = SealedBackup.parse(withToken { drive.download(it, id) })
            ?: throw BackupException(BackupProblem.WrongPasswordOrFile)
        val password = account.key()?.let(sealed::password) ?: run {
            if (code == null) throw DriveException(DriveProblem.NeedsCode)
            val key = AccountKey.unlock(sealed.owner.key.fromHex(), code, sealed.owner.userId)
            key?.let(sealed::password) ?: throw DriveException(DriveProblem.WrongCode)
        }
        files.prepareRestore(ByteArrayInputStream(sealed.file), password)
    }

    private suspend fun save(allowEmpty: Boolean) {
        val key = account.key() ?: throw DriveException(DriveProblem.NoAccount)
        val owner = account.lockedKey() ?: throw DriveException(DriveProblem.Offline)
        val password = ByteArray(32).also(SecureRandom()::nextBytes).toHex()
        val file = ByteArrayOutputStream()
        val info = files.export(file, password)
        // A phone that was just set up must not push older, useful backups out.
        if (info.entryCount == 0 && !allowEmpty) return
        val contents = SealedBackup(owner, key.lock(password.toByteArray()).toHex(), file.toByteArray()).toBytes()

        withToken { token ->
            drive.upload(token, "expenses-${LocalDate.now()}.backup", contents)
        }
        change {
            putLong(LAST_SAVED, now())
            putBoolean(NEEDS_PERMISSION, false)
            putBoolean(WAS_TOLD, false)
        }
        // Only now that the new one is safe. If this fails, the next backup cleans up.
        try {
            withToken { token -> newestFirst(token).drop(KEPT).forEach { drive.delete(token, it.id) } }
        } catch (_: DriveException) {
            return
        }
    }

    private suspend fun newestFirst(token: String) = drive.list(token).sortedByDescending { it.savedAt }

    /** Tokens last about an hour, so a saved one may have just run out. That is worth a second try. */
    private suspend fun <T> withToken(block: suspend (String) -> T): T {
        val first = token()
        return try {
            block(first)
        } catch (e: DriveException) {
            if (e.problem != DriveProblem.NeedsPermission) throw e
            drive.forget(first)
            try {
                block(token())
            } catch (again: DriveException) {
                if (again.problem == DriveProblem.NeedsPermission) needsPermission()
                throw again
            }
        }
    }

    private suspend fun token(): String = when (val grant = drive.authorize(account.email())) {
        is DriveGrant.Token -> grant.value
        is DriveGrant.Ask -> {
            needsPermission()
            throw DriveException(DriveProblem.NeedsPermission)
        }
    }

    private fun needsPermission() = change { putBoolean(NEEDS_PERMISSION, true) }

    private fun lastSaved() = preferences.getLong(LAST_SAVED, 0).takeIf { it > 0 }

    private fun change(edit: SharedPreferences.Editor.() -> Unit) {
        preferences.edit { edit() }
        changes.update { it + 1 }
    }

    private suspend fun <T> working(block: suspend () -> T): T =
        mutex.withLock { withContext(Dispatchers.IO) { block() } }

    private companion object {
        const val IS_ON = "is-on"
        const val NEEDS_PERMISSION = "needs-permission"
        const val WAS_TOLD = "was-told"
        const val LAST_SAVED = "last-saved"
        const val KEPT = 4

        /** A week, less half a day because the daily check never runs at exactly the same time. */
        val INTERVAL = TimeUnit.DAYS.toMillis(7) - TimeUnit.HOURS.toMillis(12)
    }
}

/**
 * A backup file together with what is needed to open it: its password, locked with the account key,
 * and the account key, locked with the recovery code.
 */
internal class SealedBackup(val owner: LockedAccountKey, private val lockedPassword: String, val file: ByteArray) {

    /** Null if [key] belongs to another account. */
    fun password(key: AccountKey): String? = key.unlock(lockedPassword.fromHex())?.decodeToString()

    fun toBytes(): ByteArray {
        val header = json.encodeToString(Header.serializer(), Header(1, owner, lockedPassword)).toByteArray()
        return ByteBuffer.allocate(MARK.size + Int.SIZE_BYTES + header.size + file.size)
            .put(MARK).putInt(header.size).put(header).put(file).array()
    }

    @Serializable
    private data class Header(val v: Int, val owner: LockedAccountKey, val password: String)

    companion object {
        private val MARK = "ETBACKUP".toByteArray()
        private val json = Json { ignoreUnknownKeys = true }

        /** Null if it is damaged or something else. */
        fun parse(bytes: ByteArray): SealedBackup? {
            val buffer = ByteBuffer.wrap(bytes)
            if (bytes.size < MARK.size + Int.SIZE_BYTES) return null
            if (!ByteArray(MARK.size).also(buffer::get).contentEquals(MARK)) return null
            val size = buffer.getInt()
            if (size !in 1..buffer.remaining()) return null
            val text = ByteArray(size).also(buffer::get).decodeToString()
            val header = try {
                json.decodeFromString(Header.serializer(), text)
            } catch (_: SerializationException) {
                return null
            }
            if (header.v > 1) throw BackupException(BackupProblem.TooNew)
            return SealedBackup(header.owner, header.password, ByteArray(buffer.remaining()).also(buffer::get))
        }
    }
}
