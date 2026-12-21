package io.github.rhlshlt.expensetracker.data

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val phone = Phone("phone.db", key = 1)
    private val otherPhone = Phone("other.db", key = 2)

    /** A separate database with its own key, as on another phone. */
    private inner class Phone(val name: String, key: Byte) {
        private val keyBytes = ByteArray(32) { key }
        private var open: ExpenseDatabase? = null
        private var provider = newProvider()
        val entries get() = RoomPersonalRepository(provider)
        val backups get() = SqlCipherBackupRepository(context, provider, { keyBytes }, name)

        private fun newProvider() = DatabaseProvider("Cash") {
            SqlCipherBackupRepository.finishRestore(context, name)
            ExpenseDatabase.open(context, keyBytes, name).also { open = it }
        }

        fun restartApp() {
            open?.close()
            provider = newProvider()
        }

        suspend fun add(id: String, text: String) = entries.saveEntry(
            Entry(id, EntryType.Expense, "cash", null, 840_50, "system:food", text, DATE, listOf("Goa")),
        )

        suspend fun texts() = entries.entries.first().map { it.description }

        suspend fun backup(password: String = PASSWORD) =
            ByteArrayOutputStream().also { backups.save(it, password) }.toByteArray()

        fun delete() {
            open?.close()
            context.deleteDatabase(name)
            context.getDatabasePath("$name.restored").delete()
        }
    }

    @Before
    @After
    fun cleanUp() {
        phone.delete()
        otherPhone.delete()
        context.deleteDatabase("checked-backup.db")
    }

    @Test
    fun backupRestoresEverythingOnAnotherPhone() = runBlocking {
        phone.add("a", "Dinner")
        phone.add("b", "Taxi")
        phone.entries.deleteEntry("b")
        val original = phone.entries.entries.first().single()
        val file = phone.backup()
        otherPhone.add("z", "Old data")

        val info = otherPhone.backups.prepareRestore(ByteArrayInputStream(file), PASSWORD)
        assertEquals(BackupInfo(1, DATE), info)
        assertEquals("nothing changes before confirming", listOf("Old data"), otherPhone.texts())

        otherPhone.backups.confirmRestore()
        otherPhone.restartApp()

        assertEquals(original, otherPhone.entries.entries.first().single())
        assertEquals("b", otherPhone.entries.deletedEntries.first().single().id)
        otherPhone.add("c", "Works after restoring")
        assertEquals(2, otherPhone.texts().size)
    }

    @Test
    fun theAppKeepsWorkingWhileAndAfterSaving() = runBlocking {
        phone.add("a", "Before")
        phone.backup()
        phone.add("b", "After")
        phone.restartApp()

        assertEquals(setOf("Before", "After"), phone.texts().toSet())
    }

    @Test
    fun theFileIsUnreadable() = runBlocking {
        phone.add("a", "Secret dinner")
        val text = phone.backup().toString(Charsets.ISO_8859_1)

        assertTrue(text.length > 4_000)
        assertFalse(text.startsWith("SQLite format 3"))
        assertFalse(text.contains("Secret dinner") || text.contains("Groceries"))
    }

    @Test
    fun wrongPasswordDamagedAndForeignFilesAreRefused() = runBlocking {
        phone.add("a", "Dinner")
        val file = phone.backup()
        val damaged = file.copyOf().also { it[file.size / 2] = (it[file.size / 2] + 1).toByte() }

        for ((bytes, password) in listOf(file to "wrong password", damaged to PASSWORD, ByteArray(9_000) { 7 } to PASSWORD)) {
            val failure = runCatching { otherPhone.backups.prepareRestore(ByteArrayInputStream(bytes), password) }
            assertEquals(
                BackupProblem.WrongPasswordOrFile,
                (failure.exceptionOrNull() as BackupException).problem,
            )
        }
    }

    @Test
    fun cancellingLeavesTheDataAlone() = runBlocking {
        phone.add("a", "Dinner")
        val file = phone.backup()
        otherPhone.add("z", "Old data")

        otherPhone.backups.prepareRestore(ByteArrayInputStream(file), PASSWORD)
        otherPhone.backups.cancelRestore()
        otherPhone.restartApp()

        assertEquals(listOf("Old data"), otherPhone.texts())
    }

    @Test
    fun passwordsWithQuotesAndOtherScriptsWork() = runBlocking {
        val password = "दाल' \"चावल\" é"
        phone.add("a", "Dinner")
        val file = phone.backup(password)

        assertEquals(1, otherPhone.backups.prepareRestore(ByteArrayInputStream(file), password).entryCount)
    }

    private companion object {
        const val PASSWORD = "correct horse battery"
        val DATE: LocalDate = LocalDate.of(2026, 12, 13)
    }
}
