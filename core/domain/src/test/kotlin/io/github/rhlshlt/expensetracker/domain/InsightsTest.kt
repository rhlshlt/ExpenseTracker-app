package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InsightsTest {

    private val december = YearMonth.of(2026, 12)
    private val today = LocalDate.parse("2026-12-13")

    @Test
    fun `a month in progress is compared with the same days of the month before`() {
        val entries = listOf(
            entry("2026-12-13", 500),
            entry("2026-11-13", 300),
            entry("2026-11-14", 9_000),
        )

        assertEquals(Comparison(500, 300), entries.monthInsights(december, today).spent)
        assertEquals(
            "a finished month is compared in full",
            Comparison(9_300, 0),
            entries.monthInsights(december.minusMonths(1), today).spent,
        )
    }

    @Test
    fun `there is one amount for each day`() {
        val daily = listOf(entry("2026-12-01", 100), entry("2026-12-31", 50), entry("2026-12-31", 25))
            .monthInsights(december, today).daily

        assertEquals(31, daily.size)
        assertEquals(100L, daily.first())
        assertEquals(75L, daily.last())
        assertEquals(28, emptyList<Entry>().monthInsights(YearMonth.of(2026, 2), today).daily.size)
    }

    @Test
    fun `categories are sorted and lowered by refunds`() {
        val insights = listOf(
            entry("2026-12-01", 300, "food"),
            entry("2026-12-02", 900, "shopping"),
            entry("2026-12-03", 700, "shopping", EntryType.Refund),
            entry("2026-12-04", 100, "health"),
            entry("2026-12-05", 100, "health", EntryType.Refund),
            entry("2026-12-06", 5_000, "salary", EntryType.Income),
        ).monthInsights(december, today)

        assertEquals(listOf(SpendingOn("food", 300), SpendingOn("shopping", 200)), insights.categories)
        assertEquals("categories add up to the total", insights.spent.currentPaise, insights.categories.sumOf { it.paise })
    }

    @Test
    fun `categories know what they had in the same days of the month before`() {
        val insights = listOf(
            entry("2026-12-01", 1_500_00, "food"),
            entry("2026-12-02", 1_000_00, "bills"),
            entry("2026-12-03", 5_000_00, "travel"),
            entry("2026-11-13", 1_000_00, "food"),
            entry("2026-11-14", 9_000_00, "food"),
            entry("2026-11-02", 1_050_00, "bills"),
        ).monthInsights(december, today)

        assertEquals(mapOf("travel" to 0L, "food" to 1_000_00L, "bills" to 1_050_00L), insights.categories.associate { it.key to it.previousPaise })
        assertEquals("travel is new, bills hardly changed", "food", insights.highlight?.key)
        assertEquals(500_00L, insights.highlight?.change?.differencePaise)
    }

    @Test
    fun `small changes are not pointed at`() {
        fun highlight(now: Long, before: Long) =
            listOf(entry("2026-12-01", now), entry("2026-11-01", before)).monthInsights(december, today).highlight

        assertNull("less than 100 rupees", highlight(150_00, 60_00))
        assertNull("less than a fifth", highlight(1_100_00, 1_000_00))
        assertEquals("less is news too", -400_00L, highlight(600_00, 1_000_00)?.change?.differencePaise)
    }

    @Test
    fun `the pace adds up the days so far`() {
        val entries = listOf(entry("2026-12-01", 100), entry("2026-12-03", 50), entry("2026-12-04", 30, type = EntryType.Refund), entry("2026-11-30", 7))
        val insights = entries.monthInsights(december, today)

        assertEquals(listOf(100L, 100L, 150L, 120L), insights.daily.runningTotals().take(4))
        assertEquals(30, insights.previousDaily.size)
        assertEquals(7L, insights.previousDaily.runningTotals().last())
        assertEquals(13, insights.daysSoFar(today))
        assertEquals("an entry for a later day", 20, (entries + entry("2026-12-20", 5)).monthInsights(december, today).daysSoFar(today))
        assertEquals(30, entries.monthInsights(december.minusMonths(1), today).daysSoFar(today))
    }

    @Test
    fun `refunds without a matching description are reported`() {
        val insights = listOf(
            entry("2026-12-01", 900, text = "Shoes"),
            entry("2026-12-02", 100, type = EntryType.Refund, text = "shoes"),
            entry("2026-12-03", 300, type = EntryType.Refund),
        ).monthInsights(december, today)

        assertEquals(listOf(SpendingOn("shoes", 800)).map { it.paise }, insights.places.map { it.paise })
        assertEquals(300L, insights.refundsElsewherePaise)
    }

    @Test
    fun `what is left of a budget is spread over the remaining days`() {
        fun perDay(left: Long, day: String) = BudgetProgress(Budget(null, left), 0).perDayPaise(LocalDate.parse(day))

        assertEquals("ten days, rounded down to ten rupees", 650_00L, perDay(6_580_00, "2026-12-22"))
        assertEquals(12_00L, perDay(129_00, "2026-12-22"))
        assertNull("the last day", perDay(500_00, "2026-12-31"))
        assertNull("less than a rupee a day", perDay(5_00, "2026-12-22"))
        assertNull("over budget", BudgetProgress(Budget(null, 100_00), 900_00).perDayPaise(today))
    }

    @Test
    fun `places ignore capitals and entries without a description`() {
        val places = listOf(
            entry("2026-12-03", 10, text = "Cafe"),
            entry("2026-12-02", 20, text = "cafe "),
            entry("2026-12-01", 25, text = "Metro"),
            entry("2026-12-01", 999),
        ).monthInsights(december, today).places

        assertEquals(listOf(SpendingOn("Cafe", 30), SpendingOn("Metro", 25)), places)
    }

    @Test
    fun `six months end with the chosen one, across a new year`() {
        val months = listOf(
            entry("2026-12-01", 1_000, type = EntryType.Income),
            entry("2026-12-02", 400),
            entry("2027-02-01", 70),
        ).monthInsights(YearMonth.of(2027, 2), LocalDate.parse("2027-02-05")).months

        assertEquals((9..14).map { YearMonth.of(2026, 1).plusMonths(it - 1L) }, months.map { it.month })
        assertEquals(600L, months[3].leftPaise)
        assertEquals(-70L, months.last().leftPaise)
    }

    @Test
    fun `weeks start on Monday and compare the same days`() {
        // 13 December 2026 is a Sunday.
        val entries = listOf(
            entry("2026-12-07", 1),
            entry("2026-12-13", 2),
            entry("2026-12-06", 10),
            entry("2026-11-30", 20),
            entry("2026-11-29", 100),
        )

        assertEquals(Comparison(3, 30), entries.weekSpending(today))
        assertEquals(Comparison(1, 20), entries.weekSpending(LocalDate.parse("2026-12-07")))
    }

    @Test
    fun `Home compares the month so far with the same days`() {
        val entries = listOf(
            entry("2026-12-01", 200),
            entry("2026-12-13", 500),
            entry("2026-11-13", 300),
            entry("2026-11-14", 9_000),
        )

        assertEquals(Comparison(700, 300), entries.monthSpending(today))
    }

    @Test
    fun `the last days include those without spending`() {
        val entries = listOf(
            entry("2026-12-13", 500),
            entry("2026-12-13", 100, type = EntryType.Refund),
            entry("2026-12-11", 300),
            entry("2026-12-10", 900),
        )

        assertEquals(
            listOf("2026-12-11" to 300L, "2026-12-12" to 0L, "2026-12-13" to 400L),
            entries.lastDays(today, 3).map { it.date.toString() to it.paise },
        )
    }

    @Test
    fun `chart scales are round`() {
        assertEquals(1_00L, chartCeiling(0))
        assertEquals(1_000_00L, chartCeiling(994_50))
        assertEquals(1_000_00L, chartCeiling(1_000_00))
        assertEquals(10_000_00L, chartCeiling(7_034_00))
        assertEquals(1_00_000_00L, chartCeiling(85_000_00))
    }

    @Test
    fun `short amounts use Indian units`() {
        val expected = mapOf(
            0L to "₹0",
            500_00L to "₹500",
            2_500_00L to "₹2.5K",
            50_000_00L to "₹50K",
            2_00_000_00L to "₹2L",
            1_50_00_000_00L to "₹1.5Cr",
        )
        for ((paise, text) in expected) assertEquals(text, compactRupees(paise))
    }

    private fun entry(
        date: String,
        paise: Long,
        category: String = "food",
        type: EntryType = EntryType.Expense,
        text: String = "",
    ) = Entry("e", type, "bank", null, paise, category, text, LocalDate.parse(date))
}
