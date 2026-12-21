package io.github.rhlshlt.expensetracker.domain

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BillTest {

    private fun item(id: String, paise: Long, vararg people: Pair<String, Int>) = BillItem(id, ItemKind.Item, id, paise, people.toMap())
    private fun extra(kind: ItemKind, paise: Long) = BillItem(kind.name, kind, paise = paise)
    private fun split(vararg items: BillItem) = splitBill(items.toList(), "seed")?.associate { it.memberId to it.paise }

    private val pizza = item("Pizza", 500_00, "a" to 1, "b" to 1)
    private val coke = item("Coke", 100_00, "a" to 1)
    private val fries = item("Fries", 200_00, "c" to 1)

    @Test
    fun `the example from the brief`() {
        assertEquals(mapOf("a" to 350_00L, "b" to 250_00L, "c" to 200_00L), split(pizza, coke, fries))
    }

    @Test
    fun `tax, tip and discount follow what everyone had`() {
        assertEquals(
            mapOf("a" to 367_50L, "b" to 262_50L, "c" to 210_00L),
            split(pizza, coke, fries, extra(ItemKind.Tax, 40_00)),
        )
        // 10% off, then a 10% tip on the original amount: back where it started.
        assertEquals(
            split(pizza, coke, fries),
            split(pizza, coke, fries, extra(ItemKind.Discount, 80_00), extra(ItemKind.Tip, 80_00)),
        )
        assertEquals(mapOf("a" to 175_00L, "b" to 125_00L, "c" to 100_00L), split(pizza, coke, fries, extra(ItemKind.Discount, 400_00)))
    }

    @Test
    fun `portions can be unequal`() {
        assertEquals(mapOf("a" to 200_00L, "b" to 100_00L), split(item("Pizza", 300_00, "a" to 2, "b" to 1)))
    }

    @Test
    fun `something missing gives no result`() {
        assertNull("no items", split(extra(ItemKind.Tax, 40_00)))
        assertNull("nobody had it", split(pizza, item("Ice cream", 50_00)))
        assertNull("everything for free", split(item("Water", 0, "a" to 1), extra(ItemKind.Tax, 5_00)))
        assertNull("discount takes everything", split(coke, extra(ItemKind.Discount, 100_00)))
    }

    @Test
    fun `a free item is fine beside others`() {
        assertEquals(mapOf("a" to 350_00L, "b" to 250_00L, "c" to 0L), split(pizza, coke, item("Water", 0, "c" to 1)))
    }

    @Test
    fun `random bills always add up, fairly and never below zero`() {
        val random = Random(3)
        repeat(20_000) { round ->
            val people = List(random.nextInt(1, 8)) { "m$it" }
            val items = List(random.nextInt(1, 10)) { index ->
                val eaters = people.shuffled(random).take(random.nextInt(1, people.size + 1))
                BillItem("$index", ItemKind.Item, "", random.nextLong(1, 3_000_00), eaters.associateWith { random.nextInt(1, 4) })
            }
            val food = items.sumOf { it.paise }
            val bill = items + extra(ItemKind.Tax, random.nextLong(0, food / 5 + 1)) +
                extra(ItemKind.Tip, random.nextLong(0, food / 10 + 1)) + extra(ItemKind.Discount, random.nextLong(0, food))
            val shares = checkNotNull(splitBill(bill, "$round"))

            assertEquals(billTotal(bill), shares.sumOf { it.paise })
            for (share in shares) {
                assertTrue("$share", share.paise >= 0)
                val had = items.sumOf { item -> item.paise.toDouble() * (item.portions[share.memberId] ?: 0) / item.portions.values.sum() }
                val exact = had * billTotal(bill) / food
                // At most one paisa for each item, and one for the extras.
                assertTrue("$share is not fair: $exact", abs(share.paise - exact) <= items.size + 1)
            }
        }
    }
}
