package io.github.rhlshlt.expensetracker.personal

import android.text.format.DateFormat
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.AccountRepository
import io.github.rhlshlt.expensetracker.data.AccountStatus
import io.github.rhlshlt.expensetracker.data.GroupsRepository
import io.github.rhlshlt.expensetracker.data.LoansRepository
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.PlanningRepository
import io.github.rhlshlt.expensetracker.data.ledgers
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.BudgetLevel
import io.github.rhlshlt.expensetracker.domain.BudgetProgress
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.Comparison
import io.github.rhlshlt.expensetracker.domain.DaySpending
import io.github.rhlshlt.expensetracker.domain.LoanTotals
import io.github.rhlshlt.expensetracker.domain.RecurringRule
import io.github.rhlshlt.expensetracker.domain.lastDays
import io.github.rhlshlt.expensetracker.domain.monthSpending
import io.github.rhlshlt.expensetracker.domain.progress
import io.github.rhlshlt.expensetracker.domain.totals
import io.github.rhlshlt.expensetracker.ui.TitledScreen
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** What the user gets back from a group, or owes it when below zero. */
data class GroupMoney(val groupId: String, val name: String, val paise: Long)

data class HomeState(
    val today: LocalDate,
    val spentThisMonth: Comparison,
    /** The budget for the whole month, if there is one. */
    val budget: BudgetProgress?,
    /** Categories that have used 80% or more of their budget. */
    val warnings: List<Pair<Category, BudgetProgress>>,
    /** Waiting for the user to add or skip. */
    val due: List<RecurringRule>,
    val next: RuleItem?,
    val lastDays: List<DaySpending>,
    val accounts: List<Account>,
    val hasEntries: Boolean,
    val hasGroups: Boolean = false,
    /** Only groups where something is still open. */
    val groups: List<GroupMoney> = emptyList(),
    /** Money borrowed or lent that is still open. */
    val loans: LoanTotals? = null,
    val firstName: String? = null,
    val isSignedOut: Boolean = false,
) {
    /** Someone who just installed the app sees how to start instead of a row of zeros. */
    val isNew: Boolean get() = !hasEntries && !hasGroups
}

/** How long to keep working after the screen goes away, so rotating the phone does not reload. */
internal val whileVisible = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000)

class HomeViewModel(
    personal: PersonalRepository,
    private val planning: PlanningRepository,
    groups: GroupsRepository,
    account: AccountRepository,
    loans: LoansRepository,
    today: () -> LocalDate = LocalDate::now,
) : ViewModel() {

    private val money = combine(
        personal.entries,
        personal.accounts,
        personal.categories,
        planning.rules,
        flow { emitAll(planning.budgets(YearMonth.from(today()))) },
    ) { entries, accounts, categories, rules, budgets ->
        val date = today()
        val progress = budgets.progress(entries, YearMonth.from(date))
        val (due, upcoming) = rules.filter { !it.isFinished }.partition { it.isDue(date) && !it.addAutomatically }
        HomeState(
            today = date,
            spentThisMonth = entries.monthSpending(date),
            budget = progress.find { it.budget.categoryId == null },
            warnings = progress.filter { it.level != BudgetLevel.Fine }.mapNotNull { item ->
                categories.find { it.id == item.budget.categoryId }?.let { it to item }
            },
            due = due,
            next = upcoming.sortedBy { it.nextDue }.take(1).toRuleItems(categories).firstOrNull(),
            lastDays = entries.lastDays(date, DAYS_SHOWN),
            accounts = accounts.filter { !it.isArchived },
            hasEntries = entries.isNotEmpty(),
        )
    }

    // The page must not wait for the account, or fail because of it: it only adds a name.
    private val accountStatus = account.status
        .onStart { emit(AccountStatus.Loading) }
        .catch { emit(AccountStatus.Loading) }

    /** Null until the first data arrives. */
    val state: StateFlow<HomeState?> = combine(
        money,
        groups.ledgers(),
        accountStatus,
        loans.loans,
    ) { money, ledgers, status, allLoans ->
        money.copy(
            hasGroups = ledgers.isNotEmpty(),
            groups = ledgers.filter { it.myBalance != 0L }.map { GroupMoney(it.group.id, it.group.name, it.myBalance) },
            loans = allLoans.totals().takeIf { !it.isEmpty },
            firstName = (status as? AccountStatus.SignedIn)?.name?.trim()?.substringBefore(' ')?.ifEmpty { null },
            isSignedOut = status == AccountStatus.SignedOut,
        )
    }.stateIn(viewModelScope, whileVisible, null)

    fun addDue(ruleId: String) {
        viewModelScope.launch { planning.addDueEntry(ruleId) }
    }

    fun skipDue(ruleId: String) {
        viewModelScope.launch { planning.skipDueEntry(ruleId) }
    }

    private companion object {
        const val DAYS_SHOWN = 7
    }
}

/** How things are going, in a few cards. The entries themselves have their own tab. */
@Composable
fun HomeScreen(
    onAddExpense: () -> Unit,
    onOpenAnalytics: () -> Unit,
    onOpenGroups: () -> Unit,
    onOpenGroup: (String) -> Unit,
    onAddGroup: () -> Unit,
    onOpenAccount: (String) -> Unit,
    onAddAccount: () -> Unit,
    onOpenSettings: () -> Unit,
    onSignIn: () -> Unit,
    onOpenRule: (String) -> Unit,
    onOpenBudgets: () -> Unit,
    onOpenLoans: () -> Unit,
    /** Something about the app itself, shown above everything else. */
    notice: @Composable () -> Unit = {},
    viewModel: HomeViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val greeting = stringResource(if (state?.isNew == true) R.string.home_welcome else greetingAt(LocalTime.now().hour))

    TitledScreen(
        title = listOfNotNull(greeting, state?.firstName).joinToString(", "),
        subtitle = longDate(state?.today ?: LocalDate.now()),
        action = {
            IconButton(onClick = onOpenSettings) {
                Icon(painterResource(UiR.drawable.ic_settings), stringResource(R.string.settings))
            }
        },
    ) {
        state?.let {
            notice()
            if (it.isNew) WelcomeCard(onAddExpense) else MonthCard(it, onOpenBudgets)
            for (rule in it.due) {
                DueCard(rule, onAdd = { viewModel.addDue(rule.id) }, onSkip = { viewModel.skipDue(rule.id) })
            }
            if (it.warnings.isNotEmpty()) WarningsCard(it.warnings, onOpenBudgets)
            if (it.lastDays.any { day -> day.paise > 0 }) LastDaysCard(it.lastDays, onOpenAnalytics)
            GroupCards(it.groups, onOpenGroup, onOpenGroups)
            it.loans?.let { totals -> LoansCard(totals, onOpenLoans) }
            if (it.isNew) FirstSteps(it, onOpenBudgets, onAddGroup, onSignIn)
            AccountCards(it.accounts, onOpenAccount, onAddAccount)
            it.next?.let { item -> NextCard(item, onOpenRule) }
        }
    }
}

private fun greetingAt(hour: Int): Int = when (hour) {
    in 4..11 -> R.string.home_morning
    in 12..16 -> R.string.home_afternoon
    else -> R.string.home_evening
}

@Composable
private fun longDate(date: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    return date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale))
}
