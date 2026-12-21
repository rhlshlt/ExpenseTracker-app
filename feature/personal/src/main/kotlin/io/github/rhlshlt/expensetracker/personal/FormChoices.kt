package io.github.rhlshlt.expensetracker.personal

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.CategoryKind
import io.github.rhlshlt.expensetracker.domain.EntryType
import java.time.LocalDate
import java.util.concurrent.TimeUnit

// Choices shared by the entry form and the recurring entry form.

@Composable
fun CategoryChoices(categories: List<Category>, selectedId: String?, onSelect: (String) -> Unit, onAdd: (() -> Unit)?) {
    ChipGroup(stringResource(R.string.category)) {
        for (category in categories) {
            ChoiceChip(
                text = categoryName(category),
                selected = category.id == selectedId,
                onClick = { onSelect(category.id) },
                icon = categoryIcon(category.icon),
            )
        }
        if (onAdd != null) TextButton(onClick = onAdd) { Text(stringResource(R.string.category_add)) }
    }
}

/** One group of accounts, or two for a transfer. */
@Composable
fun AccountChoices(
    type: EntryType,
    accounts: List<Account>,
    accountId: String?,
    toAccountId: String?,
    showProblems: Boolean,
    onSelect: (String) -> Unit,
    onSelectTo: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val fromLabel = when (type) {
        EntryType.Expense -> R.string.account_paid_from
        EntryType.Income, EntryType.Refund -> R.string.account_received_in
        EntryType.Transfer -> R.string.account_from
    }
    val missing = stringResource(R.string.account_missing)

    ChipGroup(stringResource(fromLabel), missing.takeIf { showProblems && accountId == null }) {
        for (account in accounts) {
            ChoiceChip(account.name, account.id == accountId, { onSelect(account.id) }, account.type.icon)
        }
    }
    if (type == EntryType.Transfer) {
        ChipGroup(stringResource(R.string.account_to), missing.takeIf { showProblems && toAccountId == null }) {
            for (account in accounts.filter { it.id != accountId }) {
                ChoiceChip(account.name, account.id == toAccountId, { onSelectTo(account.id) }, account.type.icon)
            }
            TextButton(onClick = onAdd) { Text(stringResource(R.string.account_add)) }
        }
    }
}

/** Null for a transfer, which has no category. */
internal val EntryType.categoryKind: CategoryKind?
    get() = when (this) {
        EntryType.Expense, EntryType.Refund -> CategoryKind.Expense
        EntryType.Income -> CategoryKind.Income
        EntryType.Transfer -> null
    }

/** Offers the days between [earliest] and [latest]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateDialog(
    date: LocalDate,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    earliest: LocalDate = LocalDate.MIN,
    latest: LocalDate = LocalDate.MAX,
) {
    // The picker works in UTC milliseconds, so convert by whole days and never by time zone.
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = dateToUtcMillis(date),
        selectableDates = remember(earliest, latest) { DaysBetween(earliest, latest) },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    picker.selectedDateMillis?.let { onPick(utcMillisToDate(it)) }
                    onDismiss()
                },
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) {
        DatePicker(picker)
    }
}

internal fun dateToUtcMillis(date: LocalDate): Long = TimeUnit.DAYS.toMillis(date.toEpochDay())

internal fun utcMillisToDate(millis: Long): LocalDate =
    LocalDate.ofEpochDay(Math.floorDiv(millis, TimeUnit.DAYS.toMillis(1)))

@OptIn(ExperimentalMaterial3Api::class)
internal class DaysBetween(private val earliest: LocalDate, private val latest: LocalDate) : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long) = utcMillisToDate(utcTimeMillis) in earliest..latest
    override fun isSelectableYear(year: Int) = year in earliest.year..latest.year
}
