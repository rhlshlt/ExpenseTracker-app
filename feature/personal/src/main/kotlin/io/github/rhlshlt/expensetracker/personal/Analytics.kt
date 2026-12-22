package io.github.rhlshlt.expensetracker.personal

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.PlanningRepository
import io.github.rhlshlt.expensetracker.domain.BudgetProgress
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.Comparison
import io.github.rhlshlt.expensetracker.domain.MonthInsights
import io.github.rhlshlt.expensetracker.domain.MonthTotal
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.domain.monthInsights
import io.github.rhlshlt.expensetracker.domain.progress
import io.github.rhlshlt.expensetracker.domain.weekSpending
import io.github.rhlshlt.expensetracker.ui.AmountText
import io.github.rhlshlt.expensetracker.ui.ChartColors
import io.github.rhlshlt.expensetracker.ui.ChartColumn
import io.github.rhlshlt.expensetracker.ui.ColumnChart
import io.github.rhlshlt.expensetracker.ui.EmptyState
import io.github.rhlshlt.expensetracker.ui.TitledScreen
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.absoluteValue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import org.koin.compose.viewmodel.koinViewModel
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** Which entries the analytics count: everything, only personal ones, or only the user's part of groups. */
enum class AnalyticsScope { All, Personal, Groups }

data class AnalyticsState(
    val insights: MonthInsights,
    val scope: AnalyticsScope = AnalyticsScope.All,
    /** Some entries are part of a group, so choosing makes a difference. */
    val hasGroups: Boolean = false,
    val isCurrentMonth: Boolean,
    val today: LocalDate,
    val week: Comparison,
    val spentTodayPaise: Long,
    val budgets: List<BudgetProgress>,
    val categories: Map<String, Category>,
    val hasEntries: Boolean,
)

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModel(
    personal: PersonalRepository,
    planning: PlanningRepository,
    private val today: () -> LocalDate = LocalDate::now,
) : ViewModel() {

    private val month = MutableStateFlow(YearMonth.from(today()))
    private val scope = MutableStateFlow(AnalyticsScope.All)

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
            AnalyticsScope.All -> all
            AnalyticsScope.Personal -> all.filter { it.group == null }
            AnalyticsScope.Groups -> all.filter { it.group != null }
        }
        AnalyticsState(
            scope = scope,
            hasGroups = all.any { it.group != null },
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

    fun choose(scope: AnalyticsScope) {
        this.scope.value = scope
    }

    fun showPrevious() = month.update { it.minusMonths(1) }

    fun showNext() = month.update { if (it < YearMonth.from(today())) it.plusMonths(1) else it }
}

/** Which entries to list after tapping something on the analytics screen. Dates are ISO text. */
data class EntriesTarget(
    val from: String,
    val to: String,
    val categoryId: String? = null,
    val text: String = "",
    /** "personal" or "groups" to keep the choice made on the analytics screen. */
    val scope: String = "",
)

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
        val month = loaded.insights.month
        val scopeKey = scopeOf(loaded.scope)
        val wholeMonth = EntriesTarget(month.atDay(1).toString(), month.atEndOfMonth().toString(), scope = scopeKey)

        if (loaded.hasGroups) {
            ChipGroup(stringResource(R.string.filter_show)) {
                ChoiceChip(stringResource(R.string.filter_all), loaded.scope == AnalyticsScope.All, { viewModel.choose(AnalyticsScope.All) })
                ChoiceChip(stringResource(R.string.destination_personal), loaded.scope == AnalyticsScope.Personal, { viewModel.choose(AnalyticsScope.Personal) })
                ChoiceChip(stringResource(R.string.filter_groups), loaded.scope == AnalyticsScope.Groups, { viewModel.choose(AnalyticsScope.Groups) })
            }
        }
        MonthSwitcher(month, loaded.isCurrentMonth, viewModel::showPrevious, viewModel::showNext)
        SpendingSummary(loaded)
        if (loaded.insights.categories.isEmpty()) {
            Text(stringResource(R.string.analytics_no_spending), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            DailySpending(loaded, onShowEntries)
            CategorySpending(loaded) { onShowEntries(wholeMonth.copy(categoryId = it)) }
        }
        IncomeAndSpending(loaded.insights.months)
        if (loaded.budgets.isNotEmpty()) PlannedAndActual(loaded)
        if (loaded.insights.places.isNotEmpty()) {
            Places(loaded.insights) { onShowEntries(wholeMonth.copy(text = it)) }
        }
    }
}

@Composable
private fun MonthSwitcher(month: YearMonth, isCurrent: Boolean, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious) {
            Icon(painterResource(UiR.drawable.ic_previous), stringResource(R.string.month_previous))
        }
        Text(
            text = month.label("LLLL yyyy"),
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        IconButton(onClick = onNext, enabled = !isCurrent) {
            Icon(painterResource(UiR.drawable.ic_next), stringResource(R.string.month_next))
        }
    }
}

@Composable
private fun SpendingSummary(state: AnalyticsState) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.filter_spent), color = MaterialTheme.colorScheme.onSurfaceVariant)
        AmountText(state.insights.spent.currentPaise, style = MaterialTheme.typography.displaySmall)
        val period = if (state.isCurrentMonth) R.string.compare_month_so_far else R.string.compare_month
        CompareText(state.insights.spent, stringResource(period))
        if (state.isCurrentMonth) {
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.this_week), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AmountText(state.week.currentPaise, style = MaterialTheme.typography.titleLarge)
                    CompareText(state.week, stringResource(R.string.compare_week))
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.today), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AmountText(state.spentTodayPaise, style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}

/** Nothing is shown without an earlier amount, because "₹500 more than ₹0" says nothing. */
@Composable
private fun CompareText(comparison: Comparison, period: String) {
    if (comparison.previousPaise <= 0) return
    val amount = formatRupees(comparison.differencePaise.absoluteValue)
    Text(
        text = when {
            comparison.differencePaise > 0 -> stringResource(R.string.compare_more, amount, period)
            comparison.differencePaise < 0 -> stringResource(R.string.compare_less, amount, period)
            else -> stringResource(R.string.compare_same, period)
        },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun DailySpending(state: AnalyticsState, onShowEntries: (EntriesTarget) -> Unit) {
    val insights = state.insights
    val highest = insights.daily.indices.maxBy { insights.daily[it] }
    var selected by rememberSaveable(insights.month.toString()) {
        mutableStateOf(if (state.isCurrentMonth) state.today.dayOfMonth - 1 else highest)
    }
    val day = insights.month.atDay(selected + 1)

    Section(stringResource(R.string.daily_title)) {
        ColumnChart(
            columns = insights.daily.mapIndexed { index, paise ->
                ChartColumn(if (index % 7 == 0) "${index + 1}" else null, listOf(paise))
            },
            colors = listOf(ChartColors.spending),
            selected = selected,
            onSelect = { selected = it },
            description = stringResource(
                R.string.daily_description,
                dayLabel(insights.month.atDay(highest + 1)),
                formatRupees(insights.daily[highest]),
            ),
        )
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${dayLabel(day)}: ${formatRupees(insights.daily[selected])}", Modifier.weight(1f))
            if (insights.daily[selected] != 0L) {
                TextButton(onClick = { onShowEntries(EntriesTarget(day.toString(), day.toString(), scope = scopeOf(state.scope))) }) {
                    Text(stringResource(R.string.show_entries))
                }
            }
        }
    }
}

/** All bars share one colour: length shows the amount, and the icon and name show the category. */
@Composable
private fun CategorySpending(state: AnalyticsState, onOpen: (String) -> Unit) {
    val largest = state.insights.categories.first().paise
    Section(stringResource(R.string.by_category_title)) {
        for (item in state.insights.categories) {
            val category = state.categories[item.key] ?: continue
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(item.key) }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CategoryBadge(category)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row {
                        Text(categoryName(category), Modifier.weight(1f))
                        AmountText(item.paise)
                    }
                    ShareBar(item.paise.toFloat() / largest)
                }
            }
        }
    }
}

@Composable
private fun ShareBar(fraction: Float) {
    LinearProgressIndicator(
        progress = { fraction },
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics {},
        color = ChartColors.spending,
        trackColor = Color.Transparent,
        drawStopIndicator = {},
    )
}

@Composable
private fun IncomeAndSpending(months: List<MonthTotal>) {
    var selected by rememberSaveable(months.last().month.toString()) { mutableStateOf(months.lastIndex) }
    var showsNumbers by rememberSaveable { mutableStateOf(false) }
    val total = months[selected]

    Section(stringResource(R.string.income_title)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendItem(ChartColors.income, stringResource(R.string.entry_type_income))
            LegendItem(ChartColors.spending, stringResource(R.string.filter_spent))
        }
        ColumnChart(
            columns = months.map { ChartColumn(it.month.label("LLL"), listOf(it.incomePaise, it.spentPaise)) },
            colors = listOf(ChartColors.income, ChartColors.spending),
            selected = selected,
            onSelect = { selected = it },
            description = stringResource(R.string.income_description),
        )
        MonthNumbers(total)
        TextButton(onClick = { showsNumbers = !showsNumbers }) {
            Text(stringResource(if (showsNumbers) R.string.numbers_hide else R.string.numbers_show))
        }
        if (showsNumbers) for (month in months) if (month != total) MonthNumbers(month)
    }
}

@Composable
private fun MonthNumbers(total: MonthTotal) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Text(total.month.label("LLLL yyyy"), style = MaterialTheme.typography.titleSmall)
        NumberRow(stringResource(R.string.entry_type_income), total.incomePaise)
        NumberRow(stringResource(R.string.filter_spent), total.spentPaise)
        NumberRow(stringResource(R.string.left_over), total.leftPaise)
    }
}

@Composable
private fun NumberRow(label: String, paise: Long) {
    Row {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        AmountText(paise)
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun PlannedAndActual(state: AnalyticsState) {
    Section(stringResource(R.string.planned_title)) {
        for (item in state.budgets) {
            val id = item.budget.categoryId
            val name = if (id == null) {
                stringResource(R.string.budget_whole_month)
            } else {
                categoryName(state.categories[id] ?: continue)
            }
            Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row {
                    Text(name, Modifier.weight(1f))
                    Text(
                        stringResource(
                            R.string.planned_amounts,
                            formatRupees(item.spentPaise),
                            formatRupees(item.budget.amountPaise),
                        ),
                    )
                }
                BudgetBar(item)
            }
        }
    }
}

@Composable
private fun Places(insights: MonthInsights, onOpen: (String) -> Unit) {
    Section(stringResource(R.string.places_title)) {
        for (place in insights.places) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(place.key) }
                    .heightIn(min = 48.dp)
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(place.key, Modifier.weight(1f))
                AmountText(place.paise)
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(top = 8.dp)) {
        Text(
            text = title,
            modifier = Modifier
                .padding(bottom = 8.dp)
                .semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        content()
    }
}

@Composable
private fun YearMonth.label(pattern: String): String =
    format(DateTimeFormatter.ofPattern(pattern, LocalConfiguration.current.locales[0]))

private fun scopeOf(scope: AnalyticsScope) = when (scope) {
    AnalyticsScope.All -> ""
    AnalyticsScope.Personal -> "personal"
    AnalyticsScope.Groups -> "groups"
}
