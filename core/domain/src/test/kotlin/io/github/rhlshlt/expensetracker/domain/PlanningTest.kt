package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanningTest {

    @Test
    fun `the 31st comes back after a short month`() {
        val rule = rule(Frequency.Monthly, starts = "2026-01-31")

        assertEquals(
            listOf("2026-01-31", "2026-02-28", "2026-03-31", "2026-04-30", "2026-05-31").map(LocalDate::parse),
            rule.dueDates(LocalDate.parse("2026-05-31")),
        )
    }

    @Test
    fun `29 February returns in the next leap year`() {
        val rule = rule(Frequency.Yearly, starts = "2028-02-29")

        assertEquals(LocalDate.parse("2029-02-28"), rule.dateAfter(LocalDate.parse("2028-02-29")))
        assertEquals(LocalDate.parse("2032-02-29"), rule.dateAfter(LocalDate.parse("2031-03-01")))
    }

    @Test
    fun `rules can skip weeks and months`() {
        assertEquals(
            LocalDate.parse("2026-12-15"),
            rule(Frequency.Weekly, every = 2, starts = "2026-12-01").dateAfter(LocalDate.parse("2026-12-01")),
        )
        assertEquals(
            LocalDate.parse("2027-01-10"),
            rule(Frequency.Monthly, every = 3, starts = "2026-10-10").dateAfter(LocalDate.parse("2026-12-31")),
        )
        assertEquals(
            LocalDate.parse("2026-12-02"),
            rule(Frequency.Daily, starts = "2026-12-01").dateAfter(LocalDate.parse("2026-12-01")),
        )
    }

    @Test
    fun `nothing is due before the date or after the end`() {
        val rule = rule(Frequency.Monthly, starts = "2026-11-05").copy(endsOn = LocalDate.parse("2026-12-31"))

        assertFalse(rule.isDue(LocalDate.parse("2026-11-04")))
        assertTrue(rule.isDue(LocalDate.parse("2026-11-05")))
        assertEquals(2, rule.dueDates(LocalDate.parse("2027-06-01")).size)
        assertTrue(rule.copy(nextDue = LocalDate.parse("2027-01-05")).isFinished)
    }

    @Test
    fun `a rule must be able to make a valid entry`() {
        assertThrows(IllegalArgumentException::class.java) { rule(Frequency.Daily).copy(amountPaise = 0) }
        assertThrows(IllegalArgumentException::class.java) { rule(Frequency.Daily).copy(type = EntryType.Transfer) }
        assertThrows(IllegalArgumentException::class.java) { rule(Frequency.Daily, every = 0) }
    }

    @Test
    fun `budgets count expenses less refunds in their own month and category`() {
        val entries = listOf(
            entry(800_00, "food"),
            entry(100_00, "food", type = EntryType.Refund),
            entry(300_00, "rent"),
            entry(5_000_00, "salary", type = EntryType.Income),
            entry(999_00, "food", date = "2026-11-30"),
        )
        val budgets = listOf(Budget(null, 2_000_00), Budget("food", 750_00), Budget("travel", 100_00))

        val spent = budgets.progress(entries, YearMonth.of(2026, 12)).map { it.spentPaise }

        assertEquals(listOf(1_000_00L, 700_00L, 0L), spent)
    }

    @Test
    fun `a budget warns from 80 percent and only counts as over above the limit`() {
        fun level(spent: Long) = BudgetProgress(Budget(null, 1_000_00), spent).level

        assertEquals(BudgetLevel.Fine, level(799_99))
        assertEquals(BudgetLevel.Close, level(800_00))
        assertEquals(BudgetLevel.Close, level(1_000_00))
        assertEquals(BudgetLevel.Over, level(1_000_01))
        assertEquals(1f, BudgetProgress(Budget(null, 100), 500).fraction)
        assertEquals(0f, BudgetProgress(Budget(null, 100), -50).fraction)
    }

    @Test
    fun `categories are ordered by use`() {
        val habits = CategoryHabits(listOf(entry(1, "rent"), entry(1, "food"), entry(1, "rent")))
        val categories = listOf("travel", "food", "rent", "bills").map {
            Category(it, CategoryKind.Expense, it, "#000000", it)
        }

        assertEquals(listOf("rent", "food", "travel", "bills"), habits.sort(categories).map { it.id })
    }

    @Test
    fun `Other never moves to the front`() {
        val habits = CategoryHabits(List(5) { entry(1, "system:other") } + entry(1, "rent"))
        val categories = listOf("food", "rent", "system:other").map {
            Category(it, CategoryKind.Expense, it, "#000000", it)
        }

        assertEquals(listOf("rent", "food", "system:other"), habits.sort(categories).map { it.id })
    }

    @Test
    fun `a known description suggests its latest category`() {
        val habits = CategoryHabits(
            listOf(entry(1, "food", text = "Martin's"), entry(1, "travel", text = "martin's"), entry(1, "system:other", text = "Misc")),
        )

        assertEquals("food", habits.suggest(EntryType.Expense, " MARTIN'S "))
        assertNull("an expense says nothing about income", habits.suggest(EntryType.Income, "Martin's"))
        assertNull("Other is not worth suggesting", habits.suggest(EntryType.Expense, "Misc"))
        assertNull(habits.suggest(EntryType.Expense, ""))
    }

    private fun rule(frequency: Frequency, every: Int = 1, starts: String = "2026-12-01") = RecurringRule(
        id = "r",
        title = "Rent",
        type = EntryType.Expense,
        accountId = "bank",
        amountPaise = 12_000_00,
        frequency = frequency,
        every = every,
        startsOn = LocalDate.parse(starts),
    )

    private fun entry(
        paise: Long,
        category: String,
        type: EntryType = EntryType.Expense,
        date: String = "2026-12-13",
        text: String = "",
    ) = Entry("e", type, "bank", null, paise, category, text, LocalDate.parse(date))
}
