package io.github.rhlshlt.expensetracker.personal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.isAmountInProgress
import java.time.LocalDate
import io.github.rhlshlt.expensetracker.ui.R as UiR

private typealias ChangeChoices = ((FilterChoices) -> FilterChoices) -> Unit

/** The list behind the sheet updates straight away. Tapping a chosen chip again turns it off. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FilterSheet(
    state: EntriesState,
    choices: FilterChoices,
    onChange: ChangeChoices,
    onDismiss: () -> Unit,
    onOpenGroupReport: ((String) -> Unit)? = null,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state.groups.isNotEmpty()) ScopeFilter(state.groups, choices.scope, onChange, onOpenGroupReport)
            ChipGroup(stringResource(R.string.filter_kind)) {
                for (type in EntryType.entries) {
                    val chosen = choices.type == type
                    ChoiceChip(
                        text = stringResource(type.label),
                        selected = chosen,
                        onClick = { onChange { it.copy(type = type.unless(chosen)) } },
                    )
                }
            }
            DateFilter(choices.dates) { dates -> onChange { it.copy(dates = dates) } }
            ChipGroup(stringResource(R.string.category)) {
                for (category in state.categories) {
                    val chosen = choices.categoryId == category.id
                    // A removed category stays available here only while it is being used as a filter.
                    if (category.isArchived && !chosen) continue
                    ChoiceChip(
                        text = categoryName(category),
                        selected = chosen,
                        onClick = { onChange { it.copy(categoryId = category.id.unless(chosen)) } },
                        icon = categoryIcon(category.icon),
                    )
                }
            }
            ChipGroup(stringResource(R.string.filter_account)) {
                for (account in state.accounts) {
                    val chosen = choices.accountId == account.id
                    ChoiceChip(
                        text = account.name,
                        selected = chosen,
                        onClick = { onChange { it.copy(accountId = account.id.unless(chosen)) } },
                        icon = account.type.icon,
                    )
                }
            }
            if (state.tags.isNotEmpty()) {
                ChipGroup(stringResource(R.string.tags)) {
                    for (tag in state.tags) {
                        val chosen = choices.tag == tag
                        ChoiceChip("#$tag", chosen, { onChange { it.copy(tag = tag.unless(chosen)) } })
                    }
                }
            }
            ChipGroup(stringResource(R.string.amount)) {
                SmallAmountField(stringResource(R.string.filter_amount_min), choices.minAmount) { text ->
                    onChange { it.copy(minAmount = text) }
                }
                SmallAmountField(stringResource(R.string.filter_amount_max), choices.maxAmount) { text ->
                    onChange { it.copy(maxAmount = text) }
                }
            }
        }
        Button(
            onClick = onDismiss,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text(stringResource(R.string.filters_show))
        }
    }
}

@Composable
private fun SmallAmountField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (isAmountInProgress(it)) onChange(it) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        prefix = { Text("₹") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        singleLine = true,
    )
}

/** All entries, only personal ones, or the user's part of one group, with a way to the group's own report. */
@Composable
private fun ScopeFilter(groups: List<Destination>, scope: EntryScope, onChange: ChangeChoices, onOpenGroupReport: ((String) -> Unit)?) {
    ChipGroup(stringResource(R.string.filter_show)) {
        ChoiceChip(stringResource(R.string.filter_all), scope == EntryScope.All, { onChange { it.copy(scope = EntryScope.All) } })
        ChoiceChip(stringResource(R.string.destination_personal), scope == EntryScope.Personal, { onChange { it.copy(scope = EntryScope.Personal) } })
        ChoiceChip(stringResource(R.string.filter_groups), scope == EntryScope.Groups, { onChange { it.copy(scope = EntryScope.Groups) } })
        for (group in groups) {
            val chosen = scope == EntryScope.Group(group.id)
            ChoiceChip(group.name, chosen, { onChange { it.copy(scope = if (chosen) EntryScope.All else EntryScope.Group(group.id)) } })
        }
    }
    val chosen = (scope as? EntryScope.Group)?.id
    if (chosen != null && onOpenGroupReport != null) {
        Text(stringResource(R.string.filter_group_share), color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = { onOpenGroupReport(chosen) }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.filter_group_report))
        }
    }
}

/** Ready-made periods and a range of the user's choice. Also used by a group's report. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateFilter(choice: DateChoice, onChoose: (DateChoice) -> Unit) {
    var isPicking by rememberSaveable { mutableStateOf(false) }
    val presets = listOf(
        DateChoice.Today to R.string.filter_today,
        DateChoice.Yesterday to R.string.filter_yesterday,
        DateChoice.ThisWeek to R.string.filter_this_week,
        DateChoice.LastWeek to R.string.filter_last_week,
        DateChoice.ThisMonth to R.string.filter_this_month,
        DateChoice.LastMonth to R.string.filter_last_month,
        DateChoice.ThisYear to R.string.filter_this_year,
    )

    ChipGroup(stringResource(R.string.date)) {
        for ((preset, label) in presets) {
            val chosen = choice == preset
            ChoiceChip(
                text = stringResource(label),
                selected = chosen,
                onClick = { onChoose(preset.unless(chosen) ?: DateChoice.Any) },
            )
        }
        val range = choice as? DateChoice.Between
        ChoiceChip(
            text = range?.let { "${dayLabel(it.from)} – ${dayLabel(it.to)}" } ?: stringResource(R.string.filter_dates),
            selected = range != null,
            onClick = { if (range == null) isPicking = true else onChoose(DateChoice.Any) },
            icon = UiR.drawable.ic_calendar,
        )
    }

    if (isPicking) {
        val today = LocalDate.now()
        val picker = rememberDateRangePickerState(
            initialDisplayedMonthMillis = dateToUtcMillis(today),
            selectableDates = remember(today) { DaysBetween(LocalDate.MIN, today) },
        )
        DatePickerDialog(
            onDismissRequest = { isPicking = false },
            confirmButton = {
                TextButton(
                    enabled = picker.selectedStartDateMillis != null,
                    onClick = {
                        picker.selectedStartDateMillis?.let { start ->
                            // Choosing one day means just that day.
                            val end = picker.selectedEndDateMillis ?: start
                            val between = DateChoice.Between(utcMillisToDate(start), utcMillisToDate(end))
                            onChoose(between)
                        }
                        isPicking = false
                    },
                ) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { isPicking = false }) { Text(stringResource(R.string.cancel)) }
            },
        ) {
            DateRangePicker(picker, Modifier.weight(1f))
        }
    }
}

private fun <T : Any> T.unless(condition: Boolean): T? = if (condition) null else this
