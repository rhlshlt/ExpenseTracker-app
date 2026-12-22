package io.github.rhlshlt.expensetracker.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/** Text must reach a contrast of 4.5:1 in both themes (docs/07-ux-design.md). */
class ThemeContrastTest {

    @Test
    fun `light theme is readable`() = checkAll(lightColors)

    @Test
    fun `dark theme is readable`() = checkAll(darkColors)

    @Test
    fun `the other colours are readable`() =
        listOf(blueLight, blueDark, purpleLight, purpleDark, roseLight, roseDark).forEach(::checkAll)

    private fun checkAll(colors: ColorScheme) = with(colors) {
        check("primary", onPrimary, primary)
        check("primaryContainer", onPrimaryContainer, primaryContainer)
        check("secondary", onSecondary, secondary)
        check("secondaryContainer", onSecondaryContainer, secondaryContainer)
        check("tertiary", onTertiary, tertiary)
        check("tertiaryContainer", onTertiaryContainer, tertiaryContainer)
        check("error", onError, error)
        check("errorContainer", onErrorContainer, errorContainer)
        check("inverseSurface", inverseOnSurface, inverseSurface)
        for (background in listOf(surface, surfaceContainerLow, surfaceContainer, surfaceContainerHighest)) {
            check("surface", onSurface, background)
            check("muted text", onSurfaceVariant, background)
        }
        check("primary text", primary, surface)
        check("error text", error, surface)
        // The summary on Analytics.
        check("error text on a card", error, secondaryContainer)
        check("muted text on a card", onSurfaceVariant, secondaryContainer)
    }

    private fun check(name: String, text: Color, background: Color) {
        val (dark, light) = listOf(text.luminance(), background.luminance()).sorted()
        val contrast = (light + 0.05f) / (dark + 0.05f)
        assertTrue("$name has a contrast of only $contrast", contrast >= 4.5f)
    }
}
