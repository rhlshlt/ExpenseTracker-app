package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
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
