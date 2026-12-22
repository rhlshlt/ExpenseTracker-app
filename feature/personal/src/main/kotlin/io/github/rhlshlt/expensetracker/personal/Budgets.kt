package io.github.rhlshlt.expensetracker.personal

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.PlanningRepository
import io.github.rhlshlt.expensetracker.domain.Budget
import io.github.rhlshlt.expensetracker.domain.BudgetLevel
import io.github.rhlshlt.expensetracker.domain.BudgetProgress
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.CategoryKind
import io.github.rhlshlt.expensetracker.domain.amountForEditing
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.domain.parseRupees
import io.github.rhlshlt.expensetracker.domain.progress
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import java.time.YearMonth
import kotlin.math.absoluteValue
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

data class BudgetsState(
    /** Keyed by category ID, with null for the whole month. */
    val progress: Map<String?, BudgetProgress>,
    val categories: List<Category>,
)

class BudgetsViewModel(
    personal: PersonalRepository,
    private val planning: PlanningRepository,
    private val month: () -> YearMonth = YearMonth::now,
) : ViewModel() {

    /** Null until the first data arrives. */
    val state: StateFlow<BudgetsState?> = combine(
        flow { emitAll(planning.budgets(month())) },
        personal.entries,
        personal.categories,
    ) { budgets, entries, categories ->
        val progress = budgets.progress(entries, month()).associateBy { it.budget.categoryId }
        BudgetsState(
            progress = progress,
            categories = categories.filter { it.kind == CategoryKind.Expense && (!it.isArchived || it.id in progress) },
        )
    }.stateIn(viewModelScope, whileVisible, null)

    /** Zero removes the budget. */
    fun save(categoryId: String?, amountPaise: Long) {
        viewModelScope.launch { planning.saveBudget(month(), Budget(categoryId, amountPaise)) }
    }
}

@Composable
fun BudgetsScreen(onClose: () -> Unit, viewModel: BudgetsViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Saved as text so it survives rotation: null shows the list and "" edits the whole month.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    // Asked only once there is a budget to warn about. Without it the warnings still show in the app.
    val askToNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    val loaded = state
    val editedId = editing
    if (loaded == null || editedId == null) {
        BudgetList(loaded, onClose, onEdit = { editing = it.orEmpty() })
        return
    }
    val category = loaded.categories.find { it.id == editedId }
    BackHandler { editing = null }
    BudgetEditor(
        title = category?.let { categoryName(it) } ?: stringResource(R.string.budget_whole_month),
        current = loaded.progress[category?.id]?.budget?.amountPaise,
        onSave = {
            viewModel.save(category?.id, it)
            if (it > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            editing = null
        },
        onClose = { editing = null },
    )
}

@Composable
private fun BudgetList(state: BudgetsState?, onClose: () -> Unit, onEdit: (String?) -> Unit) {
    ListScaffold(stringResource(R.string.budgets), onClose) {
        if (state == null) return@ListScaffold
        Text(
            text = stringResource(R.string.budgets_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        BudgetRow(stringResource(R.string.budget_whole_month), state.progress[null]) { onEdit(null) }
        Text(
            text = stringResource(R.string.budget_by_category),
            modifier = Modifier
                .padding(top = 16.dp)
                .semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        for (category in state.categories) {
            BudgetRow(categoryName(category), state.progress[category.id]) { onEdit(category.id) }
        }
    }
}

@Composable
private fun BudgetRow(name: String, progress: BudgetProgress?, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = progress?.let { formatRupees(it.budget.amountPaise) } ?: stringResource(R.string.budget_set),
                color = if (progress == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        if (progress != null) BudgetBar(progress)
    }
}

/** The state is always written out as well, so it never depends on colour alone. */
@Composable
internal fun BudgetBar(progress: BudgetProgress, trackColor: Color = ProgressIndicatorDefaults.linearTrackColor) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LinearProgressIndicator(
            progress = { progress.fraction },
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics {},
            color = if (progress.level == BudgetLevel.Over) colors.error else colors.primary,
            trackColor = trackColor,
        )
        Text(
            text = budgetText(progress),
            color = if (progress.level == BudgetLevel.Over) colors.error else colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun BudgetEditor(title: String, current: Long?, onSave: (Long) -> Unit, onClose: () -> Unit) {
    var amount by rememberSaveable { mutableStateOf(current?.let(::amountForEditing).orEmpty()) }
    var showProblem by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    EditorScaffold(
        title = title,
        onClose = onClose,
        onSave = {
            val paise = parseRupees(amount) ?: 0
            if (paise > 0) onSave(paise) else showProblem = true
        },
        deleteLabel = if (current == null) null else stringResource(R.string.budget_remove),
        onDelete = { onSave(0) },
    ) {
        AmountField(
            value = amount,
            onChange = { amount = it },
            label = stringResource(R.string.budget_amount),
            modifier = Modifier.focusRequester(focus),
            problem = stringResource(R.string.amount_missing).takeIf { showProblem && (parseRupees(amount) ?: 0) == 0L },
        )
    }
}

/** What is left of a budget, or how far it is exceeded. */
@Composable
internal fun budgetText(progress: BudgetProgress): String {
    val amount = formatRupees(progress.leftPaise.absoluteValue)
    return when (progress.level) {
        BudgetLevel.Fine -> stringResource(R.string.budget_left, amount)
        BudgetLevel.Close -> stringResource(R.string.budget_close, amount)
        BudgetLevel.Over -> stringResource(R.string.budget_over, amount)
    }
}
