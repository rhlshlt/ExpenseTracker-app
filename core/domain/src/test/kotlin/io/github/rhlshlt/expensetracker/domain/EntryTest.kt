package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EntryTest {

    @Test
    fun `only expenses and refunds change spending`() {
        assertEquals(500L, entry(EntryType.Expense).spendingPaise)
        assertEquals(-500L, entry(EntryType.Refund).spendingPaise)
        assertEquals(0L, entry(EntryType.Income).spendingPaise)
        assertEquals(0L, entry(EntryType.Transfer, to = "bank").spendingPaise)
    }

    @Test
    fun `impossible entries cannot be created`() {
        val invalid = listOf(
            { entry(EntryType.Expense, paise = 0) },
            { entry(EntryType.Expense, paise = -1) },
            { entry(EntryType.Expense, to = "bank") },
            { entry(EntryType.Transfer) },
            { entry(EntryType.Transfer, to = "cash") },
        )
        for (create in invalid) assertThrows(IllegalArgumentException::class.java) { create() }
    }

    private fun entry(type: EntryType, paise: Long = 500, to: String? = null) = Entry(
        id = "e",
        type = type,
        accountId = "cash",
        toAccountId = to,
        amountPaise = paise,
        date = LocalDate.of(2026, 12, 13),
    )
}
