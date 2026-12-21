package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupsTest {

    private val date = LocalDate.of(2026, 12, 14)
    private val people = listOf("a", "b", "c")

    private fun group(ids: List<String> = people, fewest: Boolean = true) =
        Group("g", "Goa", "travel", ids.map { Member(it, it.uppercase(), isMe = it == "a") }, fewest)

    private fun expense(paid: Map<String, Long>, shares: Map<String, Long>, id: String = "e") = SharedExpense(
        id, "g", "Dinner", "system:food", paid.values.sum(), date, SplitType.Exact,
        paid.map { Paid(it.key, it.value) }, shares.map { Share(it.key, it.value) },
    )

    private fun equal(total: Long, payer: String, ids: List<String> = people, id: String = "e") = SharedExpense(
        id, "g", "Dinner", "system:food", total, date, SplitType.Equal, listOf(Paid(payer, total)),
        checkNotNull(splitExpense(SplitType.Equal, total, ids.associateWith { 1L }, id)),
    )

    private fun Map<String, Long>.after(payments: List<Payment>): Map<String, Long> {
        val result = toMutableMap()
        for (payment in payments) {
            result.merge(payment.fromId, payment.paise, Long::plus)
            result.merge(payment.toId, -payment.paise, Long::plus)
        }
        return result
    }

    @Test
    fun `100 rupees for three people leaves one paisa, given to a different person each time`() {
        val lucky = (1..300).groupingBy { id ->
            val shares = checkNotNull(splitExpense(SplitType.Equal, 100_00, people.associateWith { 1L }, "expense-$id"))
            assertEquals(listOf(33_33L, 33_33L, 33_34L), shares.map { it.paise }.sorted())
            shares.maxBy { it.paise }.memberId
        }.eachCount()

        assertEquals(setOf("a", "b", "c"), lucky.keys)
        assertTrue(lucky.toString(), lucky.values.all { it > 60 })
    }

    @Test
    fun `every way of splitting adds up exactly`() {
        val random = Random(7)
        repeat(20_000) { round ->
            val ids = List(random.nextInt(1, 9)) { "m$it" }
            val total = random.nextLong(1, 10_000_000_00)
            val weights = ids.associateWith { random.nextLong(0, 1000) } + ("m0" to 1L)
            val shares = checkNotNull(splitExpense(SplitType.Shares, total, weights, "$round"))
            assertEquals(total, shares.sumOf { it.paise })
            for (share in shares) {
                val exact = total.toDouble() * weights.getValue(share.memberId) / weights.values.sum()
                assertTrue("$share is not fair: $exact", kotlin.math.abs(share.paise - exact) < 1.001)
            }
        }
    }

    @Test
    fun `the order of people does not change the result`() {
        val one = divide(100_01, mapOf("a" to 1L, "b" to 1L, "c" to 1L), "x")
        val two = divide(100_01, mapOf("c" to 1L, "a" to 1L, "b" to 1L), "x")
        assertEquals(one, two)
    }

    @Test
    fun `percentages and exact amounts have to fit`() {
        val percent = splitExpense(SplitType.Percent, 840_00, mapOf("a" to 50_00L, "b" to 33_33L, "c" to 16_67L), "x")
        assertEquals(listOf(420_00L, 279_97L, 140_03L), percent?.map { it.paise })
        assertEquals(50_00L, percent?.first()?.input)
        assertNull(splitExpense(SplitType.Percent, 840_00, mapOf("a" to 99_99L), "x"))

        assertNull(splitExpense(SplitType.Exact, 840_00, mapOf("a" to 839_99L), "x"))
        assertEquals(2, splitExpense(SplitType.Exact, 840_00, mapOf("a" to 800_00L, "b" to 40_00L, "c" to 0L), "x")?.size)
        assertNull("nobody chosen", splitExpense(SplitType.Equal, 840_00, mapOf("a" to 0L), "x"))
    }

    @Test
    fun `an expense that does not add up cannot exist`() {
        assertThrows(IllegalArgumentException::class.java) { expense(mapOf("a" to 100L), mapOf("b" to 99L)) }
        assertThrows(IllegalArgumentException::class.java) { expense(mapOf("a" to 100L), mapOf("b" to 101L, "c" to -1L)) }
    }

    @Test
    fun `the example from the plan`() {
        val dinner = expense(mapOf("a" to 840_00L), mapOf("a" to 367_50L, "b" to 262_50L, "c" to 210_00L))
        val ledger = GroupLedger(group(), listOf(dinner), emptyList())

        assertEquals(472_50L, ledger.myBalance)
        assertEquals(listOf(Payment("b", "a", 262_50), Payment("c", "a", 210_00)), ledger.payments)

        val settled = GroupLedger(group(), listOf(dinner), listOf(Settlement("s", "g", "b", "a", 262_50, date)))
        assertEquals(mapOf("a" to 210_00L, "b" to 0L, "c" to -210_00L), settled.balances)
        assertEquals(listOf(Payment("c", "a", 210_00)), settled.payments)
    }

    @Test
    fun `a chain of debts becomes one payment, unless people want to pay exactly whom they owe`() {
        // A paid 100 for B, and B paid 100 for C.
        val expenses = listOf(
            expense(mapOf("a" to 100_00L), mapOf("b" to 100_00L), "1"),
            expense(mapOf("b" to 100_00L), mapOf("c" to 100_00L), "2"),
        )
        assertEquals(listOf(Payment("c", "a", 100_00)), GroupLedger(group(), expenses, emptyList()).payments)
        assertEquals(
            setOf(Payment("b", "a", 100_00), Payment("c", "b", 100_00)),
            GroupLedger(group(fewest = false), expenses, emptyList()).payments.toSet(),
        )
    }

    @Test
    fun `finds separate circles that a simple method misses`() {
        // Largest with largest needs 4 payments here. Two circles, 5+3 and 4+4, need only 3.
        val balances = mapOf("a" to 5L, "b" to 3L, "c" to -8L, "d" to 4L, "e" to -4L)
        assertEquals(3, fewestPayments(balances).size)
    }

    @Test
    fun `random groups always settle completely, with at most one payment less than people`() {
        val random = Random(11)
        repeat(400) { round ->
            val ids = List(random.nextInt(2, if (round % 20 == 0) 19 else 9)) { "m$it" }
            val expenses = List(random.nextInt(1, 15)) { index ->
                val total = random.nextLong(2, 50_000_00)
                val first = random.nextLong(1, total)
                val payers = ids.shuffled(random).take(2)
                SharedExpense(
                    "$round-$index", "g", "", "system:food", total, date, SplitType.Shares,
                    listOf(Paid(payers[0], first), Paid(payers[1], total - first)),
                    checkNotNull(splitExpense(SplitType.Shares, total, ids.associateWith { random.nextLong(1, 5) }, "$index")),
                )
            }
            val settlements = List(random.nextInt(0, 4)) {
                val (from, to) = ids.shuffled(random)
                Settlement("s$it", "g", from, to, random.nextLong(1, 9_000_00), date)
            }
            for (fewest in listOf(true, false)) {
                val ledger = GroupLedger(group(ids, fewest), expenses, settlements)
                assertEquals(0L, ledger.balances.values.sum())
                assertTrue(ledger.payments.all { it.paise > 0 })
                assertTrue("not settled", ledger.balances.after(ledger.payments).values.all { it == 0L })
                if (fewest) assertTrue(ledger.payments.size < ids.size)
            }
        }
    }

    @Test
    fun `members without money are not used and can be removed`() {
        val ledger = GroupLedger(group(people + "d"), listOf(equal(90, "a")), emptyList())
        assertTrue(ledger.isUsed("b"))
        assertEquals(false, ledger.isUsed("d"))
        assertEquals(0L, ledger.balances["d"])
    }

    @Test
    fun `only my share counts as spending, and settling up is neither spending nor income`() {
        fun part(kind: GroupPartKind, share: Long, paid: Long) = GroupPart("g", "Goa", kind, share, paid)
        val dinner = Entry("e", EntryType.Expense, "bank", null, 367_50, "system:food", "Dinner", date, group = part(GroupPartKind.Expense, 367_50, 840_00))
        val received = Entry("s", EntryType.Income, "bank", null, 262_50, date = date, group = part(GroupPartKind.Received, 0, 0))

        assertEquals(367_50L, dinner.spendingPaise)
        assertEquals(0L, received.spendingPaise)
        assertEquals(0L, received.incomePaise)
        assertEquals(EntryType.Transfer, received.shownType)
    }

    @Test
    fun `only whoever added an expense or paid for it may change it, while they are in the group`() {
        // "a" is the user; "b" and "c" have joined; "d" is a guest without the app.
        val members = listOf(
            Member("a", "", isMe = true, hasAccount = true),
            Member("b", "B", hasAccount = true),
            Member("c", "C", hasAccount = true),
            Member("d", "D"),
        )
        val trip = Group("g", "Goa", "travel", members)
        val byB = equal(300, "c").copy(createdBy = "b")

        assertTrue(byB.mayBeChangedIn(trip.copy(members = members.map { it.copy(isMe = it.id == "b") })))
        assertTrue("whoever paid", byB.mayBeChangedIn(trip.copy(members = members.map { it.copy(isMe = it.id == "c") })))
        assertEquals(false, byB.mayBeChangedIn(trip))
        assertEquals("an admin has no say over money", false, byB.mayBeChangedIn(trip.copy(isAdmin = true)))
        assertTrue("from before Version 2", byB.copy(createdBy = null).mayBeChangedIn(trip))

        // A guest who paid owns nothing until they join; the one who added it does.
        val forGuest = equal(300, "d").copy(createdBy = "a")
        assertTrue(forGuest.mayBeChangedIn(trip))

        // When nobody who owns it is left, the admins look after it.
        val gone = members.map { if (it.id == "b" || it.id == "c") it.copy(isActive = false) else it }
        assertEquals(false, byB.mayBeChangedIn(trip.copy(members = gone)))
        assertTrue(byB.mayBeChangedIn(trip.copy(members = gone, isAdmin = true)))
        assertEquals("not in a group that was left", false, byB.mayBeChangedIn(trip.copy(members = gone, isAdmin = true, isLeft = true)))

        val settlement = Settlement("s", "g", "b", "a", 100, date, createdBy = "b")
        assertTrue("both people in a settlement", settlement.mayBeChangedIn(trip))
        assertEquals(false, settlement.copy(toId = "c").mayBeChangedIn(trip))
    }

    @Test
    fun `a group that only records spending has contributions and no debts, and stops splitting only when settled`() {
        val family = group().copy(mode = GroupMode.Tracking)
        val paid = listOf(Paid("a", 5_000_00))
        val groceries = SharedExpense("e1", "g", "Groceries", "system:food", 5_000_00, date, SplitType.Exact, paid, paid.asOwnShares())
        val both = listOf(Paid("b", 2_000_00), Paid("c", 1_000_00))
        val rent = SharedExpense("e2", "g", "Rent", "system:rent", 3_000_00, date, SplitType.Exact, both, both.asOwnShares())
        val ledger = GroupLedger(family, listOf(groceries, rent), emptyList())

        assertTrue(ledger.balances.values.all { it == 0L })
        assertTrue(ledger.payments.isEmpty())
        assertEquals(8_000_00L, ledger.totalPaise)
        assertEquals(mapOf("a" to 5_000_00L, "b" to 2_000_00L, "c" to 1_000_00L), ledger.contributions)
        assertTrue("may start splitting", ledger.canSwitchTo(GroupMode.Split))

        val trip = GroupLedger(group(), listOf(equal(300, "a")), emptyList())
        assertEquals("not while someone owes", false, trip.canSwitchTo(GroupMode.Tracking))
        val settled = GroupLedger(group(), listOf(equal(300, "a")), listOf(Settlement("s1", "g", "b", "a", 100, date), Settlement("s2", "g", "c", "a", 100, date)))
        assertTrue(settled.canSwitchTo(GroupMode.Tracking))
    }
}
