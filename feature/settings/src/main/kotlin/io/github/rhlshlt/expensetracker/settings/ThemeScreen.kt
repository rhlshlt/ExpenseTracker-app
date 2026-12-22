package io.github.rhlshlt.expensetracker.settings

import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import io.github.rhlshlt.expensetracker.ui.ThemeChoice
import io.github.rhlshlt.expensetracker.ui.ThemeColor
import io.github.rhlshlt.expensetracker.ui.ThemeMode
import io.github.rhlshlt.expensetracker.ui.canMatchWallpaper
import io.github.rhlshlt.expensetracker.ui.isDark
import io.github.rhlshlt.expensetracker.ui.scheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The look of the app on this phone. It is not synced, so a tablet can look different. */
class ThemeSettings(private val preferences: SharedPreferences) {

    // A name from a newer version of the app falls back to the usual look.
    private val mutableChoice = MutableStateFlow(
        ThemeChoice(
            mode = ThemeMode.entries.find { it.name == preferences.getString(MODE, null) } ?: ThemeMode.Phone,
            color = ThemeColor.entries.find { it.name == preferences.getString(COLOR, null) } ?: ThemeColor.Teal,
        ),
    )
    val choice: StateFlow<ThemeChoice> = mutableChoice.asStateFlow()

    fun set(choice: ThemeChoice) {
        preferences.edit {
            putString(MODE, choice.mode.name)
            putString(COLOR, choice.color.name)
        }
        mutableChoice.value = choice
    }

    private companion object {
        const val MODE = "mode"
        const val COLOR = "color"
    }
}

/** Every choice is applied at once, so the screen itself shows how it looks. */
@Composable
fun ThemeScreen(settings: ThemeSettings, onClose: () -> Unit) {
    val choice by settings.choice.collectAsStateWithLifecycle()

    ListScaffold(stringResource(R.string.theme), onClose) {
        Choices(R.string.theme_mode) {
            for (mode in ThemeMode.entries) {
                ChoiceRow(mode.label, choice.mode == mode, { settings.set(choice.copy(mode = mode)) })
            }
        }
        Choices(R.string.theme_color) {
            for (color in ThemeColor.entries) {
                if (color == ThemeColor.Wallpaper && !canMatchWallpaper()) continue
                ChoiceRow(color.label, choice.color == color, { settings.set(choice.copy(color = color)) }) {
                    Swatch(color, choice.mode.isDark())
                }
            }
        }
        Text(
            text = stringResource(R.string.theme_note),
            modifier = Modifier.padding(vertical = 16.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun Choices(@StringRes title: Int, rows: @Composable () -> Unit) {
    Column(Modifier.padding(top = 12.dp).selectableGroup()) {
        Text(
            text = stringResource(title),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        rows()
    }
}

@Composable
private fun ChoiceRow(@StringRes label: Int, isSelected: Boolean, onSelect: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 56.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = isSelected, onClick = null)
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        trailing()
    }
}

/** The colour of buttons, and the paler one of cards. */
@Composable
private fun Swatch(color: ThemeColor, isDark: Boolean) {
    val context = LocalContext.current
    val scheme = remember(context, color, isDark) { color.scheme(context, isDark) }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (shown in listOf(scheme.primary, scheme.secondaryContainer)) {
            Box(Modifier.size(28.dp).background(shown, CircleShape))
        }
    }
}

private val ThemeMode.label: Int
    get() = when (this) {
        ThemeMode.Phone -> R.string.theme_phone
        ThemeMode.Light -> R.string.theme_light
        ThemeMode.Dark -> R.string.theme_dark
    }

private val ThemeColor.label: Int
    get() = when (this) {
        ThemeColor.Teal -> R.string.theme_teal
        ThemeColor.Blue -> R.string.theme_blue
        ThemeColor.Purple -> R.string.theme_purple
        ThemeColor.Rose -> R.string.theme_rose
        ThemeColor.Wallpaper -> R.string.theme_wallpaper
    }
