package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryFilterTest {

    private val dinner = Entry(
        id = "dinner",
        type = EntryType.Expense,
        accountId = "bank",
        amountPaise = 1_249_50,
        categoryId = "system:food",
        description = "Dinner at Martin's",
        date = LocalDate.of(2026, 12, 13),
        tags = listOf("Goa Trip"),
    )
    private val names = listOf("Beta Bank", "Food")

    @Test
    fun `an empty filter matches everything`() {
        assertTrue(EntryFilter().matches(dinner, names))
        assertTrue(EntryFilter(text = "   ").matches(dinner, names))
    }

    @Test
    fun `text is found in every visible part of an entry`() {
        for (text in listOf("dinner", "MARTIN", "food", "beta", "goa", "#goa", "1249", "1,249.50", "₹1,249")) {
            assertTrue("\"$text\" should match", EntryFilter(text = text).matches(dinner, names))
        }
    }

    @Test
    fun `all words are needed, in any order`() {
        assertTrue(EntryFilter(text = "food dinner").matches(dinner, names))
        assertFalse(EntryFilter(text = "dinner lunch").matches(dinner, names))
    }

    @Test
    fun `text in Hindi is found`() {
        assertTrue(EntryFilter(text = "खाना").matches(dinner, listOf("बैंक", "खाना")))
    }

    @Test
    fun `each choice narrows the list`() {
        val matching = listOf(
            EntryFilter(type = EntryType.Expense),
            EntryFilter(accountId = "bank"),
            EntryFilter(categoryId = "system:food"),
            EntryFilter(tag = "goa trip"),
        )
        val other = listOf(
            EntryFilter(type = EntryType.Income),
            EntryFilter(accountId = "cash"),
            EntryFilter(categoryId = "system:rent"),
            EntryFilter(tag = "goa"),
        )
        for (filter in matching) assertTrue("$filter", filter.matches(dinner, names))
        for (filter in other) assertFalse("$filter", filter.matches(dinner, names))
    }

    @Test
    fun `a transfer is found under both of its accounts`() {
        val transfer = Entry("t", EntryType.Transfer, "bank", "cash", 100, date = dinner.date)

        assertTrue(EntryFilter(accountId = "bank").matches(transfer, emptyList()))
        assertTrue(EntryFilter(accountId = "cash").matches(transfer, emptyList()))
    }

    @Test
    fun `date and amount limits include the limit itself`() {
        val day = dinner.date
        assertTrue(EntryFilter(from = day, to = day).matches(dinner, names))
        assertFalse(EntryFilter(from = day.plusDays(1)).matches(dinner, names))
        assertFalse(EntryFilter(to = day.minusDays(1)).matches(dinner, names))

        assertTrue(EntryFilter(minPaise = 1_249_50, maxPaise = 1_249_50).matches(dinner, names))
        assertFalse(EntryFilter(minPaise = 1_249_51).matches(dinner, names))
        assertFalse(EntryFilter(maxPaise = 1_249_49).matches(dinner, names))
    }

    @Test
    fun `tags are tidied and compared without regard to capitals`() {
        assertEquals("Goa Trip", cleanTag("  #Goa   Trip "))
        assertNull(cleanTag(" # "))
        assertNull(cleanTag(""))
        assertEquals(30, cleanTag("x".repeat(50))?.length)

        assertEquals(listOf("Goa"), listOf("Goa").withTag("goa"))
        assertEquals(listOf("Goa", "Work"), listOf("Goa").withTag("Work"))
        assertEquals(emptyList<String>(), listOf("Goa").withoutTag("GOA"))
    }

    @Test
    fun `entries can be limited to personal ones, or to the user's part of one group`() {
        val share = dinner.copy(id = "share", group = GroupPart("goa", "Goa", GroupPartKind.Expense, sharePaise = 400_00))
        assertTrue(EntryFilter(onlyPersonal = true).matches(dinner, names))
        assertFalse(EntryFilter(onlyPersonal = true).matches(share, names))
        assertTrue(EntryFilter(groupId = "goa").matches(share, names))
        assertFalse(EntryFilter(groupId = "goa").matches(dinner, names))
        assertFalse(EntryFilter(groupId = "flat").matches(share, names))
    }
}
