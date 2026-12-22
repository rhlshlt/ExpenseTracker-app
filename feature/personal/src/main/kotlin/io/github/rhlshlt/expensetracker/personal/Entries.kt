package io.github.rhlshlt.expensetracker.personal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.ui.AmountText
import io.github.rhlshlt.expensetracker.ui.EmptyState
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import io.github.rhlshlt.expensetracker.ui.R as UiR

@Composable
fun EntriesScreen(
    onOpenEntry: (Entry) -> Unit,
    target: EntriesTarget? = null,
    onClose: (() -> Unit)? = null,
    onOpenGroupReport: ((String) -> Unit)? = null,
) {
    val viewModel = koinViewModel<EntriesViewModel> { if (target == null) parametersOf() else parametersOf(target) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val choices by viewModel.choices.collectAsStateWithLifecycle()
    var isFiltering by rememberSaveable { mutableStateOf(false) }

    val categoryNames = state?.categories.orEmpty().associate { it.id to categoryName(it) }
    LaunchedEffect(categoryNames) { viewModel.setCategoryNames(categoryNames) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
    ) {
        item(key = "title") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onClose != null) {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(UiR.drawable.ic_close), stringResource(UiR.string.close))
                    }
                }
                Text(
                    text = stringResource(R.string.entries_title),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
        }
        val loaded = state ?: return@LazyColumn
        if (!loaded.hasEntries) {
            item(key = "empty") {
                EmptyState(
                    icon = UiR.drawable.ic_list,
                    title = stringResource(R.string.entries_empty_title),
                    message = stringResource(R.string.entries_empty_message),
                )
            }
            return@LazyColumn
        }
        item(key = "search") {
            SearchBar(
                choices = choices,
                onTextChange = { text -> viewModel.change { it.copy(text = text) } },
                onOpenFilters = { isFiltering = true },
                onClear = viewModel::clear,
            )
        }
        if (choices.isActive) item(key = "summary") { Summary(loaded) }
        if (loaded.days.isEmpty()) {
            item(key = "none") {
                EmptyState(
                    icon = UiR.drawable.ic_search,
                    title = stringResource(R.string.filter_none_title),
                    message = stringResource(R.string.filter_none_message),
                )
            }
        }
        for (day in loaded.days) {
            item(key = day.date.toString()) { DayHeader(day) }
            items(day.items, key = { it.entry.id }) { item ->
                EntryRow(item, onClick = { onOpenEntry(item.entry) }, modifier = Modifier.animateItem())
            }
        }
    }

    val loaded = state
    if (isFiltering && loaded != null) {
        FilterSheet(
            loaded,
            choices,
            viewModel::change,
            onDismiss = { isFiltering = false },
            onOpenGroupReport = onOpenGroupReport?.let { open ->
                { groupId ->
                    isFiltering = false
                    open(groupId)
                }
            },
        )
    }
}

@Composable
private fun SearchBar(
    choices: FilterChoices,
    onTextChange: (String) -> Unit,
    onOpenFilters: () -> Unit,
    onClear: () -> Unit,
) {
    Column(Modifier.padding(top = 12.dp)) {
        OutlinedTextField(
            value = choices.text,
            onValueChange = onTextChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.filter_search)) },
            leadingIcon = { Icon(painterResource(UiR.drawable.ic_search), contentDescription = null) },
            trailingIcon = if (choices.text.isEmpty()) {
                null
            } else {
                {
                    IconButton(onClick = { onTextChange("") }) {
                        Icon(painterResource(UiR.drawable.ic_close), stringResource(R.string.filter_clear_search))
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            singleLine = true,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onOpenFilters) {
                Icon(painterResource(UiR.drawable.ic_filter), contentDescription = null, Modifier.size(18.dp))
                Text(
                    text = if (choices.count == 0) {
                        stringResource(R.string.filters)
                    } else {
                        stringResource(R.string.filters_count, choices.count)
                    },
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            if (choices.isActive) TextButton(onClick = onClear) { Text(stringResource(R.string.filters_clear)) }
        }
    }
}

@Composable
private fun Summary(state: EntriesState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = pluralStringResource(R.plurals.filter_results, state.count, state.count),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(stringResource(R.string.filter_spent), style = MaterialTheme.typography.titleMedium)
        AmountText(state.spentPaise, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun DayHeader(day: EntryDay) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 20.dp, bottom = 4.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
            Text(
                text = dayLabel(day.date),
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
            )
            if (day.spentPaise != 0L) AmountText(day.spentPaise, style = MaterialTheme.typography.titleSmall)
        }
    }
}
