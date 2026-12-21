package io.github.rhlshlt.expensetracker.ui

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeGroupsTest {

    @Test
    fun `a code is shown in groups of four`() {
        assertEquals("", shown(""))
        assertEquals("KP7M", shown("KP7M"))
        assertEquals("KP7M 4", shown("KP7M4"))
        assertEquals("KP7M 4XQ2 N9TD W3HC 8RVE Z6JA 5BGK", shown("KP7M4XQ2N9TDW3HC8RVEZ6JA5BGK"))
    }

    @Test
    fun `the cursor stays at the same character`() {
        for (length in 0..30) {
            val result = CodeGroups.filter(AnnotatedString("A".repeat(length)))
            for (offset in 0..length) {
                val there = result.offsetMapping.originalToTransformed(offset)
                assertTrue("$offset of $length", there in 0..result.text.length)
                assertEquals("$offset of $length", offset, result.offsetMapping.transformedToOriginal(there))
            }
            for (offset in 0..result.text.length) {
                assertTrue(result.offsetMapping.transformedToOriginal(offset) in 0..length)
            }
        }
    }

    private fun shown(code: String) = CodeGroups.filter(AnnotatedString(code)).text.text
}
