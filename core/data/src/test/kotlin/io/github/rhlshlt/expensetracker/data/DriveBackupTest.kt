package io.github.rhlshlt.expensetracker.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.rhlshlt.expensetracker.domain.RecoveryCode
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The real encryption, with Google Drive kept in memory. BackupTest covers the file inside. */
@RunWith(AndroidJUnit4::class)
class DriveBackupTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val code = RecoveryCode.create()
    private val key = AccountKey.create()
    private val drive = FakeDrive()
    private var time = TimeUnit.DAYS.toMillis(20_000)

    private inner class Phone(name: String, var accountKey: AccountKey? = key) : BackupFiles, BackupAccount {
        var contents = "Dinner"
        var restored: String? = null
        var canReachServer = true
        val repository = EncryptedDriveBackupRepository(
            this,
            drive,
            this,
            context.getSharedPreferences(name, Context.MODE_PRIVATE),
        ) { time }

        override suspend fun export(output: OutputStream, password: String): BackupInfo {
            output.write("$password|$contents".toByteArray())
            return BackupInfo(if (contents.isEmpty()) 0 else 1, null)
        }

        override suspend fun prepareRestore(input: InputStream, password: String): BackupInfo {
            val (expected, text) = input.readBytes().decodeToString().split("|")
            assertEquals(expected, password)
            restored = text
            return BackupInfo(1, null)
        }

        override suspend fun email() = "asha@example.com"
        override suspend fun key() = accountKey
        override suspend fun lockedKey() =
            if (canReachServer) LockedAccountKey("asha", key.lockedWith(code, "asha").toHex()) else null

        suspend fun state() = repository.status.first().state
        suspend fun daily(days: Int) = repeat(days) {
            time += TimeUnit.DAYS.toMillis(1)
            drive.time = time
            repository.backUpIfDue()
        }
    }

    private suspend fun problem(block: suspend () -> Unit): DriveProblem = try {
        block()
        throw AssertionError("This should have failed")
    } catch (e: DriveException) {
        e.problem
    }

    @Test
    fun `a backup is made every week and the last four are kept`() = runBlocking {
        val phone = Phone("weekly")
        phone.daily(10)
        assertTrue("nothing before it is turned on", drive.files.isEmpty())

        phone.repository.turnOn()
        assertEquals(DriveState.On, phone.state())
        phone.daily(6)
        assertEquals(1, drive.uploads)
        phone.daily(1)
        assertEquals(2, drive.uploads)
        phone.daily(70)

        assertEquals(12, drive.uploads)
        assertEquals(4, drive.files.size)
        phone.contents = "Newest"
        phone.repository.turnOn()
        phone.repository.prepareRestore(phone.repository.backups().first().id)
        assertEquals("Newest", phone.restored)

        phone.repository.turnOff()
        phone.daily(20)
        assertEquals(13, drive.uploads)
    }

    @Test
    fun `an empty phone never replaces older backups by itself`() = runBlocking {
        val phone = Phone("empty")
        phone.repository.turnOn()
        phone.contents = ""
        phone.daily(60)

        assertEquals(1, drive.uploads)
    }

    @Test
    fun `a new phone restores with only Drive and the recovery code`() = runBlocking {
        Phone("old").repository.turnOn()
        val new = Phone("new", accountKey = null)
        val id = new.repository.backups().single().id
        assertEquals(DriveState.NoAccount, new.state())

        assertEquals(DriveProblem.NeedsCode, problem { new.repository.prepareRestore(id) })
        assertEquals(DriveProblem.WrongCode, problem { new.repository.prepareRestore(id, RecoveryCode.create()) })
        assertNull(new.restored)
        new.repository.prepareRestore(id, code)
        assertEquals("Dinner", new.restored)
    }

    @Test
    fun `a phone with another account key also needs the code`() = runBlocking {
        Phone("first").repository.turnOn()
        val other = Phone("second", accountKey = AccountKey.create())
        val id = other.repository.backups().single().id

        assertEquals(DriveProblem.NeedsCode, problem { other.repository.prepareRestore(id) })
        other.repository.prepareRestore(id, code)
        assertEquals("Dinner", other.restored)
    }

    @Test
    fun `when permission ends the user is told once and everything continues after agreeing`() = runBlocking {
        val phone = Phone("permission")
        phone.repository.turnOn()
        drive.hasPermission = false
        phone.daily(9)

        assertEquals(DriveState.NeedsPermission, phone.state())
        assertNotNull(phone.repository.permission())
        assertTrue(phone.repository.shouldTellAboutPermission())
        phone.daily(1)
        assertFalse(phone.repository.shouldTellAboutPermission())

        drive.hasPermission = true
        phone.repository.turnOn()
        assertEquals(DriveState.On, phone.state())
        drive.hasPermission = false
        phone.daily(9)
        assertTrue("told again the next time", phone.repository.shouldTellAboutPermission())
    }

    @Test
    fun `an outdated token is replaced without asking`() = runBlocking {
        val phone = Phone("token")
        phone.repository.turnOn()
        drive.acceptedToken = "token-2"
        phone.repository.turnOn()

        assertEquals(2, drive.uploads)
        assertEquals(DriveState.On, phone.state())
    }

    @Test
    fun `failing once is made up for the next day and keeps the old backups`() = runBlocking {
        val phone = Phone("offline")
        phone.repository.turnOn()
        drive.isOffline = true
        phone.daily(8)
        drive.isOffline = false
        phone.canReachServer = false
        phone.daily(1)
        assertEquals(1, drive.files.size)

        phone.canReachServer = true
        phone.daily(1)
        assertEquals(2, drive.files.size)
    }

    @Test
    fun `turning on fails visibly`() = runBlocking {
        val phone = Phone("visible")
        drive.isOffline = true
        assertEquals(DriveProblem.Offline, problem { phone.repository.turnOn() })
        assertEquals(DriveState.Off, phone.state())
        phone.accountKey = null
        assertEquals(DriveProblem.NoAccount, problem { phone.repository.turnOn() })
    }

    @Test
    fun `damaged and foreign files are refused`() = runBlocking {
        val phone = Phone("damaged")
        phone.repository.turnOn()
        val (id, good) = drive.files.entries.single().let { it.key to it.value.second }
        val hugeHeader = good.copyOf().also { it[8] = 0x7F }
        val brokenHeader = good.copyOf().also { it[12] = 0 }

        for (bytes in listOf(ByteArray(0), ByteArray(500) { 7 }, good.copyOf(20), hugeHeader, brokenHeader)) {
            drive.files[id] = drive.files.getValue(id).first to bytes
            val failure = runCatching { phone.repository.prepareRestore(id) }.exceptionOrNull()
            assertEquals(BackupProblem.WrongPasswordOrFile, (failure as BackupException).problem)
        }
    }

    private inner class FakeDrive : Drive {
        val files = linkedMapOf<String, Pair<Instant, ByteArray>>()
        var uploads = 0
        var time = this@DriveBackupTest.time
        var hasPermission = true
        var isOffline = false
        var acceptedToken = "token-1"
        private var savedToken = "token-1"

        override suspend fun authorize(email: String?): DriveGrant =
            if (hasPermission) {
                DriveGrant.Token(savedToken)
            } else {
                DriveGrant.Ask(PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE))
            }

        override suspend fun forget(token: String) {
            savedToken = acceptedToken
        }

        private fun check(token: String) {
            if (isOffline) throw DriveException(DriveProblem.Offline)
            if (token != acceptedToken) throw DriveException(DriveProblem.NeedsPermission)
        }

        override suspend fun list(token: String): List<DriveBackup> {
            check(token)
            return files.map { DriveBackup(it.key, it.value.first) }
        }

        override suspend fun upload(token: String, name: String, contents: ByteArray) {
            check(token)
            uploads++
            files["file-$uploads"] = Instant.ofEpochMilli(time + uploads) to contents
        }

        override suspend fun download(token: String, id: String): ByteArray {
            check(token)
            return files.getValue(id).second
        }

        var keyFile: ByteArray? = null

        override suspend fun readKeyFile(token: String): ByteArray? {
            check(token)
            return keyFile
        }

        override suspend fun writeKeyFile(token: String, contents: ByteArray) {
            check(token)
            keyFile = contents
        }

        override suspend fun deleteKeyFile(token: String) {
            check(token)
            keyFile = null
        }

        override suspend fun delete(token: String, id: String) {
            check(token)
            files.remove(id)
        }
    }
}
