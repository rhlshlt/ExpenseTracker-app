package io.github.rhlshlt.expensetracker.personal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.RESTORE_DAYS
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.ui.EmptyState
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import io.github.rhlshlt.expensetracker.ui.R as UiR

class RecentlyDeletedViewModel(private val repository: PersonalRepository) : ViewModel() {

    /** Null until the first data arrives. */
    val items: StateFlow<List<EntryItem>?> =
        combine(repository.deletedEntries, repository.accounts, repository.categories) { entries, accounts, categories ->
            entries.toItems(accounts, categories)
        }.stateIn(viewModelScope, whileVisible, null)

    /** Changes that were not kept, because another phone changed the same entry later. */
    val replaced: StateFlow<List<Pair<String, EntryItem>>> =
        combine(repository.replacedEntries, repository.accounts, repository.categories) { replaced, accounts, categories ->
            replaced.map { it.id }.zip(replaced.map { it.entry }.toItems(accounts, categories))
        }.stateIn(viewModelScope, whileVisible, emptyList())

    fun useReplaced(id: String) {
        viewModelScope.launch { repository.useReplaced(id) }
    }

    fun restore(id: String) {
        viewModelScope.launch { repository.restoreEntry(id) }
    }
}

@Composable
fun RecentlyDeletedScreen(onClose: () -> Unit, viewModel: RecentlyDeletedViewModel = koinViewModel()) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val replaced by viewModel.replaced.collectAsStateWithLifecycle()

    ListScaffold(stringResource(R.string.deleted), onClose) {
        val loaded = items ?: return@ListScaffold
        if (replaced.isNotEmpty()) {
            Text(stringResource(R.string.replaced_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.replaced_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
            for ((id, item) in replaced) DeletedRow(item, stringResource(R.string.replaced_use), onRestore = { viewModel.useReplaced(id) })
        }
        if (loaded.isEmpty()) {
            if (replaced.isNotEmpty()) return@ListScaffold
            EmptyState(
                icon = UiR.drawable.ic_delete,
                title = stringResource(R.string.deleted_empty_title),
                message = pluralStringResource(R.plurals.deleted_hint, RESTORE_DAYS, RESTORE_DAYS),
            )
            return@ListScaffold
        }
        Text(
            text = pluralStringResource(R.plurals.deleted_hint, RESTORE_DAYS, RESTORE_DAYS),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        for (item in loaded) DeletedRow(item, stringResource(R.string.restore), onRestore = { viewModel.restore(item.entry.id) })
    }
}

@Composable
private fun DeletedRow(item: EntryItem, action: String, onRestore: () -> Unit) {
    val entry = item.entry
    val kind = item.category?.let { categoryName(it) } ?: stringResource(entry.type.label)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(item.category)
        Column(Modifier.weight(1f)) {
            Text(entry.description.ifEmpty { kind }, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = "${formatRupees(entry.amountPaise)} · ${dayLabel(entry.date)}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        TextButton(onClick = onRestore) { Text(action) }
    }
}
