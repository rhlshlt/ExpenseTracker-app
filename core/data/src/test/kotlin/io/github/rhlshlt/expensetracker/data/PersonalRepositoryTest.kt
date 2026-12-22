package io.github.rhlshlt.expensetracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.AccountType
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.CategoryKind
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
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

/** Runs the real queries on plain SQLite. Encryption itself is covered by EncryptedDatabaseTest. */
@RunWith(AndroidJUnit4::class)
class PersonalRepositoryTest {

    private var time = 1_000L
    private lateinit var database: ExpenseDatabase
    private lateinit var repository: PersonalRepository

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, ExpenseDatabase::class.java).build()
        repository = RoomPersonalRepository(DatabaseProvider("Cash") { database }, now = { time++ })
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `a new user starts with Cash, UPI and the built-in categories`() = runBlocking {
        val account = repository.accounts.first().cash()

        assertEquals("Cash", account.name)
        assertEquals(AccountType.Cash, account.type)
        assertEquals(0L, account.balancePaise)
        assertEquals(14, repository.categories.first().size)
        assertEquals(listOf("Cash", "UPI"), repository.accounts.first().map { it.name })
        assertEquals(AccountType.Upi, repository.accounts.first()[1].type)
    }

    @Test
    fun `an existing user gets UPI once, and a removed one stays removed`() = runBlocking {
        // A database from 0.10.0: Cash only.
        database.accounts().save(
            AccountEntity("00000000-0000-4000-8000-000000000001", "Cash", "cash", "INR", openingBalanceMinor = 0, sortOrder = 0, updatedAt = 0),
        )
        assertEquals(listOf("Cash", "UPI"), repository.accounts.first().map { it.name })

        val upi = repository.accounts.first().single { it.type == AccountType.Upi }
        repository.removeAccount(upi.id)
        val reopened = RoomPersonalRepository(DatabaseProvider("Cash") { database }, now = { time++ })
        assertEquals(listOf("Cash"), reopened.accounts.first().map { it.name })
    }

    @Test
    fun `balances follow every kind of entry`() = runBlocking {
        addBank(opening = 10_000_00)
        val cash = repository.accounts.first().first { it.name == "Cash" }.id

        save("salary", EntryType.Income, "bank", 5_000_00)
        save("dinner", EntryType.Expense, "bank", 840_00)
        save("returned", EntryType.Refund, "bank", 40_00)
        save("atm", EntryType.Transfer, "bank", 2_000_00, to = cash)
        save("tea", EntryType.Expense, cash, 20_50)

        assertEquals(12_200_00L, balance("bank"))
        assertEquals(1_979_50L, balance(cash))
    }

    @Test
    fun `a credit card shows what is owed, and paying it is a transfer`() = runBlocking {
        addBank(opening = 10_000_00)
        repository.saveAccount(Account("card", "Card", AccountType.Credit, openingBalancePaise = -500_00))
        save("shoes", EntryType.Expense, "card", 1_500_00)
        assertEquals(-2_000_00L, balance("card"))

        save("bill", EntryType.Transfer, "bank", 2_000_00, to = "card")

        assertEquals(0L, balance("card"))
        assertEquals(8_000_00L, balance("bank"))
    }

    @Test
    fun `the last digits of an account are kept`() = runBlocking {
        val card = Account("card", "Card", AccountType.Credit, openingBalancePaise = 0, lastDigits = "0123")
        repository.saveAccount(card)
        assertEquals("0123", repository.accounts.first().first { it.id == "card" }.lastDigits)

        repository.saveAccount(card.copy(lastDigits = null))
        assertEquals(null, repository.accounts.first().first { it.id == "card" }.lastDigits)
    }

    @Test
    fun `a UPI account is kept, and older apps are told it is newer`() = runBlocking {
        repository.saveAccount(Account("upi", "UPI", AccountType.Upi, openingBalancePaise = 0))
        assertEquals(AccountType.Upi, repository.accounts.first().first { it.id == "upi" }.type)

        val saved = checkNotNull(database.accounts().find("upi"))
        assertEquals("upi", saved.type)
        assertEquals(4, SyncDocument.of(saved).v)
        assertEquals(1, SyncDocument.of(saved.copy(type = "bank")).v)
    }

    @Test
    fun `a kind of account from a newer app shows as a bank account`() = runBlocking {
        repository.accounts.first()
        database.accounts().save(
            AccountEntity("future", "Future", "something-new", "INR", openingBalanceMinor = 0, sortOrder = 9, updatedAt = 1),
        )
        assertEquals(AccountType.Bank, repository.accounts.first().first { it.id == "future" }.type)
    }

    @Test
    fun `deleting an entry undoes its effect and restoring brings it back`() = runBlocking {
        addBank(opening = 1_000_00)
        save("dinner", EntryType.Expense, "bank", 400_00)

        repository.deleteEntry("dinner")
        assertEquals(1_000_00L, balance("bank"))
        assertTrue(repository.entries.first().isEmpty())

        repository.restoreEntry("dinner")
        assertEquals(600_00L, balance("bank"))
        assertEquals("dinner", repository.entries.first().single().id)
    }

    @Test
    fun `editing replaces the entry and keeps its place in the list`() = runBlocking {
        addBank(opening = 1_000_00)
        save("first", EntryType.Expense, "bank", 100_00)
        save("second", EntryType.Expense, "bank", 200_00)

        save("first", EntryType.Expense, "bank", 150_00)

        assertEquals(listOf("second", "first"), repository.entries.first().map { it.id })
        assertEquals(650_00L, balance("bank"))
    }

    @Test
    fun `entries are listed newest date first`() = runBlocking {
        addBank()
        save("old", EntryType.Expense, "bank", 1, date = LocalDate.of(2025, 12, 31))
        save("new", EntryType.Expense, "bank", 1, date = LocalDate.of(2026, 1, 1))
        save("middle", EntryType.Expense, "bank", 1, date = LocalDate.of(2025, 12, 31))

        assertEquals(listOf("new", "middle", "old"), repository.entries.first().map { it.id })
    }

    @Test
    fun `an entry comes back exactly as it was saved`() = runBlocking {
        addBank()
        val entry = Entry(
            id = "e",
            type = EntryType.Expense,
            accountId = "bank",
            amountPaise = 123_45,
            categoryId = "system:food",
            description = "Chai & samosa",
            date = LocalDate.of(2026, 2, 28),
            tags = listOf("Goa", "Work"),
        )
        repository.saveEntry(entry)

        assertEquals(entry, repository.entries.first().single())
    }

    @Test
    fun `removing a used account archives it and an unused one disappears`() = runBlocking {
        addBank(opening = 1_000_00)
        repository.saveAccount(Account("unused", "Unused", AccountType.Wallet, openingBalancePaise = 0))
        save("dinner", EntryType.Expense, "bank", 400_00)

        repository.removeAccount("bank")
        repository.removeAccount("unused")

        val accounts = repository.accounts.first().associateBy { it.id }
        assertTrue(accounts.getValue("bank").isArchived)
        assertTrue("unused" !in accounts)
        assertEquals(1, repository.entries.first().size)
    }

    @Test
    fun `tags follow edits, ignore capitals and are listed by use`() = runBlocking {
        addBank()
        save("a", EntryType.Expense, "bank", 1, tags = listOf("Goa", "Work"))
        save("b", EntryType.Expense, "bank", 1, tags = listOf("goa"))
        assertEquals(listOf("Goa", "Work"), repository.tags.first())

        save("a", EntryType.Expense, "bank", 1, tags = listOf("Office"))
        assertEquals(listOf("Goa", "Office"), repository.tags.first())
        assertEquals(listOf("Office"), repository.entries.first().first { it.id == "a" }.tags)

        repository.deleteEntry("b")
        assertEquals(listOf("Office"), repository.tags.first())
        repository.restoreEntry("b")
        assertEquals(listOf("Goa"), repository.entries.first().first { it.id == "b" }.tags)
    }

    @Test
    fun `own categories can be added, changed and removed`() = runBlocking {
        val coffee = Category("c", CategoryKind.Expense, "Coffee", "#7A5C3E", "coffee")
        repository.saveCategory(coffee)
        assertEquals(coffee, repository.categories.first().last())

        repository.saveCategory(coffee.copy(name = "Tea", icon = "food"))
        assertEquals("Tea", repository.categories.first().last().name)

        repository.removeCategory("c")
        assertTrue(repository.categories.first().last().isArchived)
    }

    @Test
    fun `built-in categories cannot be removed`() = runBlocking {
        repository.removeCategory("system:food")

        assertFalse(repository.categories.first().any { it.isArchived })
    }

    private suspend fun addBank(opening: Long = 0) =
        repository.saveAccount(Account("bank", "Bank", AccountType.Bank, openingBalancePaise = opening))

    private suspend fun save(
        id: String,
        type: EntryType,
        account: String,
        paise: Long,
        to: String? = null,
        date: LocalDate = LocalDate.of(2026, 12, 13),
        tags: List<String> = emptyList(),
    ) = repository.saveEntry(Entry(id, type, account, to, paise, date = date, tags = tags))

    private suspend fun balance(id: String) = repository.accounts.first().first { it.id == id }.balancePaise
}
