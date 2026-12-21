package io.github.rhlshlt.expensetracker.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyTest {

    @Test
    fun `uses Indian grouping`() {
        assertEquals("₹0", formatRupees(0))
        assertEquals("₹999", formatRupees(999_00))
        assertEquals("₹1,000", formatRupees(1_000_00))
        assertEquals("₹99,999", formatRupees(99_999_00))
        assertEquals("₹1,23,456.50", formatRupees(1_23_456_50))
        assertEquals("₹12,34,56,789", formatRupees(12_34_56_789_00))
    }

    @Test
    fun `shows paise when there are any or when asked`() {
        assertEquals("₹0.05", formatRupees(5))
        assertEquals("₹367.50", formatRupees(367_50))
        assertEquals("₹840", formatRupees(840_00))
        assertEquals("₹840.00", formatRupees(840_00, alwaysShowPaise = true))
    }

    @Test
    fun `puts the minus sign before the symbol`() {
        assertEquals("−₹120", formatRupees(-120_00))
        assertEquals("−₹0.05", formatRupees(-5))
    }

    @Test
    fun `formats the largest possible values without overflowing`() {
        assertEquals("₹92,23,37,20,36,85,47,758.07", formatRupees(Long.MAX_VALUE))
        assertEquals("−₹92,23,37,20,36,85,47,758.08", formatRupees(Long.MIN_VALUE))
    }

    @Test
    fun `reads typed amounts`() {
        assertEquals(840_00L, parseRupees("840"))
        assertEquals(367_50L, parseRupees("367.5"))
        assertEquals(1_23_456_50L, parseRupees(" ₹1,23,456.50 "))
        assertEquals(50L, parseRupees(".5"))
        assertEquals(5_00L, parseRupees("5."))
        assertEquals(840_50L, parseRupees("८४०.५०"))
        assertEquals(0L, parseRupees("0"))
    }

    @Test
    fun `rejects anything unclear`() {
        for (input in listOf("", " ", ".", "₹", "-5", "1.234", "1.2.3", "12a", "1e3", "99999999999")) {
            assertNull("\"$input\" should be rejected", parseRupees(input))
        }
    }

    @Test
    fun `reading back a formatted amount gives the same amount`() {
        for (paise in listOf(0L, 1L, 99L, 100L, 100_000_00L, 123_456_789_01L)) {
            assertEquals(paise, parseRupees(formatRupees(paise)))
        }
    }

    @Test
    fun `an amount field accepts only what can become an amount`() {
        for (input in listOf("", ".", "5", "5.", "5.2", "5.25", "0")) {
            assertTrue("\"$input\" should be allowed", isAmountInProgress(input))
        }
        for (input in listOf("5.255", "5..", "-", "a", "5 0", "99999999999")) {
            assertFalse("\"$input\" should be refused", isAmountInProgress(input))
        }
    }

    @Test
    fun `an amount survives being edited`() {
        assertEquals("1234.50", amountForEditing(1234_50))
        assertEquals("840", amountForEditing(840_00))
        for (paise in listOf(1L, 99L, 100L, 1_23_456_50L)) {
            assertEquals(paise, parseRupees(amountForEditing(paise)))
        }
    }
}
