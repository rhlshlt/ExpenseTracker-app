package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportTest {

    private val headers = listOf("Date", "Type", "Amount", "Category", "Account", "To", "Description", "Tags")

    private fun row(text: String, paise: Long = 100, day: Int = 14, tags: List<String> = emptyList()) = ExportRow(
        Entry("id", EntryType.Expense, "cash", null, paise, "food", text, LocalDate.of(2026, 12, day), tags),
        type = "Expense",
        category = "Food",
        account = "Cash",
    )

    private fun lines(vararg rows: ExportRow) =
        exportCsv(rows.toList(), headers).removePrefix("﻿").removeSuffix("\r\n").split("\r\n")

    @Test
    fun `entries are listed oldest first with plain amounts`() {
        assertEquals(
            listOf(
                "Date,Type,Amount,Category,Account,To,Description,Tags",
                "2026-12-01,Expense,123456.05,Food,Cash,,Earlier,#Goa #Work",
                "2026-12-14,Expense,0.50,Food,Cash,,Later,#Goa",
            ),
            lines(row("Later", 50, tags = listOf("Goa")), row("Earlier", 1_23_456_05, 1, listOf("Goa", "Work"))),
        )
    }

    @Test
    fun `commas, quotes and line breaks stay inside their cell`() {
        assertEquals("2026-12-14,Expense,1.00,Food,Cash,,\"Tea, \"\"big\"\"\nand cake\",", lines(row("Tea, \"big\"\nand cake"))[1])
    }

    @Test
    fun `text is never run as a formula`() {
        for (text in listOf("=1+1", "+91 98", "-5", "@me")) assertTrue(text, lines(row(text))[1].contains(",'$text,"))
    }

    @Test
    fun `Hindi is kept and marked for Excel`() {
        val csv = exportCsv(listOf(row("चाय")), headers)
        assertTrue(csv.startsWith("﻿"))
        assertTrue(csv.contains("चाय"))
    }

    @Test
    fun `periods follow the calendar, also in January`() {
        val today = LocalDate.of(2027, 1, 5)
        assertTrue(ExportPeriod.LastMonth.includes(LocalDate.of(2026, 12, 31), today))
        assertFalse(ExportPeriod.LastMonth.includes(LocalDate.of(2027, 1, 1), today))
        assertTrue(ExportPeriod.ThisMonth.includes(LocalDate.of(2027, 1, 31), today))
        assertFalse(ExportPeriod.ThisMonth.includes(LocalDate.of(2027, 2, 1), today))
        assertFalse(ExportPeriod.ThisYear.includes(LocalDate.of(2026, 12, 31), today))
        assertTrue(ExportPeriod.Everything.includes(LocalDate.of(1999, 1, 1), today))
    }
}
