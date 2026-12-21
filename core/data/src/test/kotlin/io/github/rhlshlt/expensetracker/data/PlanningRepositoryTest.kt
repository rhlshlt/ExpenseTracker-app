package io.github.rhlshlt.expensetracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.rhlshlt.expensetracker.domain.Budget
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.Frequency
import io.github.rhlshlt.expensetracker.domain.RecurringRule
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlanningRepositoryTest {

    private var time = TimeUnit.DAYS.toMillis(1_000)
    private lateinit var database: ExpenseDatabase
    private lateinit var planning: PlanningRepository
    private lateinit var personal: PersonalRepository

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, ExpenseDatabase::class.java).build()
        val provider = DatabaseProvider("Cash") { database }
        planning = RoomPlanningRepository(provider, now = { time })
        personal = RoomPersonalRepository(provider, now = { time })
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `a rule comes back exactly as it was saved`() = runBlocking {
        val rule = rent().copy(every = 3, endsOn = day("2027-12-31"), categoryId = "system:rent", addAutomatically = true)
        planning.saveRule(rule)

        assertEquals(rule, planning.rules.first().single())
    }

    @Test
    fun `automatic entries catch up once and are never repeated`() = runBlocking {
        planning.saveRule(rent().copy(addAutomatically = true))

        repeat(3) { planning.addAutomaticEntries(day("2026-12-13")) }

        assertEquals(listOf("2026-12-01", "2026-11-01", "2026-10-01"), dates())
        assertEquals(day("2027-01-01"), planning.rules.first().single().nextDue)
    }

    @Test
    fun `an automatic entry the user deleted does not come back`() = runBlocking {
        planning.saveRule(rent().copy(addAutomatically = true))
        planning.addAutomaticEntries(day("2026-10-01"))
        personal.deleteEntry(personal.entries.first().single().id)

        // As if another phone had not heard yet that the date was handled.
        planning.saveRule(rent().copy(addAutomatically = true))
        planning.addAutomaticEntries(day("2026-10-01"))

        assertTrue(personal.entries.first().isEmpty())
    }

    @Test
    fun `rules that ask first wait for the user`() = runBlocking {
        planning.saveRule(rent())
        planning.addAutomaticEntries(day("2026-12-13"))
        assertTrue(dates().isEmpty())

        planning.addDueEntry("rent")
        planning.skipDueEntry("rent")
        planning.addDueEntry("rent")

        assertEquals(listOf("2026-12-01", "2026-10-01"), dates())
    }

    @Test
    fun `a removed or finished rule adds nothing`() = runBlocking {
        planning.saveRule(rent().copy(endsOn = day("2026-10-31")))
        planning.addDueEntry("rent")
        planning.addDueEntry("rent")
        assertEquals(1, dates().size)

        planning.removeRule("rent")
        assertTrue(planning.rules.first().isEmpty())
        assertEquals("added entries stay", 1, dates().size)
    }

    @Test
    fun `a budget stays in force until it is changed or removed`() = runBlocking {
        val october = YearMonth.of(2026, 10)
        planning.saveBudget(october, Budget(null, 20_000_00))
        planning.saveBudget(october, Budget("system:food", 5_000_00))
        planning.saveBudget(october.plusMonths(2), Budget(null, 25_000_00))
        planning.saveBudget(october.plusMonths(2), Budget("system:food", 0))

        assertTrue(planning.budgets(october.minusMonths(1)).first().isEmpty())
        val before = listOf(Budget(null, 20_000_00), Budget("system:food", 5_000_00))
        assertEquals(before, planning.budgets(october).first())
        assertEquals(before, planning.budgets(october.plusMonths(1)).first())
        assertEquals(listOf(Budget(null, 25_000_00)), planning.budgets(october.plusMonths(5)).first())
    }

    @Test
    fun `setting a budget twice in a month replaces it`() = runBlocking {
        val month = YearMonth.of(2026, 12)
        planning.saveBudget(month, Budget(null, 1_00))
        planning.saveBudget(month, Budget(null, 2_00))

        assertEquals(listOf(Budget(null, 2_00)), planning.budgets(month).first())
    }

    @Test
    fun `deleted entries can be restored for 30 days and are then removed`() = runBlocking {
        personal.saveEntry(Entry("a", EntryType.Expense, "cash", null, 100, date = day("2026-12-01"), tags = listOf("Goa")))
        personal.deleteEntry("a")
        assertEquals("a", personal.deletedEntries.first().single().id)

        time += TimeUnit.DAYS.toMillis(29)
        personal.purgeDeletedEntries()
        assertEquals(1, personal.deletedEntries.first().size)

        time += TimeUnit.DAYS.toMillis(2)
        personal.purgeDeletedEntries()
        assertTrue(personal.deletedEntries.first().isEmpty())
        personal.restoreEntry("a")
        assertTrue(personal.entries.first().isEmpty())
    }

    private fun rent() = RecurringRule(
        id = "rent",
        title = "Rent",
        type = EntryType.Expense,
        accountId = "cash",
        amountPaise = 12_000_00,
        frequency = Frequency.Monthly,
        startsOn = day("2026-10-01"),
    )

    private fun day(text: String) = LocalDate.parse(text)

    private suspend fun dates() = personal.entries.first().map { it.date.toString() }
}
