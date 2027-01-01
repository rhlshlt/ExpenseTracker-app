package io.github.rhlshlt.expensetracker.personal

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.CategoryKind
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun SettingsScreen(
    onClose: () -> Unit,
    onOpenCategories: () -> Unit,
    onOpenRecurring: () -> Unit,
    onOpenBudgets: () -> Unit,
    onOpenLoans: () -> Unit,
    onOpenDeleted: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenExport: () -> Unit,
    onOpenLock: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenDetection: () -> Unit,
    /** Otherwise the setting only says which version of the app can. */
    canNoticeMessages: Boolean,
    version: String,
) {
    ListScaffold(stringResource(R.string.settings), onClose) {
        SettingRow(stringResource(R.string.account), stringResource(R.string.account_details), onOpenAccount)
        SettingRow(stringResource(R.string.backup), stringResource(R.string.backup_details), onOpenBackup)
        SettingRow(stringResource(R.string.export), stringResource(R.string.export_details), onOpenExport)
        SettingRow(stringResource(R.string.lock), stringResource(R.string.lock_details), onOpenLock)
        SettingRow(stringResource(R.string.theme), stringResource(R.string.theme_details), onOpenTheme)
        SettingRow(
            title = stringResource(R.string.categories),
            details = stringResource(R.string.categories_details),
            onClick = onOpenCategories,
        )
        SettingRow(stringResource(R.string.recurring), stringResource(R.string.recurring_details), onOpenRecurring)
        SettingRow(stringResource(R.string.budgets), stringResource(R.string.budgets_details), onOpenBudgets)
        SettingRow(stringResource(R.string.loans), stringResource(R.string.loans_details), onOpenLoans)
        SettingRow(
            title = stringResource(R.string.detection),
            details = stringResource(if (canNoticeMessages) R.string.detection_details else R.string.detection_play_only),
            onClick = onOpenDetection,
        )
        SettingRow(stringResource(R.string.deleted), stringResource(R.string.deleted_details), onOpenDeleted)
        Text(
            text = stringResource(R.string.version, version),
            modifier = Modifier.padding(vertical = 16.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun SettingRow(title: String, details: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = details,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

class CategoriesViewModel(repository: PersonalRepository) : ViewModel() {
    val categories: StateFlow<List<Category>> = repository.categories
        .map { all -> all.filter { !it.isArchived } }
        .stateIn(viewModelScope, whileVisible, emptyList())
}

@Composable
fun CategoriesScreen(
    onClose: () -> Unit,
    onOpen: (String) -> Unit,
    onAdd: (CategoryKind) -> Unit,
    viewModel: CategoriesViewModel = koinViewModel(),
) {
    val categories by viewModel.categories.collectAsStateWithLifecycle()

    ListScaffold(stringResource(R.string.categories), onClose) {
        for (kind in CategoryKind.entries) {
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(kind.label),
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(onClick = { onAdd(kind) }) { Text(stringResource(R.string.category_add)) }
            }
            for (category in categories.filter { it.kind == kind }) CategoryRow(category, onOpen)
        }
    }
}

@Composable
private fun CategoryRow(category: Category, onOpen: (String) -> Unit) {
    val clickable = if (category.isBuiltIn) Modifier else Modifier.clickable { onOpen(category.id) }
    Row(
        modifier = clickable
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(vertical = 8.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIcon(categoryIcon(category.icon), categoryColor(category.color))
        Text(categoryName(category), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (category.isBuiltIn) {
            Text(
                text = stringResource(R.string.built_in),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
