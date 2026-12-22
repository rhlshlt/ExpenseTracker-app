package io.github.rhlshlt.expensetracker.personal

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.PlanningRepository
import io.github.rhlshlt.expensetracker.domain.BudgetProgress
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.Comparison
import io.github.rhlshlt.expensetracker.domain.MonthInsights
import io.github.rhlshlt.expensetracker.domain.monthInsights
import io.github.rhlshlt.expensetracker.domain.progress
import io.github.rhlshlt.expensetracker.domain.weekSpending
import io.github.rhlshlt.expensetracker.ui.EmptyState
import io.github.rhlshlt.expensetracker.ui.TitledScreen
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import org.koin.compose.viewmodel.koinViewModel
import io.github.rhlshlt.expensetracker.ui.R as UiR

data class AnalyticsState(
    val insights: MonthInsights,
    /** Which entries are counted. */
    val scope: EntryScope = EntryScope.All,
    /** The groups to choose from. Empty when choosing makes no difference. */
    val groups: List<Destination> = emptyList(),
    val isCurrentMonth: Boolean,
    val today: LocalDate,
    val week: Comparison,
    val spentTodayPaise: Long,
    val budgets: List<BudgetProgress>,
    val categories: Map<String, Category>,
    val hasEntries: Boolean,
) {
    /**
     * The budget for the whole month, shown with the total. Only when everything is counted,
     * because it would not fit the total of a part.
     */
    val mainBudget: BudgetProgress?
        get() = budgets.find { it.budget.categoryId == null }.takeIf { scope == EntryScope.All }

    val otherBudgets: List<BudgetProgress> get() = budgets - setOfNotNull(mainBudget)
}

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModel(
    personal: PersonalRepository,
    planning: PlanningRepository,
    private val today: () -> LocalDate = LocalDate::now,
) : ViewModel() {

    private val month = MutableStateFlow(YearMonth.from(today()))
    private val scope = MutableStateFlow<EntryScope>(EntryScope.All)

    /** Null until the first data arrives. */
    val state: StateFlow<AnalyticsState?> = combine(
        personal.entries,
        personal.categories,
        month.flatMapLatest { planning.budgets(it) },
        month,
        scope,
    ) { all, categories, budgets, month, scope ->
        val date = today()
        val entries = when (scope) {
            EntryScope.All -> all
            EntryScope.Personal -> all.filter { it.group == null }
            EntryScope.Groups -> all.filter { it.group != null }
            is EntryScope.Group -> all.filter { it.group?.groupId == scope.id }
        }
        AnalyticsState(
            scope = scope,
            groups = all.groupsInUse(),
            insights = entries.monthInsights(month, date),
            isCurrentMonth = month == YearMonth.from(date),
            today = date,
            week = entries.weekSpending(date),
            spentTodayPaise = entries.filter { it.date == date }.sumOf { it.spendingPaise },
            // A budget counts everything spent in its category, wherever it was.
            budgets = budgets.progress(all, month),
            categories = categories.associateBy { it.id },
            hasEntries = all.isNotEmpty(),
        )
    }.stateIn(viewModelScope, whileVisible, null)

    fun choose(scope: EntryScope) {
        this.scope.value = scope
    }

    /** Months that have not started yet cannot be shown. */
    fun show(month: YearMonth) {
        this.month.value = month.coerceAtMost(YearMonth.from(today()))
    }
}

/** Which entries to list after tapping something on the analytics screen. Dates are ISO text. */
data class EntriesTarget(
    val from: String,
    val to: String,
    val categoryId: String? = null,
    val text: String = "",
    /** The [key] of the choice made on the analytics screen. */
    val scope: String = "",
)

/** From the most asked question to the least: how am I doing, what changed, and where did it go. */
@Composable
fun AnalyticsScreen(onShowEntries: (EntriesTarget) -> Unit, viewModel: AnalyticsViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    TitledScreen(stringResource(R.string.analytics_title)) {
        val loaded = state ?: return@TitledScreen
        if (!loaded.hasEntries) {
            EmptyState(
                icon = UiR.drawable.ic_chart,
                title = stringResource(R.string.analytics_empty_title),
                message = stringResource(R.string.analytics_empty_message),
            )
            return@TitledScreen
        }
        val insights = loaded.insights
        val month = insights.month
        val wholeMonth = EntriesTarget(month.atDay(1).toString(), month.atEndOfMonth().toString(), scope = loaded.scope.key)
        val onOpenCategory = { id: String -> onShowEntries(wholeMonth.copy(categoryId = id)) }

        if (loaded.groups.isNotEmpty()) ScopeChoice(loaded.groups, loaded.scope, viewModel::choose)
        MonthSwitcher(month, YearMonth.from(loaded.today), viewModel::show)
        SummaryCard(loaded)
        if (insights.categories.isEmpty()) {
            Text(stringResource(R.string.analytics_no_spending), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            insights.highlight?.let { HighlightCard(it, loaded, onOpenCategory) }
            CategoryCard(loaded, onOpenCategory)
            PaceCard(loaded, onShowEntries)
        }
        IncomeCard(insights.months)
        if (loaded.otherBudgets.isNotEmpty()) BudgetsCard(loaded)
        if (insights.places.isNotEmpty()) PlacesCard(insights) { onShowEntries(wholeMonth.copy(text = it)) }
    }
}
