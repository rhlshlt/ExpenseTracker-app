package io.github.rhlshlt.expensetracker.groups

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.GroupsRepository
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.ledgers
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.Group
import io.github.rhlshlt.expensetracker.domain.GroupLedger
import io.github.rhlshlt.expensetracker.domain.GroupMode
import io.github.rhlshlt.expensetracker.domain.Payment
import io.github.rhlshlt.expensetracker.domain.Settlement
import io.github.rhlshlt.expensetracker.domain.SharedExpense
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.personal.CategoryBadge
import io.github.rhlshlt.expensetracker.personal.categoryName
import io.github.rhlshlt.expensetracker.personal.dayLabel
import io.github.rhlshlt.expensetracker.ui.AmountText
import io.github.rhlshlt.expensetracker.ui.EmptyState
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** Either an expense or a settlement. */
internal data class GroupRecord(val date: LocalDate, val expense: SharedExpense? = null, val settlement: Settlement? = null) {
    val id: String get() = expense?.id ?: settlement?.id.orEmpty()
}

data class GroupState(val ledger: GroupLedger, val categories: Map<String, Category>) {
    /** Newest first. The sort keeps the order within a day. */
    internal val records: List<GroupRecord> =
        (ledger.expenses.map { GroupRecord(it.date, expense = it) } + ledger.settlements.map { GroupRecord(it.date, settlement = it) })
            .sortedByDescending { it.date }
}

class GroupViewModel(groupId: String, groups: GroupsRepository, personal: PersonalRepository) : ViewModel() {
    /** Null while loading, and while the group is not on this phone. */
    val state: StateFlow<GroupState?> = combine(groups.ledgers(), personal.categories) { ledgers, categories ->
        ledgers.find { it.group.id == groupId }?.let { GroupState(it, categories.associateBy { category -> category.id }) }
    }.stateIn(viewModelScope, whileVisible, null)

    /**
     * True once loaded without the group: it was deleted, has not synced yet, or uses a newer format
     * than this app reads. Turns false by itself when it arrives.
     */
    val isMissing: StateFlow<Boolean> = groups.ledgers().map { ledgers -> ledgers.none { it.group.id == groupId } }
        .stateIn(viewModelScope, whileVisible, false)
}

/** Instead of an empty screen, when a group is not on this phone. */
@Composable
internal fun MissingGroup() {
    EmptyState(
        icon = UiR.drawable.ic_list,
        title = stringResource(R.string.group_missing_title),
        message = stringResource(R.string.group_missing_message),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupScreen(
    groupId: String,
    onClose: () -> Unit,
    onEdit: () -> Unit,
    onOpenHistory: () -> Unit,
    onInvite: (String) -> Unit,
    onChooseMe: () -> Unit,
    onAddExpense: () -> Unit,
    onOpenExpense: (String) -> Unit,
    onOpenSettlement: (String) -> Unit,
    onSettle: () -> Unit,
    onOpenReport: () -> Unit = {},
) {
    val viewModel = koinViewModel<GroupViewModel> { parametersOf(groupId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isMissing by viewModel.isMissing.collectAsStateWithLifecycle()
    val group = state?.ledger?.group

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(group?.name.orEmpty()) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(UiR.drawable.ic_close), stringResource(UiR.string.close))
                    }
                },
                actions = {
                    if (group != null) {
                        if (!group.isLeft) {
                            IconButton(onClick = { onInvite(group.name) }) {
                                Icon(painterResource(UiR.drawable.ic_person_add), stringResource(R.string.people_title))
                            }
                        }
                        IconButton(onClick = onOpenHistory) {
                            Icon(painterResource(UiR.drawable.ic_history), stringResource(R.string.history))
                        }
                        IconButton(onClick = onEdit) {
                            Icon(painterResource(UiR.drawable.ic_settings), stringResource(R.string.group_edit))
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (group != null && !group.isLeft) {
                ExtendedFloatingActionButton(
                    onClick = onAddExpense,
                    // This kind of button hides its text from screen readers, so the icon has to say it.
                    icon = { Icon(painterResource(UiR.drawable.ic_add), stringResource(R.string.expense_add)) },
                    text = { Text(stringResource(R.string.expense_add)) },
                )
            }
        },
    ) { padding ->
        val loaded = state
        if (loaded == null) {
            if (isMissing) Box(Modifier.padding(padding).padding(20.dp)) { MissingGroup() }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.padding(padding),
            // Room to scroll the last row out from under the button.
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp),
        ) {
            val isLeft = loaded.ledger.group.isLeft
            if (isLeft) {
                item(key = "left") {
                    Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                        Text(stringResource(R.string.left_message), Modifier.padding(16.dp))
                    }
                }
            }
            if (loaded.ledger.group.me == null && !isLeft) {
                item(key = "who") {
                    Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.who_missing))
                            Button(onClick = onChooseMe) { Text(stringResource(R.string.who_title)) }
                        }
                    }
                }
            }
            item(key = "summary") {
                if (loaded.ledger.group.mode == GroupMode.Tracking) Spending(loaded.ledger) else Summary(loaded.ledger, onSettle.takeIf { !isLeft })
            }
            if (loaded.ledger.expenses.isNotEmpty()) {
                item(key = "report") {
                    OutlinedButton(onClick = onOpenReport, Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(stringResource(R.string.group_report)) }
                }
            }
            if (loaded.records.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = UiR.drawable.ic_list,
                        title = stringResource(R.string.group_empty_title),
                        message = stringResource(R.string.group_empty_message),
                    )
                }
            }
            for ((date, records) in loaded.records.groupBy { it.date }) {
                item(key = date.toString()) {
                    Text(
                        text = dayLabel(date),
                        modifier = Modifier
                            .padding(top = 20.dp, bottom = 4.dp)
                            .semantics { heading() },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                items(records, key = { it.id }) { record ->
                    // Nothing changes any more in a group the user left.
                    record.expense?.let { ExpenseRow(it, loaded, onClick = { onOpenExpense(it.id) }.takeIf { !isLeft }) }
                    record.settlement?.let {
                        SettlementRow(it, loaded.ledger.group, onClick = { onOpenSettlement(it.id) }.takeIf { !isLeft })
                    }
                }
            }
        }
    }
}

/** For a group that only records spending: what it spent together, and what each person paid. No debts. */
@Composable
private fun Spending(ledger: GroupLedger) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.tracking_total, formatRupees(ledger.totalPaise)), style = MaterialTheme.typography.headlineSmall)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (member in ledger.group.members) {
                    val paid = ledger.contributions[member.id] ?: 0
                    if (!member.isActive && paid == 0L) continue
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(memberName(member), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.tracking_paid, formatRupees(paid)), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun Summary(ledger: GroupLedger, onSettle: (() -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BalanceText(ledger.myBalance, isLarge = true)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // The line above already says it for the user.
                for (member in ledger.group.members.filter { !it.isMe }) {
                    val balance = ledger.balances[member.id] ?: 0
                    if (!member.isActive && balance == 0L) continue
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(memberName(member), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = when {
                                balance > 0 -> stringResource(R.string.member_gets, formatRupees(balance))
                                balance < 0 -> stringResource(R.string.member_owes, formatRupees(abs(balance)))
                                else -> stringResource(R.string.member_settled)
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (ledger.payments.isNotEmpty() && onSettle != null) {
            Button(onClick = onSettle, Modifier.fillMaxWidth()) { Text(stringResource(R.string.settle_up)) }
        }
    }
}

/** A row for something that happened in the group. */
@Composable
private fun RecordRow(category: Category?, title: String, details: String, onClick: (() -> Unit)?, end: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .heightIn(min = 64.dp)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(category)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(details, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        end()
    }
}

@Composable
private fun ExpenseRow(expense: SharedExpense, state: GroupState, onClick: (() -> Unit)?) {
    val group = state.ledger.group
    val category = state.categories[expense.categoryId]
    val payer = expense.paid.singleOrNull()
    val total = formatRupees(expense.totalPaise)
    val details = when {
        payer == null -> pluralStringResource(R.plurals.paid_by_several, expense.paid.size, expense.paid.size, total)
        payer.memberId == group.me?.id -> stringResource(R.string.paid_by_you, total)
        else -> stringResource(R.string.paid_by, memberName(group.members.find { it.id == payer.memberId }), total)
    }
    val mine = group.me?.let { expense.paidBy(it.id) - expense.shareOf(it.id) } ?: 0
    RecordRow(category, expense.title.ifEmpty { category?.let { categoryName(it) }.orEmpty() }, details, onClick) {
        // Nobody owes anything in a group that only records spending.
        if (group.mode == GroupMode.Tracking) return@RecordRow
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = stringResource(
                    when {
                        mine > 0 -> R.string.expense_lent
                        mine < 0 -> R.string.expense_borrowed
                        else -> R.string.expense_even
                    },
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            if (mine != 0L) AmountText(abs(mine), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun SettlementRow(settlement: Settlement, group: Group, onClick: (() -> Unit)?) {
    val from = group.members.find { it.id == settlement.fromId }
    val to = group.members.find { it.id == settlement.toId }
    val title = when {
        from?.isMe == true -> stringResource(R.string.settled_by_you, memberName(to))
        to?.isMe == true -> stringResource(R.string.settled_to_you, memberName(from))
        else -> stringResource(R.string.settled, memberName(from), memberName(to))
    }
    RecordRow(null, title, stringResource(R.string.settlement), onClick) {
        AmountText(settlement.paise, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun SettleScreen(groupId: String, onClose: () -> Unit, onRecord: (Payment?) -> Unit) {
    val viewModel = koinViewModel<GroupViewModel> { parametersOf(groupId) }
    val state by viewModel.state.collectAsStateWithLifecycle()

    ListScaffold(stringResource(R.string.settle_up), onClose) {
        val ledger = state?.ledger ?: return@ListScaffold
        Column(Modifier.padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val count = ledger.payments.size
            Text(
                text = if (count == 0) {
                    stringResource(R.string.settle_done)
                } else {
                    pluralStringResource(R.plurals.settle_count, count, count)
                },
                style = MaterialTheme.typography.titleMedium,
            )
            for (payment in ledger.payments) PaymentCard(payment, ledger.group, onRecord)
            Text(stringResource(R.string.settle_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { onRecord(null) }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.settle_other))
            }
        }
    }
}

@Composable
private fun PaymentCard(payment: Payment, group: Group, onRecord: (Payment) -> Unit) {
    val from = group.members.find { it.id == payment.fromId }
    val to = group.members.find { it.id == payment.toId }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = when {
                        from?.isMe == true -> stringResource(R.string.pay_by_you, memberName(to))
                        to?.isMe == true -> stringResource(R.string.pay_to_you, memberName(from))
                        else -> stringResource(R.string.pay, memberName(from), memberName(to))
                    },
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                AmountText(payment.paise, style = MaterialTheme.typography.titleMedium)
            }
            OutlinedButton(onClick = { onRecord(payment) }) { Text(stringResource(R.string.settle_record)) }
        }
    }
}
