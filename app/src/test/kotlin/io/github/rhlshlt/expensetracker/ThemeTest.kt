package io.github.rhlshlt.expensetracker

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.rhlshlt.expensetracker.settings.ThemeSettings
import io.github.rhlshlt.expensetracker.ui.ExpenseTheme
import io.github.rhlshlt.expensetracker.ui.ThemeChoice
import io.github.rhlshlt.expensetracker.ui.ThemeColor
import io.github.rhlshlt.expensetracker.ui.ThemeMode
import io.github.rhlshlt.expensetracker.ui.scheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

@RunWith(AndroidJUnit4::class)
class ThemeTest {

    @get:Rule(order = 0)
    val storage = FakeRepositoryRule()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val preferences = context.getSharedPreferences("theme", Context.MODE_PRIVATE)

    @Test
    fun `a chosen theme is used at once and kept`() {
        val settings = GlobalContext.get().get<ThemeSettings>()
        lateinit var colors: ColorScheme
        compose.setContent {
            val choice by settings.choice.collectAsState()
            ExpenseTheme(choice) {
                colors = MaterialTheme.colorScheme
                ExpenseApp(openLock(), null)
            }
        }
        compose.onNodeWithContentDescription("Settings").performClick()
        button("Theme").performScrollTo().performClick()
        button("Same as phone").assertIsSelected()
        button("Teal").performScrollTo().assertIsSelected()

        button("Always dark").performScrollTo().performClick()
        button("Blue").performScrollTo().performClick()
        button("Blue").assertIsSelected()

        compose.runOnIdle { assertEquals(ThemeColor.Blue.scheme(context, isDark = true).primary, colors.primary) }
        assertEquals("after closing the app", ThemeChoice(ThemeMode.Dark, ThemeColor.Blue), ThemeSettings(preferences).choice.value)
    }

    @Test
    fun `nothing saved, or something unknown, is the usual look`() {
        assertEquals(ThemeChoice(ThemeMode.Phone, ThemeColor.Teal), ThemeSettings(preferences).choice.value)
        preferences.edit { putString("mode", "Light").putString("color", "Rainbow") }
        assertEquals(ThemeChoice(ThemeMode.Light, ThemeColor.Teal), ThemeSettings(preferences).choice.value)
    }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())
}
