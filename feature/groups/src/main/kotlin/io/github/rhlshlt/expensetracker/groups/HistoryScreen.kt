package io.github.rhlshlt.expensetracker.groups

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.GroupsRepository
import io.github.rhlshlt.expensetracker.data.ledgers
import io.github.rhlshlt.expensetracker.domain.Activity
import io.github.rhlshlt.expensetracker.domain.ActivityAction
import io.github.rhlshlt.expensetracker.domain.Group
import io.github.rhlshlt.expensetracker.domain.SharedExpense
import io.github.rhlshlt.expensetracker.personal.dayLabel
import io.github.rhlshlt.expensetracker.ui.AmountText
import io.github.rhlshlt.expensetracker.ui.EmptyState
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** [isCurrent] is true if the expense or settlement still looks like this. */
data class HistoryItem(val activity: Activity, val isCurrent: Boolean)

data class HistoryState(val group: Group, val items: List<HistoryItem>)

class HistoryViewModel(groupId: String, private val repository: GroupsRepository) : ViewModel() {

    /** Null while loading. */
    val state: StateFlow<HistoryState?> = combine(repository.ledgers(), repository.activity) { ledgers, activity ->
        val ledger = ledgers.find { it.group.id == groupId } ?: return@combine null
        // Who added a record is not part of how it looks.
        val current = ledger.expenses.associate { it.id to it.copy(createdBy = null) } +
            ledger.settlements.associate { it.id to it.copy(createdBy = null) }
        HistoryState(
            ledger.group,
            activity.filter { it.groupId == groupId }.map {
                val version = it.expense?.copy(createdBy = null) ?: it.settlement?.copy(createdBy = null)
                HistoryItem(it, version != null && current[it.recordId] == version)
            },
        )
    }.stateIn(viewModelScope, whileVisible, null)

    fun restore(activityId: String) {
        viewModelScope.launch { repository.restoreVersion(activityId) }
    }
}

@Composable
fun HistoryScreen(groupId: String, onClose: () -> Unit) {
    val viewModel = koinViewModel<HistoryViewModel> { parametersOf(groupId) }
    val state by viewModel.state.collectAsStateWithLifecycle()

    ListScaffold(stringResource(R.string.history), onClose) {
        val loaded = state ?: return@ListScaffold
        if (loaded.items.isEmpty()) {
            EmptyState(
                icon = UiR.drawable.ic_history,
                title = stringResource(R.string.history_empty_title),
                message = stringResource(R.string.history_empty_message),
            )
            return@ListScaffold
        }
        Text(stringResource(R.string.history_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (item in loaded.items.take(MAX_SHOWN)) {
            HistoryRow(item, loaded.group, onRestore = { viewModel.restore(item.activity.id) })
            HorizontalDivider()
        }
    }
}

@Composable
private fun HistoryRow(item: HistoryItem, group: Group, onRestore: () -> Unit) {
    val activity = item.activity
    var isOpen by rememberSaveable(activity.id) { mutableStateOf(false) }
    fun name(id: String) = group.members.find { it.id == id }
    val expense = activity.expense
    val settlement = activity.settlement
    val who = memberName(name(activity.memberId))
    if (activity.action.isEvent) {
        PeopleRow(activity, who, memberName(name(activity.recordId)))
        return
    }
    val what = when (activity.action) {
        ActivityAction.Added -> stringResource(R.string.history_added, who)
        ActivityAction.Changed -> stringResource(R.string.history_changed, who)
        ActivityAction.Deleted -> stringResource(R.string.history_deleted, who)
        ActivityAction.Restored -> stringResource(R.string.history_restored, who)
        ActivityAction.Conflict -> stringResource(R.string.history_conflict)
        ActivityAction.Refused -> stringResource(R.string.history_refused)
        else -> ""
    }
    val time = DateUtils.getRelativeDateTimeString(
        LocalContext.current,
        activity.at,
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.WEEK_IN_MILLIS,
        0,
    )
    Column(
        Modifier
            .fillMaxWidth()
            .clickable { isOpen = !isOpen }
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.heightIn(min = 24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(
                text = expense?.title?.ifEmpty { null }
                    ?: stringResource(if (expense != null) R.string.history_expense else R.string.settlement),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
            )
            AmountText(expense?.totalPaise ?: settlement?.paise ?: 0, style = MaterialTheme.typography.bodyLarge)
        }
        Text(what, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("$time", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        if (!isOpen) return@Column

        if (expense != null) ExpenseVersion(expense, group)
        if (settlement != null) {
            Text(stringResource(R.string.settled, memberName(name(settlement.fromId)), memberName(name(settlement.toId))))
            Text(dayLabel(settlement.date))
        }
        if (item.isCurrent) {
            Text(stringResource(R.string.history_current), style = MaterialTheme.typography.titleSmall)
        } else if (expense?.mayBeChangedIn(group) == false || settlement?.mayBeChangedIn(group) == false) {
            Text(stringResource(R.string.history_not_yours), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            OutlinedButton(onClick = onRestore) { Text(stringResource(R.string.history_restore)) }
        }
    }
}

/** Someone joined, left, was removed, or became an admin or stopped being one; or the group changed what it is for. */
@Composable
private fun PeopleRow(activity: Activity, who: String, about: String) {
    val text = when (activity.action) {
        ActivityAction.Joined -> stringResource(R.string.history_joined, about)
        ActivityAction.Left -> stringResource(R.string.history_left, about)
        ActivityAction.Removed -> stringResource(R.string.history_removed, who, about)
        ActivityAction.MadeAdmin -> stringResource(R.string.history_made_admin, who, about)
        ActivityAction.SwitchedToTracking -> stringResource(R.string.history_to_tracking, who)
        ActivityAction.SwitchedToSplit -> stringResource(R.string.history_to_split, who)
        else -> stringResource(R.string.history_not_admin, who, about)
    }
    val time = DateUtils.getRelativeDateTimeString(LocalContext.current, activity.at, DateUtils.MINUTE_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0)
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        Text("$time", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ExpenseVersion(expense: SharedExpense, group: Group) {
    Text(dayLabel(expense.date))
    for (paid in expense.paid) Line(stringResource(R.string.history_paid, memberName(group.members.find { it.id == paid.memberId })), paid.paise)
    for (share in expense.shares) Line(stringResource(R.string.share_label, memberName(group.members.find { it.id == share.memberId })), share.paise)
}

@Composable
private fun Line(text: String, paise: Long) {
    Row {
        Text(text, Modifier.weight(1f))
        AmountText(paise)
    }
}

/** Older ones stay stored, but nobody scrolls that far. */
private const val MAX_SHOWN = 200
