package io.github.rhlshlt.expensetracker.groups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.domain.SharedExpense
import io.github.rhlshlt.expensetracker.domain.SplitType
import io.github.rhlshlt.expensetracker.domain.amountForEditing
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.domain.isAmountInProgress
import io.github.rhlshlt.expensetracker.personal.AccountChoices
import io.github.rhlshlt.expensetracker.personal.AmountField
import io.github.rhlshlt.expensetracker.personal.CategoryChoices
import io.github.rhlshlt.expensetracker.personal.ChipGroup
import io.github.rhlshlt.expensetracker.personal.ChoiceChip
import io.github.rhlshlt.expensetracker.personal.DateChoices
import io.github.rhlshlt.expensetracker.personal.Destination
import io.github.rhlshlt.expensetracker.personal.DestinationChoices
import io.github.rhlshlt.expensetracker.personal.DestinationsViewModel
import io.github.rhlshlt.expensetracker.personal.EditorScaffold
import io.github.rhlshlt.expensetracker.personal.EntryDraft
import io.github.rhlshlt.expensetracker.personal.MoveDialog
import io.github.rhlshlt.expensetracker.personal.dayLabel
import io.github.rhlshlt.expensetracker.ui.AmountText
import kotlin.math.abs
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import io.github.rhlshlt.expensetracker.personal.R as PersonalR

@Composable
fun SharedExpenseScreen(
    groupId: String,
    expenseId: String?,
    onClose: () -> Unit,
    onDeleted: (String) -> Unit,
    onAddAccount: () -> Unit,
    draft: EntryDraft? = null,
    /** For a new expense: the user chose Personal (null) or another group. What they typed goes along. */
    onMoveTo: ((groupId: String?, draft: EntryDraft) -> Unit)? = null,
) {
    val viewModel = koinViewModel<SharedExpenseViewModel> {
        parametersOf(*listOfNotNull(groupId, expenseId, draft).toTypedArray())
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(state.outcome) {
        when (state.outcome) {
            null -> Unit
            SharedExpenseState.Outcome.Saved -> {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                onClose()
            }
            SharedExpenseState.Outcome.Deleted -> {
                onClose()
                onDeleted(state.id)
            }
        }
    }

    if (state.isBillOpen) {
        BillScreen(state, viewModel)
        return
    }
    val readOnly = state.readOnly
    val destinations by koinViewModel<DestinationsViewModel>().destinations.collectAsStateWithLifecycle()
    // Null: not moving. Empty: to Personal.
    var moving by rememberSaveable { mutableStateOf<String?>(null) }
    fun move(to: String) = onMoveTo?.invoke(to.ifEmpty { null }, EntryDraft(state.amount, state.title))
    EditorScaffold(
        title = stringResource(
            when {
                state.isNew -> R.string.expense_add
                readOnly != null -> R.string.expense_details
                else -> R.string.expense_edit
            },
        ),
        onClose = onClose,
        onSave = viewModel::save,
        deleteLabel = if (state.isNew || readOnly != null) null else stringResource(R.string.expense_delete),
        onDelete = viewModel::delete,
        canSave = readOnly == null,
        // Says where it goes, so nothing personal lands in a group by mistake.
        saveLabel = if (state.isNew && state.groupName.isNotEmpty()) stringResource(R.string.save_to, state.groupName) else null,
    ) {
        if (state.isLoaded && state.isNew && onMoveTo != null) {
            DestinationChoices(destinations, selected = groupId) { to ->
                val target = to.orEmpty()
                when {
                    to == groupId -> Unit
                    state.amount.isNotBlank() || state.title.isNotBlank() -> moving = target
                    else -> move(target)
                }
            }
        }
        when {
            !state.isLoaded -> Unit
            readOnly != null -> ExpenseDetails(groupId, readOnly, state)
            else -> {
                state.addedBy?.let { AddedBy(it) }
                ExpenseForm(groupId, state, viewModel, onAddAccount)
            }
        }
    }
    moving?.let { to ->
        MoveConfirm(to, destinations, onMove = {
            moving = null
            move(to)
        }, onDismiss = { moving = null })
    }
}

@Composable
internal fun MoveConfirm(to: String, destinations: List<Destination>, onMove: () -> Unit, onDismiss: () -> Unit) {
    MoveDialog(
        to = destinations.find { it.id == to }?.name ?: stringResource(PersonalR.string.destination_personal),
        kept = stringResource(R.string.destination_kept_group),
        onMove = onMove,
        onDismiss = onDismiss,
    )
}

@Composable
internal fun AddedBy(member: Member) {
    Text(stringResource(R.string.added_by, memberName(member)), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** An expense the user may not change: what it is, who it is for, and the comments. */
@Composable
private fun ExpenseDetails(groupId: String, expense: SharedExpense, state: SharedExpenseState) {
    fun member(id: String) = state.members.find { it.id == id }
    Text(stringResource(R.string.not_yours), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(expense.title.ifEmpty { stringResource(R.string.history_expense) }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            AmountText(expense.totalPaise, style = MaterialTheme.typography.titleLarge)
        }
        Text(dayLabel(expense.date))
        state.addedBy?.let { AddedBy(it) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (paid in expense.paid) DetailLine(stringResource(R.string.history_paid, memberName(member(paid.memberId))), paid.paise)
        if (!state.isTracking) {
            for (share in expense.shares) DetailLine(stringResource(R.string.share_label, memberName(member(share.memberId))), share.paise)
        }
    }
    // Starts a comment, so whoever owns it sees what should change.
    val comments = koinViewModel<CommentsViewModel>(key = "comments-${expense.id}") { parametersOf(groupId, expense.id) }
    val suggestion = stringResource(R.string.suggest_start)
    OutlinedButton(onClick = { comments.setDraft(suggestion) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.suggest_change)) }
    Comments(groupId, expense.id)
}

@Composable
private fun DetailLine(text: String, paise: Long) {
    Row {
        Text(text, Modifier.weight(1f))
        AmountText(paise)
    }
}

@Composable
private fun ExpenseForm(groupId: String, state: SharedExpenseState, viewModel: SharedExpenseViewModel, onAddAccount: () -> Unit) {
    val totalFocus = remember { FocusRequester() }
    var hasFocusedTotal by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // The number pad opens by itself for a new expense, but not again after rotating the phone.
        if (state.isNew && state.amount.isEmpty() && !hasFocusedTotal) totalFocus.requestFocus()
        hasFocusedTotal = true
    }
    AmountField(
        value = state.amount,
        onChange = viewModel::setAmount,
        label = stringResource(R.string.expense_total),
        modifier = Modifier.focusRequester(totalFocus),
        problem = stringResource(R.string.amount_missing).takeIf { state.showProblems && state.totalPaise == null },
    )
    OutlinedTextField(
        value = state.title,
        onValueChange = viewModel::setTitle,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.expense_title)) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        singleLine = true,
    )
    PaidBy(state, viewModel)
    if (state.needsAccount) {
        AccountChoices(
            type = EntryType.Expense,
            accounts = state.accounts,
            accountId = state.accountId,
            toAccountId = null,
            showProblems = state.showProblems,
            onSelect = viewModel::setAccount,
            onSelectTo = {},
            onAdd = onAddAccount,
        )
    }
    if (!state.isTracking) Split(state, viewModel)
    CategoryChoices(state.categories, state.categoryId, viewModel::setCategory, onAdd = null)
    DateChoices(state.date, viewModel::setDate)
    if (!state.isNew) Comments(groupId, state.id)
}

@Composable
private fun PaidBy(state: SharedExpenseState, viewModel: SharedExpenseViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChipGroup(stringResource(R.string.expense_paid_by)) {
            for (member in state.members) {
                val isSelected = !state.hasSeveralPayers && member.id == state.payerId
                ChoiceChip(memberName(member), isSelected, { viewModel.setPayer(member.id) })
            }
            ChoiceChip(stringResource(R.string.expense_several), state.hasSeveralPayers, viewModel::setSeveralPayers)
        }
        if (state.hasSeveralPayers) {
            for (member in state.members) {
                MemberRow(member) {
                    val label = stringResource(R.string.paid_label, memberName(member))
                    NumberField(state.payerAmounts[member.id].orEmpty(), label, "₹") { viewModel.setPayerAmount(member.id, it) }
                }
            }
            if (state.totalPaise != null) LeftText(state.leftToPay, isPercent = false, state.showProblems)
        }
    }
}

@Composable
private fun Split(state: SharedExpenseState, viewModel: SharedExpenseViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ChipGroup(stringResource(R.string.split)) {
            for (type in SplitType.entries) {
                ChoiceChip(stringResource(type.label), type == state.splitType, { viewModel.setSplitType(type) })
            }
        }
        if (state.splitType == SplitType.Items) {
            BillSummary(state, viewModel)
            return@Column
        }
        val shares = state.shares.orEmpty().associate { it.memberId to it.paise }
        for (member in state.members) {
            if (state.splitType == SplitType.Equal) {
                val isIncluded = member.id in state.included
                MemberRow(
                    member = member,
                    modifier = Modifier.toggleable(isIncluded, role = Role.Checkbox) { viewModel.toggleIncluded(member.id) },
                    start = { Checkbox(checked = isIncluded, onCheckedChange = null) },
                ) { shares[member.id]?.let { AmountText(it, style = MaterialTheme.typography.bodyLarge) } }
            } else {
                MemberRow(member) {
                    // For exact amounts the field already says it.
                    if (state.splitType != SplitType.Exact) shares[member.id]?.let { AmountText(it) }
                    SplitField(state, member, viewModel)
                }
            }
        }
        when {
            state.splitType == SplitType.Equal && state.included.isEmpty() || state.splitType == SplitType.Shares && shares.isEmpty() && state.totalPaise != null ->
                if (state.showProblems) Text(stringResource(R.string.split_nobody), color = MaterialTheme.colorScheme.error)
            state.splitType == SplitType.Percent -> LeftText(state.leftToSplit, isPercent = true, state.showProblems)
            state.splitType == SplitType.Exact && state.totalPaise != null -> LeftText(state.leftToSplit, isPercent = false, state.showProblems)
        }
    }
}

@Composable
private fun BillSummary(state: SharedExpenseState, viewModel: SharedExpenseViewModel) {
    val shares = state.billShares
    for (share in shares.orEmpty()) {
        MemberRow(state.members.find { it.id == share.memberId }) { AmountText(share.paise, style = MaterialTheme.typography.bodyLarge) }
    }
    if (shares == null) {
        Text(
            text = stringResource(R.string.bill_unfinished),
            color = if (state.showProblems) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else if (state.totalPaise != null) {
        LeftText(state.leftToSplit, isPercent = false, state.showProblems)
    }
    OutlinedButton(onClick = viewModel::openBill, Modifier.fillMaxWidth()) { Text(stringResource(R.string.bill_edit)) }
}

@Composable
private fun SplitField(state: SharedExpenseState, member: Member, viewModel: SharedExpenseViewModel) {
    val text = state.inputs[member.id].orEmpty()
    val label = stringResource(R.string.share_label, memberName(member))
    when (state.splitType) {
        SplitType.Percent -> NumberField(text, label, suffix = "%") { viewModel.setInput(member.id, it) }
        SplitType.Shares -> NumberField(text, label, isWhole = true) { viewModel.setInput(member.id, it) }
        else -> NumberField(text, label, "₹") { viewModel.setInput(member.id, it) }
    }
}

@Composable
internal fun MemberRow(
    member: Member?,
    modifier: Modifier = Modifier,
    start: @Composable () -> Unit = {},
    end: @Composable () -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        start()
        Text(memberName(member), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        end()
    }
}

/** The name is written beside the field, so [label] is only for screen readers. */
@Composable
internal fun NumberField(
    value: String,
    label: String,
    prefix: String? = null,
    suffix: String? = null,
    isWhole: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { text ->
            val isGood = if (isWhole) text.length <= 3 && text.all { it in '0'..'9' } else isAmountInProgress(text)
            if (isGood) onChange(text)
        },
        modifier = Modifier
            .width(132.dp)
            .semantics { contentDescription = label },
        textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.End),
        prefix = prefix?.let { { Text(it) } },
        suffix = suffix?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isWhole) KeyboardType.Number else KeyboardType.Decimal,
            imeAction = ImeAction.Next,
        ),
        singleLine = true,
    )
}

@Composable
internal fun LeftText(left: Long, isPercent: Boolean, showProblems: Boolean) {
    val amount = if (isPercent) "${amountForEditing(abs(left))}%" else formatRupees(abs(left))
    Text(
        text = when {
            left > 0 -> stringResource(R.string.split_left, amount)
            left < 0 -> stringResource(R.string.split_too_much, amount)
            else -> stringResource(R.string.split_fits)
        },
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = if (left != 0L && showProblems) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.titleSmall,
    )
}

private val SplitType.label: Int
    get() = when (this) {
        SplitType.Equal -> R.string.split_equal
        SplitType.Exact -> R.string.split_exact
        SplitType.Percent -> R.string.split_percent
        SplitType.Shares -> R.string.split_shares
        SplitType.Items -> R.string.split_items
    }
