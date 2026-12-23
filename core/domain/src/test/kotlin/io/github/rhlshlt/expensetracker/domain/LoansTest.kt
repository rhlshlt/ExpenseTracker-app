package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoansTest {

    private val day = LocalDate.of(2026, 12, 23)

    private fun loan(
        side: LoanSide = LoanSide.Borrowed,
        paise: Long = 3_000_00,
        due: LocalDate? = null,
        id: String = "loan",
        returns: List<LoanReturn> = emptyList(),
    ) = Loan(id, side, "Sam", paise, day, "cash", due, returns = returns)

    private fun returned(paise: Long, id: String = "r$paise") = LoanReturn(id, paise, day.plusDays(1), "bank")
    private fun writtenOff(paise: Long) = LoanReturn("off", paise, day.plusDays(2), isWrittenOff = true)

    @Test
    fun `part returns lower what is left until nothing is`() {
        val open = loan(returns = listOf(returned(1_000_00)))
        assertEquals(2_000_00L, open.leftPaise)
        assertTrue(open.isOpen)
        assertEquals("a new return", 2_000_00L, open.mostFor(null))
        assertEquals("changing the one there is", 3_000_00L, open.mostFor("r100000"))

        val done = loan(returns = listOf(returned(1_000_00), returned(2_000_00)))
        assertEquals(0L, done.leftPaise)
        assertFalse(done.isOpen)
        // The same return noted on two phones.
        assertEquals(0L, loan(returns = listOf(returned(3_000_00, "a"), returned(3_000_00, "b"))).leftPaise)
    }

    @Test
    fun `borrowing, lending and returns are neither spending nor income`() {
        for (side in LoanSide.entries) {
            val entries = loan(side, returns = listOf(returned(1_000_00))).entries()
            assertEquals(2, entries.size)
            for (entry in entries) {
                assertEquals(0L, entry.spendingPaise)
                assertEquals(0L, entry.incomePaise)
                assertEquals(EntryType.Transfer, entry.shownType)
                assertNull(entry.categoryId)
            }
        }
    }

    @Test
    fun `money comes in when borrowed or paid back, and goes out otherwise`() {
        fun types(side: LoanSide) = loan(side, returns = listOf(returned(1_000_00))).entries().map { it.type }
        assertEquals(listOf(EntryType.Income, EntryType.Expense), types(LoanSide.Borrowed))
        assertEquals(listOf(EntryType.Expense, EntryType.Income), types(LoanSide.Lent))
    }

    @Test
    fun `only what is never paid back counts, on the day it is closed`() {
        val lost = loan(LoanSide.Lent, returns = listOf(returned(1_000_00), writtenOff(2_000_00)))
        assertFalse(lost.isOpen)
        assertEquals(1_000_00L, lost.returnedPaise)
        assertEquals(2_000_00L, lost.entries().sumOf { it.spendingPaise })
        assertEquals(0L, lost.entries().sumOf { it.incomePaise })
        val entry = lost.entries().last()
        assertEquals(LoanPartKind.Lost, entry.loan?.kind)
        assertEquals("system:other", entry.categoryId)
        assertEquals("no balance changes", "", entry.accountId)
        assertEquals(day.plusDays(2), entry.date)

        val kept = loan(LoanSide.Borrowed, returns = listOf(writtenOff(3_000_00)))
        assertEquals(3_000_00L, kept.entries().sumOf { it.incomePaise })
        assertEquals(0L, kept.entries().sumOf { it.spendingPaise })
    }

    @Test
    fun `totals leave out what is settled, and name the next date`() {
        val loans = listOf(
            loan(id = "a", due = day.plusDays(9), returns = listOf(returned(1_000_00))),
            loan(id = "b", side = LoanSide.Lent, paise = 500_00, due = day.plusDays(3)),
            loan(id = "c", side = LoanSide.Lent, paise = 700_00),
            loan(id = "d", due = day, returns = listOf(returned(3_000_00))),
        )
        val totals = loans.totals()
        assertEquals(2_000_00L, totals.owePaise)
        assertEquals(1_200_00L, totals.getPaise)
        assertEquals("b", totals.next?.id)
        assertEquals(listOf("d", "b", "a", "c"), loans.byDueDate().map { it.id })
        assertTrue(emptyList<Loan>().totals().isEmpty)
    }

    @Test
    fun `a reminder on the day, one more three days later, and none without a date`() {
        val due = loan(due = day)
        assertEquals(0, due.reminderStage(day.minusDays(1)))
        assertEquals(1, due.reminderStage(day))
        assertEquals(1, due.reminderStage(day.plusDays(2)))
        assertEquals(2, due.reminderStage(day.plusDays(3)))
        assertEquals(0, loan().reminderStage(day.plusYears(1)))
        assertEquals(0, loan(due = day, returns = listOf(returned(3_000_00))).reminderStage(day))
        assertFalse(due.isOverdue(day))
        assertTrue(due.isOverdue(day.plusDays(1)))
    }
}
