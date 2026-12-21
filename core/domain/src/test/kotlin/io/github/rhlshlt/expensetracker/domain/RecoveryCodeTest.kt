package io.github.rhlshlt.expensetracker.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryCodeTest {

    @Test
    fun `a code survives being written down and typed again`() {
        repeat(2_000) {
            val code = RecoveryCode.create()
            assertTrue(code.text, Regex("([0-9A-Z]{4}-){6}[0-9A-Z]{4}").matches(code.text))
            assertEquals(code, RecoveryCode.parse(code.text))
        }
    }

    @Test
    fun `small letters, spaces and confused characters are accepted`() {
        // Keep trying until the code has a 0 and a 1, so both confusions are really tested.
        val code = generateSequence { RecoveryCode.create() }.first { '0' in it.text && '1' in it.text }
        val sloppy = code.text.lowercase().replace("-", " ").replace('0', 'o').replaceFirst('1', 'l').replace('1', 'i')

        assertEquals(code, RecoveryCode.parse(sloppy))
    }

    @Test
    fun `spaces and dashes make no difference`() {
        repeat(2_000) {
            val code = RecoveryCode.create()
            // Nothing, a space, two spaces as on the screen, a new line, and the dashes a phone may put in.
            for (separator in listOf("", " ", "  ", "\n", "\u00A0", "\u2013", "\u2014", " - ")) {
                assertEquals(code, RecoveryCode.parse(" " + code.groups.joinToString(separator) + " "))
            }
        }
    }

    @Test
    fun `cleaning keeps only what counts`() {
        assertEquals("KP7M4XQ2", RecoveryCode.clean(" kp7m - 4xq2\n"))
        assertEquals("0011", RecoveryCode.clean("OoIl"))
        assertEquals(RecoveryCode.LENGTH, RecoveryCode.clean(RecoveryCode.create().text).length)
    }

    @Test
    fun `one wrong character is noticed`() {
        val text = RecoveryCode.create().text
        var missed = 0
        for (index in text.indices) {
            if (text[index] == '-') continue
            val wrong = text.toCharArray().also { it[index] = if (it[index] == '7') '8' else '7' }.concatToString()
            if (RecoveryCode.parse(wrong) != null) missed++
        }
        assertTrue("$missed mistakes were not noticed", missed <= 1) // 1 in 4096 may slip through
    }

    @Test
    fun `anything else is not a code`() {
        for (text in listOf("", "ABCD", "U".repeat(28), RecoveryCode.create().text + "A")) {
            assertNull(text, RecoveryCode.parse(text))
        }
    }

    @Test
    fun `the code is never printed by accident`() {
        val code = RecoveryCode.create()
        assertFalse(code.toString().contains(code.groups.first()))
    }
}
