package io.github.rhlshlt.expensetracker.personal

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** Everything, only personal entries, all groups, or one group. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScopeChoice(groups: List<Destination>, scope: EntryScope, onChoose: (EntryScope) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceChip(stringResource(R.string.filter_all), scope == EntryScope.All, { onChoose(EntryScope.All) })
        ChoiceChip(stringResource(R.string.destination_personal), scope == EntryScope.Personal, { onChoose(EntryScope.Personal) })
        if (groups.size == 1) {
            ChoiceChip(stringResource(R.string.filter_groups), scope == EntryScope.Groups, { onChoose(EntryScope.Groups) })
        } else {
            GroupChoice(groups, scope, onChoose)
        }
    }
}

/** One chip with a list, so that many groups do not fill the screen. It shows the chosen group's name. */
@Composable
private fun GroupChoice(groups: List<Destination>, scope: EntryScope, onChoose: (EntryScope) -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    val chosen = groups.find { scope == EntryScope.Group(it.id) }

    fun choose(choice: EntryScope) {
        isOpen = false
        onChoose(choice)
    }
    Box {
        FilterChip(
            selected = scope == EntryScope.Groups || scope is EntryScope.Group,
            onClick = { isOpen = true },
            label = { Text(chosen?.name ?: stringResource(R.string.filter_groups)) },
            trailingIcon = { Icon(painterResource(UiR.drawable.ic_expand), contentDescription = null, Modifier.size(FilterChipDefaults.IconSize)) },
        )
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.analytics_all_groups)) }, onClick = { choose(EntryScope.Groups) })
            for (group in groups) {
                DropdownMenuItem(text = { Text(group.name) }, onClick = { choose(EntryScope.Group(group.id)) })
            }
        }
    }
}

/** Arrows for the month before and after; the name opens a list to jump further. */
@Composable
internal fun MonthSwitcher(month: YearMonth, latest: YearMonth, onShow: (YearMonth) -> Unit) {
    var isChoosing by rememberSaveable { mutableStateOf(false) }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onShow(month.minusMonths(1)) }) {
            Icon(painterResource(UiR.drawable.ic_previous), stringResource(R.string.month_previous))
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clickable(onClickLabel = stringResource(R.string.month_choose), role = Role.Button) { isChoosing = true }
                .semantics { heading() },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = month.label("LLLL yyyy"),
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            Icon(painterResource(UiR.drawable.ic_expand), contentDescription = null)
        }
        IconButton(onClick = { onShow(month.plusMonths(1)) }, enabled = month < latest) {
            Icon(painterResource(UiR.drawable.ic_next), stringResource(R.string.month_next))
        }
    }
    if (isChoosing) {
        MonthDialog(
            month = month,
            latest = latest,
            onChoose = {
                isChoosing = false
                onShow(it)
            },
            onDismiss = { isChoosing = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthDialog(month: YearMonth, latest: YearMonth, onChoose: (YearMonth) -> Unit, onDismiss: () -> Unit) {
    var year by rememberSaveable { mutableIntStateOf(month.year) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { year-- }) {
                    Icon(painterResource(UiR.drawable.ic_previous), stringResource(R.string.year_previous))
                }
                Text(YearMonth.of(year, 1).label("yyyy"), Modifier.weight(1f), textAlign = TextAlign.Center)
                IconButton(onClick = { year++ }, enabled = year < latest.year) {
                    Icon(painterResource(UiR.drawable.ic_next), stringResource(R.string.year_next))
                }
            }
        },
        text = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                for (number in 1..12) {
                    val choice = YearMonth.of(year, number)
                    FilterChip(
                        selected = choice == month,
                        onClick = { onChoose(choice) },
                        label = { Text(choice.label("LLL")) },
                        enabled = choice <= latest,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun YearMonth.label(pattern: String): String =
    format(DateTimeFormatter.ofPattern(pattern, LocalConfiguration.current.locales[0]))
