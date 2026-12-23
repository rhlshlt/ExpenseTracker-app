package io.github.rhlshlt.expensetracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.AccountType
import io.github.rhlshlt.expensetracker.domain.Loan
import io.github.rhlshlt.expensetracker.domain.LoanPartKind
import io.github.rhlshlt.expensetracker.domain.LoanReturn
import io.github.rhlshlt.expensetracker.domain.LoanSide
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LoansRepositoryTest {

    private var time = 1_000L
    private lateinit var database: ExpenseDatabase
    private lateinit var loans: LoansRepository
    private lateinit var personal: PersonalRepository

    private val day = LocalDate.of(2026, 12, 23)
    private val sam = Loan("sam", LoanSide.Borrowed, " Sam ", 3_000_00, day, "bank", day.plusMonths(1), "for the bike")
    private val ram = Loan("ram", LoanSide.Lent, "Ram", 2_000_00, day, "bank")

    @Before
    fun setUp() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, ExpenseDatabase::class.java).build()
        val provider = DatabaseProvider("Cash") { database }
        loans = RoomLoansRepository(provider) { time++ }
        personal = RoomPersonalRepository(provider) { time++ }
        personal.saveAccount(Account("bank", "Bank", AccountType.Bank, openingBalancePaise = 10_000_00))
    }

    @After
    fun tearDown() = database.close()

    private suspend fun bank() = personal.accounts.first().first { it.id == "bank" }.balancePaise
    private suspend fun loan(id: String) = loans.loans.first().first { it.id == id }

    @Test
    fun `a loan is kept with everything about it`() = runBlocking {
        loans.saveLoan(sam)
        assertEquals(sam.copy(person = "Sam"), loan("sam"))
    }

    @Test
    fun `balances follow borrowing, lending and what comes back`() = runBlocking {
        loans.saveLoan(sam)
        assertEquals(13_000_00L, bank())
        loans.saveReturn("sam", LoanReturn("r1", 1_000_00, day, "bank"))
        assertEquals(12_000_00L, bank())

        loans.saveLoan(ram)
        assertEquals(10_000_00L, bank())
        loans.saveReturn("ram", LoanReturn("r2", 500_00, day, "bank"))
        assertEquals(10_500_00L, bank())

        loans.saveReturn("r2", LoanReturn("r3", 100_00, day, "bank")) // not a loan
        assertEquals(10_500_00L, bank())
    }

    @Test
    fun `without an account no balance changes`() = runBlocking {
        loans.saveLoan(sam.copy(accountId = null))
        loans.saveReturn("sam", LoanReturn("r1", 1_000_00, day))
        assertEquals(10_000_00L, bank())
        assertEquals(2_000_00L, loan("sam").leftPaise)
    }

    @Test
    fun `closing without paying moves no money, and can be undone`() = runBlocking {
        loans.saveLoan(ram)
        loans.saveReturn("ram", LoanReturn("off", 2_000_00, day, "bank", isWrittenOff = true))
        assertEquals(8_000_00L, bank())
        assertTrue(loan("ram").isWrittenOff)
        assertEquals(2_000_00L, personal.entries.first().sumOf { it.spendingPaise })

        loans.delete("off")
        assertEquals(2_000_00L, loan("ram").leftPaise)
        assertEquals(0L, personal.entries.first().sumOf { it.spendingPaise })
    }

    @Test
    fun `deleting a loan takes its returns along, and restoring brings them back`() = runBlocking {
        loans.saveLoan(sam)
        loans.saveReturn("sam", LoanReturn("r1", 1_000_00, day, "bank"))
        loans.delete("sam")
        assertTrue(loans.loans.first().isEmpty())
        assertTrue(personal.entries.first().isEmpty())
        assertEquals(10_000_00L, bank())

        loans.restore("sam")
        assertEquals(12_000_00L, bank())
        assertEquals(listOf("r1"), loan("sam").returns.map { it.id })
    }

    @Test
    fun `loans are among the entries, newest first`() = runBlocking {
        loans.saveLoan(sam)
        loans.saveReturn("sam", LoanReturn("r1", 1_000_00, day, "bank"))
        loans.saveLoan(ram)
        val entries = personal.entries.first()
        assertEquals(listOf("ram", "r1", "sam"), entries.map { it.id })
        assertEquals(listOf(LoanPartKind.Lent, LoanPartKind.Repaid, LoanPartKind.Borrowed), entries.map { it.loan?.kind })
    }

    @Test
    fun `an account that a loan used is kept for its history`() = runBlocking {
        loans.saveLoan(sam)
        personal.removeAccount("bank")
        assertTrue(personal.accounts.first().first { it.id == "bank" }.isArchived)
    }

    @Test
    fun `turning a loan around also turns what came back`() = runBlocking {
        loans.saveLoan(sam)
        loans.saveReturn("sam", LoanReturn("r1", 1_000_00, day, "bank"))
        loans.saveLoan(sam.copy(side = LoanSide.Lent))
        assertEquals(8_000_00L, bank())
    }
}
