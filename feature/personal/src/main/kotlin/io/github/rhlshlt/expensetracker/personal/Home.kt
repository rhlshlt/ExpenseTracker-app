package io.github.rhlshlt.expensetracker.personal

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.PlanningRepository
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.BudgetLevel
import io.github.rhlshlt.expensetracker.domain.BudgetProgress
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.RecurringRule
import io.github.rhlshlt.expensetracker.domain.progress
import io.github.rhlshlt.expensetracker.ui.AmountText
import io.github.rhlshlt.expensetracker.ui.TitledScreen
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import io.github.rhlshlt.expensetracker.ui.R as UiR

data class HomeState(
    val spentThisMonthPaise: Long,
    val spentTodayPaise: Long,
    val accounts: List<Account>,
    val recent: List<EntryItem>,
    /** The budget for the whole month, if there is one. */
    val budget: BudgetProgress?,
    /** Categories that have used 80% or more of their budget. */
    val warnings: List<Pair<Category, BudgetProgress>>,
    /** Waiting for the user to add or skip. */
    val due: List<RecurringRule>,
    val upcoming: List<RuleItem>,
)

/** How long to keep working after the screen goes away, so rotating the phone does not reload. */
internal val whileVisible = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000)

class HomeViewModel(
    personal: PersonalRepository,
    private val planning: PlanningRepository,
    today: () -> LocalDate = LocalDate::now,
) : ViewModel() {

    /** Null until the first data arrives. */
    val state: StateFlow<HomeState?> =
        combine(
            personal.entries,
            personal.accounts,
            personal.categories,
            planning.rules,
            flow { emitAll(planning.budgets(YearMonth.from(today()))) },
        ) { entries, accounts, categories, rules, budgets ->
            val date = today()
            val month = YearMonth.from(date)
            val progress = budgets.progress(entries, month)
            val (due, upcoming) = rules.filter { !it.isFinished }.partition { it.isDue(date) && !it.addAutomatically }
            HomeState(
                spentThisMonthPaise = entries.filter { YearMonth.from(it.date) == month }.sumOf { it.spendingPaise },
                spentTodayPaise = entries.filter { it.date == date }.sumOf { it.spendingPaise },
                accounts = accounts.filter { !it.isArchived },
                recent = entries.take(RECENT_COUNT).toItems(accounts, categories),
                budget = progress.find { it.budget.categoryId == null },
                warnings = progress.filter { it.level != BudgetLevel.Fine }.mapNotNull { item ->
                    categories.find { it.id == item.budget.categoryId }?.let { it to item }
                },
                due = due,
                upcoming = upcoming.take(UPCOMING_COUNT).toRuleItems(categories),
            )
        }.stateIn(viewModelScope, whileVisible, null)

    fun addDue(ruleId: String) {
        viewModelScope.launch { planning.addDueEntry(ruleId) }
    }

    fun skipDue(ruleId: String) {
        viewModelScope.launch { planning.skipDueEntry(ruleId) }
    }

    private companion object {
        const val RECENT_COUNT = 5
        const val UPCOMING_COUNT = 3
    }
}

@Composable
fun HomeScreen(
    onOpenEntry: (Entry) -> Unit,
    onOpenAccount: (String) -> Unit,
    onAddAccount: () -> Unit,
    onSeeAllEntries: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRule: (String) -> Unit,
    onOpenBudgets: () -> Unit,
    /** Something about the app itself, shown above everything else. */
    notice: @Composable () -> Unit = {},
    viewModel: HomeViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    TitledScreen(
        title = stringResource(R.string.home_title),
        action = {
            IconButton(onClick = onOpenSettings) {
                Icon(painterResource(UiR.drawable.ic_settings), stringResource(R.string.settings))
            }
        },
    ) {
        state?.let {
            notice()
            Spending(it, onOpenBudgets)
            for (rule in it.due) {
                DueCard(rule, onAdd = { viewModel.addDue(rule.id) }, onSkip = { viewModel.skipDue(rule.id) })
            }
            Accounts(it.accounts, onOpenAccount, onAddAccount)
            if (it.upcoming.isNotEmpty()) {
                Column {
                    Text(
                        text = stringResource(R.string.home_coming_up),
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    for (item in it.upcoming) RuleRow(item, onClick = { onOpenRule(item.rule.id) })
                }
            }
            Recent(it.recent, onOpenEntry, onSeeAllEntries)
        }
    }
}

@Composable
private fun Spending(state: HomeState, onOpenBudgets: () -> Unit) {
    Column {
        Text(
            text = stringResource(R.string.home_spent_this_month),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleMedium,
        )
        AmountText(state.spentThisMonthPaise, style = MaterialTheme.typography.displayMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.today), color = MaterialTheme.colorScheme.onSurfaceVariant)
            AmountText(state.spentTodayPaise)
        }
        if (state.budget != null || state.warnings.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .clickable(onClick = onOpenBudgets)
                    .padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.budget?.let { BudgetBar(it) }
                for ((category, progress) in state.warnings) {
                    Column {
                        Text(categoryName(category), style = MaterialTheme.typography.titleSmall)
                        BudgetBar(progress)
                    }
                }
            }
        }
    }
}

@Composable
private fun Accounts(accounts: List<Account>, onOpen: (String) -> Unit, onAdd: () -> Unit) {
    Column {
        SectionHeader(stringResource(R.string.accounts), stringResource(R.string.account_add), onAdd)
        Card(Modifier.fillMaxWidth()) {
            for (account in accounts) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(account.id) }
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(account.type.icon), contentDescription = null)
                    Text(account.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    AmountText(account.balancePaise, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun Recent(entries: List<EntryItem>, onOpen: (Entry) -> Unit, onSeeAll: () -> Unit) {
    if (entries.isEmpty()) {
        Text(
            text = stringResource(R.string.home_no_entries),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
        )
        return
    }
    Column {
        SectionHeader(stringResource(R.string.home_recent), stringResource(R.string.home_see_all), onSeeAll)
        for (item in entries) EntryRow(item, onClick = { onOpen(item.entry) })
    }
}

@Composable
private fun SectionHeader(title: String, action: String, onAction: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        TextButton(onClick = onAction) { Text(action) }
    }
}
