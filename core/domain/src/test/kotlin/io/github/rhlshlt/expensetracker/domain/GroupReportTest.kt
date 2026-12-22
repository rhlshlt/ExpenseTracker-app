package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupReportTest {

    private val date = LocalDate.of(2026, 12, 14)

    private val dinner = SharedExpense(
        "dinner", "g", "Dinner", "system:food", 900_00, date, SplitType.Exact,
        listOf(Paid("a", 900_00)), listOf(Share("a", 300_00), Share("b", 300_00), Share("c", 300_00)), createdBy = "a",
    )
    private val taxi = SharedExpense(
        "taxi", "g", "Taxi, airport", "system:transport", 300_00, date.plusDays(2), SplitType.Exact,
        listOf(Paid("b", 300_00)), listOf(Share("b", 150_00), Share("c", 150_00)), createdBy = "b",
    )

    @Test
    fun `a group's expenses are filtered by date, category and the people in them`() {
        assertTrue(GroupFilter().matches(dinner))
        assertFalse(GroupFilter(from = date.plusDays(1)).matches(dinner))
        assertFalse(GroupFilter(to = date.plusDays(1)).matches(taxi))
        assertFalse(GroupFilter(categoryId = "system:food").matches(taxi))
        assertTrue(GroupFilter(addedBy = "b").matches(taxi))
        assertFalse(GroupFilter(addedBy = "b").matches(dinner))
        assertTrue(GroupFilter(paidBy = "a").matches(dinner))
        assertFalse(GroupFilter(paidBy = "a").matches(taxi))
        assertFalse("A had no share of the taxi", GroupFilter(partOf = "a").matches(taxi))
        assertTrue(GroupFilter(text = "airport").matches(taxi))
        assertTrue("an amount as typed", GroupFilter(text = "₹900").matches(dinner))
    }

    @Test
    fun `what someone paid and their share are counted apart`() {
        val report = GroupReport(listOf(dinner, taxi))
        assertEquals(1_200_00L, report.totalPaise)
        assertEquals(mapOf("a" to 900_00L, "b" to 300_00L), report.paid)
        assertEquals(mapOf("a" to 300_00L, "b" to 450_00L, "c" to 450_00L), report.shares)
        assertEquals(listOf("system:food" to 900_00L, "system:transport" to 300_00L), report.byCategory)
    }

    @Test
    fun `a group's table names people and keeps text a spreadsheet would run as a formula harmless`() {
        val sneaky = taxi.copy(id = "x", title = "=SUM(A1)")
        val csv = groupCsv(
            listOf(sneaky, dinner),
            listOf("Date", "Title", "Category", "Amount", "Paid by", "Shares"),
            name = { mapOf("a" to "Asha", "b" to "Bilal", "c" to "Chen").getValue(it) },
            category = { if (it == "system:food") "Food" else "Transport" },
        )
        val lines = csv.removePrefix("\uFEFF").trimEnd().split("\r\n")
        assertEquals("Date,Title,Category,Amount,Paid by,Shares", lines[0])
        assertEquals("2026-12-14,Dinner,Food,900.00,Asha 900.00,Asha 300.00; Bilal 300.00; Chen 300.00", lines[1])
        assertEquals("2026-12-16,'=SUM(A1),Transport,300.00,Bilal 300.00,Bilal 150.00; Chen 150.00", lines[2])
    }

    @Test
    fun `months without spending still show, and the largest and most active are found`() {
        val older = dinner.copy(id = "older", date = date.minusMonths(2), totalPaise = 450_00, paid = listOf(Paid("a", 450_00)),
            shares = listOf(Share("a", 150_00), Share("b", 150_00), Share("c", 150_00)))
        val report = GroupReport(listOf(dinner, taxi, older))
        val months = report.byMonth(java.time.YearMonth.from(date), count = 3)
        assertEquals(listOf(java.time.YearMonth.of(2026, 10), java.time.YearMonth.of(2026, 11), java.time.YearMonth.of(2026, 12)), months.map { it.first })
        assertEquals(listOf(450_00L, 0L, 1_200_00L), months.map { it.second })
        assertEquals(listOf("dinner", "older"), report.largest(2).map { it.id })
        assertEquals(listOf("a" to 2, "b" to 1), report.added)
    }
}
