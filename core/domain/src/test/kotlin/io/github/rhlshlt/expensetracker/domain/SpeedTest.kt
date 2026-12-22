package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate
import java.time.YearMonth
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A busy group: everything the group screens work out must stay quick (requirement NFR-009). */
class SpeedTest {

    private val people = List(10) { "m$it" }
    private val group = Group("g", "Flat", "rent", people.map { Member(it, it, isMe = it == "m0", hasAccount = true) })

    private fun expenses(count: Int): List<SharedExpense> {
        val random = Random(9)
        val start = LocalDate.of(2025, 1, 1)
        return List(count) { index ->
            val total = random.nextLong(100, 500_000)
            val payer = people.random(random)
            val shares = checkNotNull(splitExpense(SplitType.Equal, total, people.associateWith { 1L }, "e$index"))
            SharedExpense(
                "e$index", "g", "Item $index", "system:food", total, start.plusDays(index % 700L), SplitType.Equal,
                listOf(Paid(payer, total)), shares, createdBy = payer,
            )
        }
    }

    @Test
    fun `5000 expenses are worked out in well under a second`() {
        val all = expenses(5_000)
        // The first round loads the code; only the next one counts.
        GroupLedger(group, all, emptyList()).payments
        val started = System.nanoTime()
        val ledger = GroupLedger(group, all, emptyList())
        val payments = ledger.payments
        val report = GroupReport(all)
        val paidByOne = all.count { GroupFilter(paidBy = "m3").matches(it) }
        val months = report.byMonth(YearMonth.of(2026, 12), count = 6)
        val tookMs = (System.nanoTime() - started) / 1_000_000

        assertEquals(0L, ledger.balances.values.sum())
        assertTrue(payments.size <= people.size - 1)
        assertEquals(all.sumOf { it.totalPaise }, report.totalPaise)
        assertEquals(6, months.size)
        assertTrue(paidByOne in 1 until all.size)
        assertTrue("took $tookMs ms", tookMs < 1_000)
    }
}
