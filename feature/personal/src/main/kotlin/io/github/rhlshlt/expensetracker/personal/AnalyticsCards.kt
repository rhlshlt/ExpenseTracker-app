package io.github.rhlshlt.expensetracker.personal

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.rhlshlt.expensetracker.domain.Comparison
import io.github.rhlshlt.expensetracker.domain.MonthInsights
import io.github.rhlshlt.expensetracker.domain.MonthTotal
import io.github.rhlshlt.expensetracker.domain.SpendingOn
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.domain.runningTotals
import io.github.rhlshlt.expensetracker.ui.AmountText
import io.github.rhlshlt.expensetracker.ui.ChartColors
import io.github.rhlshlt.expensetracker.ui.ChartColumn
import io.github.rhlshlt.expensetracker.ui.ChartLine
import io.github.rhlshlt.expensetracker.ui.ColumnChart
import io.github.rhlshlt.expensetracker.ui.LineChart
import kotlin.math.absoluteValue
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** How the month is going: the total, how it compares, and what the budget still allows. */
@Composable
internal fun SummaryCard(state: AnalyticsState) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = colors.secondaryContainer, contentColor = colors.onSecondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.filter_spent))
            AmountText(state.insights.spent.currentPaise, style = MaterialTheme.typography.displaySmall)
            val period = if (state.isCurrentMonth) R.string.compare_month_so_far else R.string.compare_month
            CompareText(state.insights.spent, stringResource(period))
            state.mainBudget?.let { progress ->
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.analytics_budget, formatRupees(progress.budget.amountPaise)))
                    BudgetBar(progress, trackColor = colors.surface)
                    val perDay = if (state.isCurrentMonth) progress.perDayPaise(state.today) else null
                    if (perDay != null) {
                        Text(stringResource(R.string.budget_per_day, formatRupees(perDay)), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
            if (state.isCurrentMonth) {
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.this_week))
                        Text(spentText(state.week.currentPaise), style = MaterialTheme.typography.titleMedium)
                        CompareText(state.week, stringResource(R.string.compare_week))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.today))
                        Text(spentText(state.spentTodayPaise), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

/** Refunds can be more than the spending. "Came back" is clearer than a minus sign. */
@Composable
internal fun spentText(paise: Long): String =
    if (paise < 0) stringResource(R.string.came_back, formatRupees(-paise)) else formatRupees(paise)

@Composable
internal fun CompareText(comparison: Comparison, period: String) {
    compareText(comparison, period)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
}

/** Null without an earlier amount, because "₹500 more than ₹0" says nothing. */
@Composable
private fun compareText(comparison: Comparison, period: String): String? {
    if (comparison.previousPaise <= 0) return null
    val amount = formatRupees(comparison.differencePaise.absoluteValue)
    return when {
        comparison.differencePaise > 0 -> stringResource(R.string.compare_more, amount, period)
        comparison.differencePaise < 0 -> stringResource(R.string.compare_less, amount, period)
        else -> stringResource(R.string.compare_same, period)
    }
}

/** The one change most worth knowing. */
@Composable
internal fun HighlightCard(item: SpendingOn, state: AnalyticsState, onOpen: (String) -> Unit) {
    val category = state.categories[item.key] ?: return
    val period = if (state.isCurrentMonth) R.string.compare_month_so_far else R.string.compare_month
    val change = compareText(item.change, stringResource(period)) ?: return

    SectionCard(title = null) {
        TappableRow(onClick = { onOpen(item.key) }) {
            CategoryBadge(category)
            Text("${categoryName(category)}: $change", Modifier.weight(1f))
        }
    }
}

/** How many categories are listed before the user asks for the rest. */
private const val SHOWN_CATEGORIES = 5

@Composable
internal fun CategoryCard(state: AnalyticsState, onOpen: (String) -> Unit) {
    val items = state.insights.categories.filter { it.key in state.categories }
    val total = items.sumOf { it.paise }
    if (total == 0L) return
    var showsAll by rememberSaveable { mutableStateOf(false) }
    // One more is shown rather than a button that would reveal only one.
    val canHide = items.size > SHOWN_CATEGORIES + 1
    val main = if (canHide) items.take(SHOWN_CATEGORIES) else items

    SectionCard(stringResource(R.string.by_category_title)) {
        if (items.any { it.previousPaise > 0 }) {
            Text(
                text = stringResource(if (state.isCurrentMonth) R.string.change_basis_so_far else R.string.change_basis),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        val rest = total - main.sumOf { it.paise }
        PartsBar(
            main.map { it.paise to categoryColor(state.categories.getValue(it.key).color) } +
                listOf(rest to MaterialTheme.colorScheme.outlineVariant).filter { rest > 0 },
        )
        for (item in if (showsAll) items else main) {
            CategoryRow(item, state, total, onClick = { onOpen(item.key) })
        }
        if (canHide) {
            TextButton(onClick = { showsAll = !showsAll }) {
                Text(stringResource(if (showsAll) R.string.categories_show_fewer else R.string.categories_show_all))
            }
        }
    }
}

/** The name wraps above the amount when the user's text size leaves no room for both. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryRow(item: SpendingOn, state: AnalyticsState, total: Long, onClick: () -> Unit) {
    val category = state.categories.getValue(item.key)
    // Even a very small part is something.
    val percent = ((item.paise * 100 + total / 2) / total).coerceAtLeast(1)
    val difference = item.change.differencePaise
    val change = when {
        item.previousPaise <= 0 || difference == 0L -> null
        difference > 0 -> stringResource(R.string.change_more, formatRupees(difference))
        else -> stringResource(R.string.change_less, formatRupees(-difference))
    }

    TappableRow(onClick) {
        CategoryBadge(category)
        Column(Modifier.weight(1f)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(categoryName(category))
                AmountText(item.paise)
            }
            Text(
                text = listOfNotNull("$percent%", change).joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** One bar divided by share. The rows below it say the same in words. */
@Composable
private fun PartsBar(parts: List<Pair<Long, Color>>) {
    Row(
        modifier = Modifier
            .padding(vertical = 8.dp)
            .fillMaxWidth()
            .height(16.dp)
            .clip(CircleShape)
            .clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for ((paise, color) in parts) {
            Box(Modifier.weight(paise.toFloat()).fillMaxHeight().background(color))
        }
    }
}

/** The month so far against the month before, or the amounts of the single days. */
@Composable
internal fun PaceCard(state: AnalyticsState, onShowEntries: (EntriesTarget) -> Unit) {
    val month = state.insights.month
    var showsDays by rememberSaveable { mutableStateOf(false) }

    SectionCard(stringResource(R.string.pace_title)) {
        Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip(stringResource(R.string.pace_total), !showsDays, { showsDays = false })
            ChoiceChip(stringResource(R.string.pace_daily), showsDays, { showsDays = true })
        }
        if (showsDays) {
            DailySpending(state) { day ->
                val date = month.atDay(day + 1).toString()
                onShowEntries(EntriesTarget(date, date, scope = state.scope.key))
            }
        } else {
            RunningTotals(state)
        }
    }
}

/** The 1st, 8th, 15th and so on. */
private fun dayLabels(days: Int) = List(days) { if (it % 7 == 0) "${it + 1}" else null }

@Composable
private fun RunningTotals(state: AnalyticsState) {
    val insights = state.insights
    val totals = insights.daily.take(insights.daysSoFar(state.today)).runningTotals()
    val previous = insights.previousDaily.runningTotals()
    val hasPrevious = insights.previousDaily.any { it != 0L }
    val today = if (state.isCurrentMonth) state.today.dayOfMonth - 1 else totals.lastIndex
    var selected by rememberSaveable(insights.month.toString()) { mutableStateOf(today) }
    val previousColor = MaterialTheme.colorScheme.outline

    LineChart(
        lines = listOfNotNull(
            ChartLine(previous, previousColor, isDotted = true).takeIf { hasPrevious },
            ChartLine(totals, ChartColors.spending),
        ),
        labels = dayLabels(insights.daily.size),
        selected = selected,
        onSelect = { selected = it },
        description = stringResource(
            R.string.pace_description,
            dayLabel(insights.month.atDay(totals.size)),
            formatRupees(totals.last()),
        ),
    )
    Text(
        text = dayLabel(insights.month.atDay(selected + 1)),
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleSmall,
    )
    // A day still to come has no total yet, only the month before does.
    totals.getOrNull(selected)?.let { LegendRow(ChartColors.spending, insights.month.label("LLLL"), it) }
    if (hasPrevious) {
        // The month before may be shorter.
        LegendRow(previousColor, insights.month.minusMonths(1).label("LLLL"), previous[selected.coerceAtMost(previous.lastIndex)])
    }
}

@Composable
private fun DailySpending(state: AnalyticsState, onShowDay: (Int) -> Unit) {
    val insights = state.insights
    val highest = insights.daily.indices.maxBy { insights.daily[it] }
    var selected by rememberSaveable(insights.month.toString()) {
        mutableStateOf(if (state.isCurrentMonth) state.today.dayOfMonth - 1 else highest)
    }
    val labels = dayLabels(insights.daily.size)

    ColumnChart(
        columns = insights.daily.mapIndexed { index, paise -> ChartColumn(labels[index], listOf(paise)) },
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
        Text("${dayLabel(insights.month.atDay(selected + 1))}: ${spentText(insights.daily[selected])}", Modifier.weight(1f))
        if (insights.daily[selected] != 0L) {
            TextButton(onClick = { onShowDay(selected) }) { Text(stringResource(R.string.show_entries)) }
        }
    }
}

/** Each has its own scale: next to a salary, bars for the spending would be too small to compare. */
@Composable
internal fun IncomeCard(months: List<MonthTotal>) {
    var selected by rememberSaveable(months.last().month.toString()) { mutableStateOf(months.lastIndex) }
    var showsNumbers by rememberSaveable { mutableStateOf(false) }

    @Composable
    fun MonthsChart(label: String, color: Color, description: String, amount: (MonthTotal) -> Long) {
        Text(
            text = label,
            modifier = Modifier.padding(bottom = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleSmall,
        )
        ColumnChart(
            columns = months.map { ChartColumn(it.month.label("LLL"), listOf(amount(it))) },
            colors = listOf(color),
            selected = selected,
            onSelect = { selected = it },
            description = description,
            modifier = Modifier.padding(bottom = 16.dp),
            height = 120.dp,
        )
    }

    SectionCard(stringResource(R.string.income_title)) {
        MonthsChart(stringResource(R.string.filter_spent), ChartColors.spending, stringResource(R.string.spending_description)) { it.spentPaise }
        if (months.any { it.incomePaise > 0 }) {
            MonthsChart(stringResource(R.string.entry_type_income), ChartColors.income, stringResource(R.string.income_description)) { it.incomePaise }
        }
        MonthNumbers(months[selected])
        TextButton(onClick = { showsNumbers = !showsNumbers }) {
            Text(stringResource(if (showsNumbers) R.string.numbers_hide else R.string.numbers_show))
        }
        if (showsNumbers) months.filterIndexed { index, _ -> index != selected }.forEach { MonthNumbers(it) }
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
private fun LegendRow(color: Color, label: String, paise: Long) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Text(label, Modifier.weight(1f))
        AmountText(paise)
    }
}

@Composable
internal fun BudgetsCard(state: AnalyticsState) {
    SectionCard(stringResource(R.string.planned_title)) {
        if (state.scope != EntryScope.All) {
            Text(
                text = stringResource(R.string.budget_all_spending),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        for (item in state.otherBudgets) {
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
internal fun PlacesCard(insights: MonthInsights, onOpen: (String) -> Unit) {
    SectionCard(stringResource(R.string.places_title)) {
        for (place in insights.places) {
            TappableRow(onClick = { onOpen(place.key) }) {
                Text(place.key, Modifier.weight(1f))
                AmountText(place.paise)
            }
        }
        if (insights.refundsElsewherePaise > 0) {
            Text(
                text = stringResource(R.string.places_refunds, formatRupees(insights.refundsElsewherePaise)),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** A row that opens something, which the arrow at its end shows. */
@Composable
internal fun TappableRow(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
        Icon(
            painter = painterResource(UiR.drawable.ic_next),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Lighter than the screen behind it, in both themes. */
@Composable
internal fun SectionCard(title: String?, content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = sectionCardColors(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = if (title == null) 4.dp else 16.dp)) {
            if (title != null) {
                Text(
                    text = title,
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            content()
        }
    }
}

/** White on a light page, and a little lighter than a dark one. */
@Composable
internal fun sectionCardColors(): CardColors {
    val colors = MaterialTheme.colorScheme
    return CardDefaults.outlinedCardColors(
        containerColor = if (colors.isDark) colors.surfaceContainer else colors.surfaceContainerLowest,
    )
}

internal val ColorScheme.isDark: Boolean get() = surface.luminance() < 0.5f
