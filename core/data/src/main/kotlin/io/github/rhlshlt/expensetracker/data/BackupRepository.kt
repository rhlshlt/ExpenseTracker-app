package io.github.rhlshlt.expensetracker.data

import android.content.Context
import android.database.SQLException
import androidx.core.content.edit
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.zetetic.database.sqlcipher.SQLiteDatabase

data class BackupInfo(val entryCount: Int, val newestEntry: LocalDate?)

enum class BackupProblem {
    /** Encryption makes these look the same: a wrong password, a damaged file, or some other file. */
    WrongPasswordOrFile,

    /** Made by a newer version of the app. */
    TooNew,

    /** The file could not be read or written. */
    FileFailed,
}

class BackupException(val problem: BackupProblem, cause: Throwable? = null) : Exception(problem.name, cause)

/**
 * Saves everything into one file that only opens with the user's password, and restores it.
 *
 * The file is itself an SQLCipher database, so a backup from an older version of the app is
 * upgraded by the same tested steps as the app's own database.
 */
interface BackupRepository {
    /** When a backup was last saved on this phone, or null. */
    val lastSaved: LocalDate?

    /** @throws BackupException if it fails. The backup is opened and checked before this returns. */
    suspend fun save(output: OutputStream, password: String): BackupInfo

    /**
     * Opens and checks a backup without changing anything yet.
     *
     * @throws BackupException if it cannot be restored.
     */
    suspend fun prepareRestore(input: InputStream, password: String): BackupInfo

    /** Replaces all data with the prepared backup the next time the app starts. */
    suspend fun confirmRestore()

    suspend fun cancelRestore()
}

internal class SqlCipherBackupRepository(
    private val context: Context,
    private val provider: DatabaseProvider,
    private val databaseKey: () -> ByteArray,
    private val databaseName: String = ExpenseDatabase.NAME,
) : BackupRepository, BackupFiles {

    /** A backup by hand and the weekly one use the same working files. */
    private val mutex = Mutex()
    private val preferences = context.getSharedPreferences("backup", Context.MODE_PRIVATE)
    private val transferFile = File(context.noBackupFilesDir, "transfer.backup")

    override val lastSaved: LocalDate?
        get() = preferences.getLong(LAST_SAVED, 0).takeIf { it > 0 }
            ?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }

    override suspend fun save(output: OutputStream, password: String): BackupInfo {
        val saved = export(output, password)
        preferences.edit { putLong(LAST_SAVED, System.currentTimeMillis()) }
        return saved
    }

    override suspend fun export(output: OutputStream, password: String): BackupInfo = onFiles {
        val expected = info(provider.get())
        copy(context.getDatabasePath(databaseName), databaseKey().rawKeyText(), transferFile, password.normalized())

        // A backup that cannot be opened is worse than none, so prove that this one can.
        val saved = checkedCopy(transferFile, password)
        if (saved != expected) throw BackupException(BackupProblem.FileFailed)

        output.use { out -> transferFile.inputStream().use { it.copyTo(out) } }
        saved
    }

    override suspend fun prepareRestore(input: InputStream, password: String): BackupInfo {
        val info = onFiles {
            input.use { source -> transferFile.outputStream().use { source.copyTo(it) } }
            checkedCopy(transferFile, password, keep = true)
        }
        return info
    }

    override suspend fun confirmRestore() = onFiles {
        val checked = context.getDatabasePath(CHECKED)
        // Renaming is the last step, so a half-finished restore is never picked up.
        if (!checked.renameTo(context.getDatabasePath(databaseName + PENDING))) {
            throw BackupException(BackupProblem.FileFailed)
        }
    }

    override suspend fun cancelRestore() {
        onFiles { context.deleteDatabase(CHECKED) }
    }

    /** Opens [backup] as the app would: with this phone's key, after any upgrades. */
    private suspend fun checkedCopy(backup: File, password: String, keep: Boolean = false): BackupInfo {
        context.deleteDatabase(CHECKED)
        val checked = context.getDatabasePath(CHECKED)
        var isGood = false
        try {
            copy(backup, password.normalized(), checked, databaseKey().rawKeyText())
            val database = ExpenseDatabase.open(context, databaseKey(), CHECKED)
            val info = try {
                // Sync starts afresh and compares everything; newer entries from the cloud still win.
                database.sync().clear()
                info(database)
            } finally {
                database.close()
            }
            isGood = true
            return info
        } catch (e: SQLException) {
            throw BackupException(BackupProblem.WrongPasswordOrFile, e)
        } catch (e: IllegalStateException) {
            // Room's answer to a database that is not ours.
            throw BackupException(BackupProblem.WrongPasswordOrFile, e)
        } finally {
            if (!keep || !isGood) context.deleteDatabase(CHECKED)
        }
    }

    /**
     * Copies a whole database into a new file with another key. The new file does the reading, so the
     * source is only ever read, even while the app is using it.
     */
    private fun copy(source: File, sourceKey: String, target: File, targetKey: String) {
        System.loadLibrary("sqlcipher")
        target.delete()
        target.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(target, targetKey.toByteArray(), null, null).use { database ->
            database.execSQL("ATTACH DATABASE ? AS source KEY ?", arrayOf(source.path, sourceKey))
            val version = database.rawQuery("PRAGMA source.user_version", emptyArray<String>())
                .use { if (it.moveToFirst()) it.getInt(0) else 0 }
            if (version > ExpenseDatabase.VERSION) throw BackupException(BackupProblem.TooNew)
            database.rawQuery("SELECT sqlcipher_export('main', 'source')", emptyArray<String>()).use { it.moveToFirst() }
            database.execSQL("PRAGMA main.user_version = $version")
            database.execSQL("DETACH DATABASE source")
        }
    }

    private suspend fun info(database: ExpenseDatabase): BackupInfo {
        val entries = database.transactions().observePersonal().first()
        val count = entries.size + database.groups().countExpenses() + database.loans().count()
        return BackupInfo(count, entries.firstOrNull()?.let { LocalDate.parse(it.transaction.occurredOn) })
    }

    private suspend fun <T> onFiles(block: suspend () -> T): T = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                block()
            } catch (e: IOException) {
                throw BackupException(BackupProblem.FileFailed, e)
            } finally {
                transferFile.delete()
            }
        }
    }

    /** The same letters can be typed in more than one way, so "é" must always give the same key. */
    private fun String.normalized() = Normalizer.normalize(this, Normalizer.Form.NFC)

    private fun ByteArray.rawKeyText() = toRawSqlCipherKey().toString(Charsets.US_ASCII)

    companion object {
        private const val CHECKED = "checked-backup.db"
        private const val PENDING = ".restored"
        private const val LAST_SAVED = "last-saved"

        /** Call before opening the database. Does nothing unless the user confirmed a restore. */
        fun finishRestore(context: Context, databaseName: String = ExpenseDatabase.NAME) {
            val restored = context.getDatabasePath(databaseName + PENDING)
            if (!restored.exists()) return
            val current = context.getDatabasePath(databaseName)
            // These hold recent changes to the old data and must not be mixed into the new.
            File(current.path + "-wal").delete()
            File(current.path + "-shm").delete()
            restored.renameTo(current)
        }
    }
}
