package io.github.rhlshlt.expensetracker.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Needs a real Android system, because it uses Android Keystore and SQLCipher's native library. */
@RunWith(AndroidJUnit4::class)
class EncryptedDatabaseTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val databaseFile: File = context.getDatabasePath(NAME)
    private val keyFile = File(context.noBackupFilesDir, "test.key")
    private fun keyStore() = DatabaseKeyStore(keyFile, databaseFile, keystoreAlias = "test-key")

    @Before
    @After
    fun cleanUp() {
        context.deleteDatabase(NAME)
        keyFile.delete()
    }

    @Test
    fun dataSurvivesReopeningWithTheStoredKey() = runBlocking {
        withDatabase(keyStore().getOrCreate()) { it.categories().addMissing(builtInCategories) }

        withDatabase(keyStore().getOrCreate()) {
            assertEquals(builtInCategories.size, it.categories().observeAll().first().size)
        }
    }

    @Test
    fun fileIsUnreadableWithoutTheKey() = runBlocking {
        withDatabase(keyStore().getOrCreate()) { it.categories().addMissing(builtInCategories) }

        val bytes = databaseFile.readBytes().toString(Charsets.ISO_8859_1)
        assertTrue(bytes.length > 1000)
        assertFalse("starts like a normal SQLite file", bytes.startsWith("SQLite format 3"))
        assertFalse("contains readable text", bytes.contains("Groceries"))

        assertThrows(SQLiteException::class.java) {
            SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY)
                .use { it.rawQuery("SELECT COUNT(*) FROM categories", null).use { c -> c.moveToFirst() } }
        }
        Unit
    }

    @Test
    fun wrongKeyIsRefusedAndDeletesNothing() = runBlocking {
        withDatabase(keyStore().getOrCreate()) { it.categories().addMissing(builtInCategories) }

        val failure = runCatching { withDatabase(ByteArray(32)) { it.categories().observeAll().first().size } }

        assertTrue("a wrong key opened the database", failure.isFailure)
        // Plain Android deletes a database it thinks is corrupt. That must never happen here.
        withDatabase(keyStore().getOrCreate()) {
            assertEquals(builtInCategories.size, it.categories().observeAll().first().size)
        }
    }

    @Test
    fun keyStaysTheSameAndIsNotStoredInTheOpen() {
        val key = keyStore().getOrCreate()

        assertEquals(32, key.size)
        assertArrayEquals(key, keyStore().getOrCreate())
        val stored = keyFile.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(stored.contains(key.toString(Charsets.ISO_8859_1)))
    }

    @Test
    fun lostKeyIsReportedInsteadOfStartingEmpty() = runBlocking {
        withDatabase(keyStore().getOrCreate()) { it.categories().addMissing(builtInCategories) }
        keyFile.delete()

        assertThrows(DatabaseKeyLostException::class.java) { keyStore().getOrCreate() }
        assertTrue("the data was deleted", databaseFile.exists())
    }

    @Test
    fun damagedKeyFileIsReported() {
        keyStore().getOrCreate()
        keyFile.writeBytes(keyFile.readBytes().also { it[20] = (it[20] + 1).toByte() })

        assertThrows(DatabaseKeyLostException::class.java) { keyStore().getOrCreate() }
    }

    /** Version 1 was installed on a real phone, so this upgrade has to work on real data. */
    @Test
    fun upgradingFromVersion1KeepsDataAndAddsTheNewTables() = runBlocking {
        val key = keyStore().getOrCreate()
        System.loadLibrary("sqlcipher")
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context).name(NAME).callback(Version1).build()
        SupportOpenHelperFactory(key.toRawSqlCipherKey()).create(configuration).use { it.writableDatabase }

        withDatabase(key) {
            assertEquals("Kept", it.categories().observeAll().first().single().name)

            it.accounts().save(
                AccountEntity("a", "Bank", "bank", "INR", openingBalanceMinor = 500, sortOrder = 0, updatedAt = 0),
            )
            assertEquals(500L, it.accounts().observeWithBalances().first().single().balanceMinor)
        }
    }

    /** Version 2 held the first real entries. */
    @Test
    fun upgradingFromVersion2KeepsEntries() = runBlocking {
        val key = keyStore().getOrCreate()
        System.loadLibrary("sqlcipher")
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context).name(NAME).callback(Version2).build()
        SupportOpenHelperFactory(key.toRawSqlCipherKey()).create(configuration).use { it.writableDatabase }

        withDatabase(key) {
            val entry = it.transactions().observePersonal().first().single()
            assertEquals("Dinner", entry.transaction.merchant)
            assertEquals(84_050L, entry.transaction.amountMinor)
            assertTrue(entry.tags.isEmpty())
            assertTrue(it.planning().observeRules().first().isEmpty())
            assertTrue(it.groups().observeExpenses().first().isEmpty())
            assertTrue(it.groups().observeEntries().first().isEmpty())
            assertTrue(it.planning().observeBudgets("2026-12").first().isEmpty())
        }
    }

    /** Version 6 is the first that can already be syncing, and must not lose its place or its key. */
    @Test
    fun upgradingFromVersion6KeepsTheSyncPosition() = runBlocking {
        val key = keyStore().getOrCreate()
        System.loadLibrary("sqlcipher")
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context).name(NAME).callback(Version6).build()
        SupportOpenHelperFactory(key.toRawSqlCipherKey()).create(configuration).use { it.writableDatabase }

        withDatabase(key) {
            val space = it.sync().spaces().single()
            assertEquals("space", space.spaceId)
            assertTrue(space.isPersonal)
            assertEquals(42L, space.pulledSeq)
            assertArrayEquals(byteArrayOf(1, 2, 3), space.keyBytes)
            assertEquals("Bilal", it.groups().observeMembers().first().single().name)
            assertEquals(null, it.groups().observeMembers().first().single().publicKey)
            assertEquals("Dinner", it.transactions().observePersonal().first().single().transaction.merchant)
        }
    }

    /**
     * Version 8 is what 0.9.0 to 0.9.2 install on real phones, with groups, guests and history. The
     * upgrade to version 9 (Version 2 of the app) must keep every part of a group exactly as it was.
     */
    @Test
    fun aVersion8DatabaseFrom092OpensWithEveryPartOfAGroup() = runBlocking {
        val key = keyStore().getOrCreate()
        System.loadLibrary("sqlcipher")
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context).name(NAME).callback(Version8).build()
        SupportOpenHelperFactory(key.toRawSqlCipherKey()).create(configuration).use { it.writableDatabase }

        withDatabase(key) {
            val group = it.groups().observeGroups().first().single()
            assertEquals("Goa Trip", group.name)
            assertFalse(group.hasFewestPayments)
            assertEquals("b", group.myMemberId)
            assertEquals("every group so far splits", GroupEntity.SPLIT, group.mode)

            val members = it.groups().observeMembers().first().associateBy { member -> member.id }
            assertEquals("bilal-account", members.getValue("b").userId)
            assertEquals("ab12", members.getValue("b").publicKey)
            assertEquals(null, members.getValue("c").userId) // a guest stays a guest

            val expense = it.groups().observeExpenses().first().single()
            assertEquals(84_050L, expense.totalMinor)
            assertEquals(PARTS, expense.parts)
            assertEquals("its history says who added it", null, expense.createdBy)
            assertEquals(30_000L, it.groups().observeSettlements().first().single().amountMinor)
            assertEquals("added", it.activities().observeGroups().first().single().action)

            val space = it.sync().spaces().single { space -> space.spaceId == "g" }
            assertEquals(7L, space.pulledSeq)
            assertArrayEquals(byteArrayOf(4, 5, 6), space.keyBytes)
            assertEquals("until the server says otherwise", SyncSpaceEntity.MEMBER, space.role)
            assertFalse(space.ownersFilled)
            assertEquals(3, it.sync().record("e")?.rev)
            assertEquals("Dinner", it.transactions().observePersonal().first().single().transaction.merchant)
        }
    }

    /** Version 9 is what 0.10.0 to 0.10.5 install. Everything stays, and loans start empty. */
    @Test
    fun aVersion9DatabaseFrom0105KeepsEverythingAndCanHoldLoans() = runBlocking {
        val key = keyStore().getOrCreate()
        System.loadLibrary("sqlcipher")
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context).name(NAME).callback(Version9).build()
        SupportOpenHelperFactory(key.toRawSqlCipherKey()).create(configuration).use { it.writableDatabase }

        withDatabase(key) {
            assertEquals("Dinner", it.transactions().observePersonal().first().single().transaction.merchant)
            assertEquals("Goa Trip", it.groups().observeGroups().first().single().name)
            assertEquals(84_050L, it.groups().observeExpenses().first().single().totalMinor)
            assertEquals(7L, it.sync().spaces().single { space -> space.spaceId == "g" }.pulledSeq)
            assertTrue(it.loans().observe().first().isEmpty())

            it.accounts().save(
                AccountEntity("a", "Bank", "bank", "INR", openingBalanceMinor = 100_000, sortOrder = 0, updatedAt = 0),
            )
            it.loans().save(
                LoanMoveEntity("l", null, "borrowed", "Sam", 300_000, "INR", "a", "2026-12-23", "2027-01-23", "", 1, 1),
            )
            // 1,000 to start with, 840.50 for the dinner, and 3,000 from Sam.
            assertEquals(315_950L, it.accounts().observeWithBalances().first().single { row -> row.account.id == "a" }.balanceMinor)
        }
    }

    private object Version9 : SupportSQLiteOpenHelper.Callback(9) {
        override fun onCreate(db: SupportSQLiteDatabase) {
            Version8.onCreate(db)
            addOwners.migrate(db)
        }

        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private object Version8 : SupportSQLiteOpenHelper.Callback(8) {
        override fun onCreate(db: SupportSQLiteDatabase) {
            Version6.onCreate(db)
            addHistory.migrate(db)
            addMemberKeys.migrate(db)
            db.execSQL("INSERT INTO shared_groups VALUES ('g', 'Goa Trip', 'travel', 'INR', 0, 'b', 1, 1, NULL)")
            db.execSQL("UPDATE group_members SET user_id = 'bilal-account', public_key = 'ab12' WHERE id = 'b'")
            db.execSQL("INSERT INTO group_members VALUES ('c', 'g', 'Guest 1', 'active', 2, 2, NULL, NULL, NULL)")
            db.execSQL(
                "INSERT INTO expenses VALUES ('e', 'g', 'Dinner', 'system:food', 84050, 'INR', 'Equal', ?, " +
                    "'2026-12-20', 3, 3, NULL)",
                arrayOf(PARTS),
            )
            db.execSQL("INSERT INTO settlements VALUES ('s', 'g', 'c', 'b', 30000, 'INR', '2026-12-21', 4, 4, NULL)")
            db.execSQL("INSERT INTO activities VALUES ('a', 'g', 'e', 'added', 'b', '{}', 3)")
            db.execSQL("INSERT INTO sync_spaces VALUES ('g', 'group', 'bilal-account', x'040506', 7, NULL)")
            db.execSQL("INSERT INTO sync_records VALUES ('e', 'expense', 3, 3, 0)")
        }

        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private object Version6 : SupportSQLiteOpenHelper.Callback(6) {
        override fun onCreate(db: SupportSQLiteDatabase) {
            Version2.onCreate(db)
            addTags.migrate(db)
            addPlanning.migrate(db)
            addSync.migrate(db)
            addGroups.migrate(db)
            db.execSQL("INSERT INTO sync_space VALUES (1, 'asha', 'space', x'010203', 42, NULL)")
            db.execSQL("INSERT INTO group_members VALUES ('b', 'g', 'Bilal', 'active', 1, 1, NULL)")
        }

        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private object Version2 : SupportSQLiteOpenHelper.Callback(2) {
        override fun onCreate(db: SupportSQLiteDatabase) {
            Version1.onCreate(db)
            addAccountsAndTransactions.migrate(db)
            db.execSQL(
                "INSERT INTO transactions (id, type, account_id, amount_minor, currency, merchant, occurred_on, " +
                    "source, created_at, updated_at) " +
                    "VALUES ('t', 'expense', 'a', 84050, 'INR', 'Dinner', '2026-12-13', 'manual', 1, 1)",
            )
        }

        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    /** The database exactly as version 1 of the app created it. */
    private object Version1 : SupportSQLiteOpenHelper.Callback(1) {
        override fun onCreate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE categories (id TEXT NOT NULL, name TEXT NOT NULL, kind TEXT NOT NULL, " +
                    "icon TEXT NOT NULL, color TEXT NOT NULL, is_system INTEGER NOT NULL DEFAULT 0, " +
                    "sort_order INTEGER NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL, archived_at INTEGER, " +
                    "PRIMARY KEY(id))",
            )
            db.execSQL(
                "INSERT INTO categories VALUES ('system:food', 'Kept', 'expense', 'food', '#B3541E', 1, 0, 0, NULL)",
            )
        }

        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private suspend fun <T> withDatabase(key: ByteArray, block: suspend (ExpenseDatabase) -> T): T {
        val database = ExpenseDatabase.open(context, key, NAME)
        return try {
            block(database)
        } finally {
            database.close()
        }
    }

    private companion object {
        const val NAME = "test.db"
        const val PARTS =
            """{"paid":[{"member":"b","amount":84050}],"shares":[{"member":"b","amount":42025},{"member":"c","amount":42025}]}"""
    }
}
