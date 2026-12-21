package io.github.rhlshlt.expensetracker.domain

import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinTest {

    @Test
    fun `a PIN has six digits`() {
        assertTrue(isCompletePin("402817"))
        for (text in listOf("", "12345", "1234567", "12a456", "१२३४५६")) assertFalse(text, isCompletePin(text))
    }

    @Test
    fun `obvious PINs are recognised`() {
        for (pin in listOf("000000", "111111", "123456", "654321", "456789")) assertTrue(pin, isObviousPin(pin))
        for (pin in listOf("402817", "112233", "135790")) assertFalse(pin, isObviousPin(pin))
    }

    @Test
    fun `waiting starts after five wrong tries and grows to an hour`() {
        assertEquals(Duration.ZERO, waitAfterWrongPins(4))
        val waits = (5..10).map(::waitAfterWrongPins)
        assertEquals(waits.sorted(), waits)
        assertEquals(Duration.ofHours(1), waits.last())
    }
}
