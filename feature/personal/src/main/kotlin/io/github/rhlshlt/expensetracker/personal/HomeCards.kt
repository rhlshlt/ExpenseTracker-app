package io.github.rhlshlt.expensetracker.personal

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.BudgetProgress
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.DaySpending
import io.github.rhlshlt.expensetracker.domain.LoanSide
import io.github.rhlshlt.expensetracker.domain.LoanTotals
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.ui.AmountText
import io.github.rhlshlt.expensetracker.ui.ChartColors
import io.github.rhlshlt.expensetracker.ui.ChartColumn
import io.github.rhlshlt.expensetracker.ui.ColumnChart
import java.time.LocalDate
import java.time.format.TextStyle
import kotlin.math.absoluteValue
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** The one card in the full theme colour, so the eye goes there first. */
@Composable
private fun MainCard(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        // The full colour is very bright in the dark.
        colors = if (colors.isDark) {
            CardDefaults.cardColors(colors.primaryContainer, colors.onPrimaryContainer)
        } else {
            CardDefaults.cardColors(colors.primary, colors.onPrimary)
        },
    ) {
        Column(Modifier.padding(20.dp)) { content() }
    }
}

/** For someone who has nothing in the app yet. */
@Composable
internal fun WelcomeCard(onAddExpense: () -> Unit) = MainCard {
    Text(
        text = stringResource(R.string.home_start_title),
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineSmall,
    )
    Text(stringResource(R.string.home_start_message), Modifier.padding(top = 8.dp, bottom = 16.dp))
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = onAddExpense,
        colors = ButtonDefaults.buttonColors(
            containerColor = LocalContentColor.current,
            contentColor = if (colors.isDark) colors.primaryContainer else colors.primary,
        ),
    ) { Text(stringResource(R.string.home_start_button)) }
}

/** The month so far, and what the budget still allows. */
@Composable
internal fun MonthCard(state: HomeState, onOpenBudgets: () -> Unit) = MainCard {
    Text(stringResource(R.string.home_spent_this_month), style = MaterialTheme.typography.titleMedium)
    Text(spentText(state.spentThisMonth.currentPaise), style = MaterialTheme.typography.displayMedium)
    CompareText(state.spentThisMonth, stringResource(R.string.compare_month_so_far))
    HorizontalDivider(Modifier.padding(top = 16.dp, bottom = 4.dp), color = LocalContentColor.current.copy(alpha = 0.3f))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenBudgets)
            .heightIn(min = 48.dp)
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val budget = state.budget
        if (budget == null) {
            Text(stringResource(R.string.home_budget), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Icon(painterResource(UiR.drawable.ic_next), contentDescription = null, modifier = Modifier.size(20.dp))
        } else {
            // With very large text the number would not fit. The words say the same.
            if (LocalDensity.current.fontScale <= LARGE_TEXT) BudgetRing(budget)
            Column(Modifier.weight(1f)) {
                Text(budgetText(budget), style = MaterialTheme.typography.titleMedium)
                budget.perDayPaise(state.today)?.let {
                    Text(stringResource(R.string.budget_per_day, formatRupees(it)), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** Above this text size, things that stand side by side go below each other. */
internal const val LARGE_TEXT = 1.3f

@Composable
private fun BudgetRing(progress: BudgetProgress) {
    val color = LocalContentColor.current
    val percent = (progress.spentPaise.coerceAtLeast(0) * 100 / progress.budget.amountPaise).coerceAtMost(999)
    Box(Modifier.size(68.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(7.dp.toPx(), cap = StrokeCap.Round)
            val corner = Offset(stroke.width / 2, stroke.width / 2)
            val area = Size(size.width - stroke.width, size.height - stroke.width)
            drawArc(color.copy(alpha = 0.3f), 0f, 360f, useCenter = false, topLeft = corner, size = area, style = stroke)
            if (progress.fraction > 0) {
                drawArc(color, -90f, 360 * progress.fraction, useCenter = false, topLeft = corner, size = area, style = stroke)
            }
        }
        Text("$percent%", style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun WarningsCard(warnings: List<Pair<Category, BudgetProgress>>, onOpen: () -> Unit) = SectionCard(title = null) {
    for ((category, progress) in warnings) {
        TappableRow(onOpen) {
            CategoryBadge(category)
            Column(Modifier.weight(1f)) {
                Text(categoryName(category), style = MaterialTheme.typography.titleSmall)
                BudgetBar(progress)
            }
        }
    }
}

/** Both the row above the chart and the chart itself lead to Analytics. */
@Composable
internal fun LastDaysCard(days: List<DaySpending>, onOpen: () -> Unit) = SectionCard(title = null) {
    val title = stringResource(R.string.home_last_days)
    val total = spentText(days.sumOf { it.paise })
    val locale = LocalConfiguration.current.locales[0]
    TappableRow(onOpen) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text(total, style = MaterialTheme.typography.titleMedium)
    }
    ColumnChart(
        columns = days.map { ChartColumn(it.date.dayOfWeek.getDisplayName(TextStyle.NARROW, locale), listOf(it.paise)) },
        colors = listOf(ChartColors.spending),
        selected = days.lastIndex,
        onSelect = { onOpen() },
        description = "$title: $total",
        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        height = 120.dp,
    )
}

@Composable
internal fun GroupCards(groups: List<GroupMoney>, onOpenGroup: (String) -> Unit, onOpenGroups: () -> Unit) {
    val (owed, owing) = groups.partition { it.paise > 0 }
    val cards = listOf(
        Triple(R.string.home_get_back, UiR.drawable.ic_money_in, owed),
        Triple(R.string.home_owe, UiR.drawable.ic_money_out, owing),
    ).filter { it.third.isNotEmpty() }
    if (cards.isEmpty()) return

    @Composable
    fun Item(card: Triple<Int, Int, List<GroupMoney>>, modifier: Modifier) = GroupCard(
        title = card.first,
        icon = card.second,
        groups = card.third,
        onClick = { card.third.singleOrNull()?.let { onOpenGroup(it.groupId) } ?: onOpenGroups() },
        modifier = modifier,
    )
    if (LocalDensity.current.fontScale > LARGE_TEXT) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { for (card in cards) Item(card, Modifier.fillMaxWidth()) }
    } else {
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (card in cards) Item(card, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun GroupCard(
    @StringRes title: Int,
    @DrawableRes icon: Int,
    groups: List<GroupMoney>,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    OutlinedCard(onClick, modifier, colors = sectionCardColors()) {
        Column(Modifier.padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(icon), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(title), style = MaterialTheme.typography.bodyMedium)
            }
            AmountText(groups.sumOf { it.paise }.absoluteValue, style = MaterialTheme.typography.titleLarge)
            Text(
                text = groups.joinToString(", ") { it.name },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** What is open with single people. The whole card opens the page. */
@Composable
internal fun LoansCard(totals: LoanTotals, onOpen: () -> Unit) = SectionCard(title = null) {
    TappableRow(onOpen) {
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(stringResource(R.string.loans), style = MaterialTheme.typography.titleMedium)
            if (totals.owePaise > 0) Text(stringResource(R.string.home_loans_owe, formatRupees(totals.owePaise)))
            if (totals.getPaise > 0) Text(stringResource(R.string.home_loans_get, formatRupees(totals.getPaise)))
            totals.next?.let { loan ->
                val due = loan.dueOn ?: return@let
                val isOverdue = loan.isOverdue(LocalDate.now())
                val text = when {
                    isOverdue -> R.string.home_loans_late
                    loan.side == LoanSide.Borrowed -> R.string.home_loans_next_owe
                    else -> R.string.home_loans_next_get
                }
                Text(
                    text = stringResource(text, loan.person, shortDate(due)),
                    color = if (isOverdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/** What makes the app more useful. Each one goes away once it is done. */
@Composable
internal fun FirstSteps(state: HomeState, onSetBudget: () -> Unit, onAddGroup: () -> Unit, onSignIn: () -> Unit) =
    SectionCard(stringResource(R.string.home_next)) {
        if (state.budget == null) {
            Step(UiR.drawable.ic_chart, R.string.home_budget, R.string.home_budget_details, onSetBudget)
        }
        Step(UiR.drawable.ic_groups, R.string.home_share, R.string.home_share_details, onAddGroup)
        if (state.isSignedOut) Step(UiR.drawable.ic_lock, R.string.home_safe, R.string.home_safe_details, onSignIn)
    }

@Composable
private fun Step(@DrawableRes icon: Int, @StringRes title: Int, @StringRes details: Int, onClick: () -> Unit) {
    TappableRow(onClick) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Text(
                text = stringResource(details),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** A row to swipe through, so many accounts take no more space than two. */
@Composable
internal fun AccountCards(accounts: List<Account>, onOpen: (String) -> Unit, onAdd: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.accounts),
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            TextButton(onClick = onAdd) { Text(stringResource(R.string.account_add)) }
        }
        Row(
            modifier = Modifier
                .toScreenEdges()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = PAGE_MARGIN),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for (account in accounts) {
                OutlinedCard(onClick = { onOpen(account.id) }, colors = sectionCardColors()) {
                    Column(Modifier.widthIn(min = 128.dp, max = 240.dp).padding(16.dp)) {
                        Icon(painterResource(account.type.icon), null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = account.name,
                            modifier = Modifier.padding(top = 8.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        AmountText(account.balancePaise, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

/** The space TitledScreen leaves at both sides. */
private val PAGE_MARGIN = 20.dp

/** Cards that are swiped should slide out at the edge of the screen, not at the margin of the page. */
private fun Modifier.toScreenEdges() = layout { measurable, constraints ->
    val margin = PAGE_MARGIN.roundToPx()
    val width = constraints.maxWidth + 2 * margin
    val row = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, row.height) { row.place(-margin, 0) }
}

@Composable
internal fun NextCard(item: RuleItem, onOpen: (String) -> Unit) = SectionCard(stringResource(R.string.home_coming_up)) {
    RuleRow(item, onClick = { onOpen(item.rule.id) })
}
