package io.github.rhlshlt.expensetracker.groups

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.GroupsRepository
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.ledgers
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.domain.Payment
import io.github.rhlshlt.expensetracker.domain.Settlement
import io.github.rhlshlt.expensetracker.domain.amountForEditing
import io.github.rhlshlt.expensetracker.domain.parseRupees
import io.github.rhlshlt.expensetracker.personal.AccountChoices
import io.github.rhlshlt.expensetracker.personal.AmountField
import io.github.rhlshlt.expensetracker.personal.ChipGroup
import io.github.rhlshlt.expensetracker.personal.ChoiceChip
import io.github.rhlshlt.expensetracker.personal.DateChoices
import io.github.rhlshlt.expensetracker.personal.EditorScaffold
import io.github.rhlshlt.expensetracker.personal.dayLabel
import io.github.rhlshlt.expensetracker.ui.AmountText
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** What to open: an existing settlement, a suggested payment to note, or neither for an empty form. */
data class SettlementTarget(val groupId: String, val settlementId: String? = null, val payment: Payment? = null)

data class SettlementState(
    val isLoaded: Boolean = false,
    val isNew: Boolean = true,
    /** Only whoever noted it, and the two people in it, may change it. */
    val isReadOnly: Boolean = false,
    val addedBy: Member? = null,
    val members: List<Member> = emptyList(),
    val fromId: String? = null,
    val toId: String? = null,
    val amount: String = "",
    val date: LocalDate,
    val accountId: String? = null,
    val allAccounts: List<Account> = emptyList(),
    val showProblems: Boolean = false,
    val outcome: Outcome? = null,
) {
    sealed interface Outcome {
        data object Saved : Outcome
        data class Deleted(val id: String) : Outcome
    }

    private val me: String? get() = members.find { it.isMe }?.id
    val paise: Long? get() = parseRupees(amount)?.takeIf { it > 0 }
    val isReceiving: Boolean get() = toId != null && toId == me
    val needsAccount: Boolean get() = isReceiving || fromId != null && fromId == me
    val accounts: List<Account> get() = allAccounts.filter { !it.isArchived || it.id == accountId }
}

class SettlementViewModel(
    private val target: SettlementTarget,
    private val groups: GroupsRepository,
    private val personal: PersonalRepository,
    today: LocalDate = LocalDate.now(),
) : ViewModel() {

    private val id = target.settlementId ?: UUID.randomUUID().toString()
    private val mutableState = MutableStateFlow(SettlementState(isNew = target.settlementId == null, date = today))
    val state: StateFlow<SettlementState> = mutableState.asStateFlow()
    private var isSaving = false

    init {
        viewModelScope.launch {
            val ledger = groups.ledgers().first().find { it.group.id == target.groupId } ?: return@launch
            val settlement = ledger.settlements.find { it.id == target.settlementId }
            val accounts = personal.accounts.first()
            val usable = accounts.filter { !it.isArchived }.map { it.id }
            val usualAccount = personal.entries.first().firstOrNull { it.accountId in usable }?.accountId ?: usable.firstOrNull()
            val from = settlement?.fromId ?: target.payment?.fromId
            val to = settlement?.toId ?: target.payment?.toId
            val paise = settlement?.paise ?: target.payment?.paise
            val usedAccount = settlement?.let { groups.accountOf(it.id) }
            mutableState.update { state ->
                state.copy(
                    isLoaded = true,
                    isReadOnly = settlement?.mayBeChangedIn(ledger.group) == false,
                    addedBy = ledger.group.members.find { it.id == settlement?.createdBy },
                    members = ledger.group.members.filter { it.isActive || it.id == from || it.id == to },
                    fromId = from,
                    toId = to,
                    amount = paise?.let(::amountForEditing).orEmpty(),
                    date = settlement?.date ?: state.date,
                    accountId = usedAccount ?: usualAccount,
                    allAccounts = accounts,
                )
            }
            launch { personal.accounts.collect { latest -> mutableState.update { it.copy(allAccounts = latest) } } }
        }
    }

    fun setFrom(id: String) = mutableState.update { it.copy(fromId = id, toId = it.toId.takeIf { to -> to != id }) }
    fun setTo(id: String) = mutableState.update { it.copy(toId = id) }
    fun setAmount(amount: String) = mutableState.update { it.copy(amount = amount) }
    fun setDate(date: LocalDate) = mutableState.update { it.copy(date = date) }
    fun setAccount(id: String) = mutableState.update { it.copy(accountId = id) }

    fun save() {
        val state = mutableState.value
        if (state.isReadOnly) return
        val from = state.fromId
        val to = state.toId
        val paise = state.paise
        if (from == null || to == null || paise == null || state.needsAccount && state.accountId == null) {
            mutableState.update { it.copy(showProblems = true) }
            return
        }
        if (isSaving) return // a double tap must not add the payment twice
        isSaving = true
        viewModelScope.launch {
            groups.saveSettlement(
                Settlement(id, target.groupId, from, to, paise, state.date),
                accountId = state.accountId.takeIf { state.needsAccount },
            )
            mutableState.update { it.copy(outcome = SettlementState.Outcome.Saved) }
        }
    }

    fun delete() {
        if (mutableState.value.isReadOnly) return
        viewModelScope.launch {
            groups.deleteRecord(id)
            mutableState.update { it.copy(outcome = SettlementState.Outcome.Deleted(id)) }
        }
    }
}

@Composable
fun SettlementScreen(target: SettlementTarget, onClose: () -> Unit, onDeleted: (String) -> Unit, onAddAccount: () -> Unit) {
    val viewModel = koinViewModel<SettlementViewModel> { parametersOf(target) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.outcome) {
        when (val outcome = state.outcome) {
            null -> Unit
            SettlementState.Outcome.Saved -> onClose()
            is SettlementState.Outcome.Deleted -> {
                onClose()
                onDeleted(outcome.id)
            }
        }
    }

    EditorScaffold(
        title = stringResource(
            when {
                state.isNew -> R.string.settle_record
                state.isReadOnly -> R.string.settle_details
                else -> R.string.settle_edit
            },
        ),
        onClose = onClose,
        onSave = viewModel::save,
        deleteLabel = if (state.isNew || state.isReadOnly) null else stringResource(R.string.settle_delete),
        onDelete = viewModel::delete,
        canSave = !state.isReadOnly,
    ) {
        when {
            !state.isLoaded -> Unit
            state.isReadOnly -> SettlementDetails(state)
            else -> {
                state.addedBy?.let { AddedBy(it) }
                SettlementForm(state, viewModel, onAddAccount)
            }
        }
    }
}

@Composable
private fun SettlementDetails(state: SettlementState) {
    fun member(id: String?) = state.members.find { it.id == id }
    Text(stringResource(R.string.settle_not_yours), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(
        stringResource(R.string.settled, memberName(member(state.fromId)), memberName(member(state.toId))),
        style = MaterialTheme.typography.titleLarge,
    )
    AmountText(state.paise ?: 0, style = MaterialTheme.typography.titleLarge)
    Text(dayLabel(state.date))
    state.addedBy?.let { AddedBy(it) }
}

@Composable
private fun SettlementForm(state: SettlementState, viewModel: SettlementViewModel, onAddAccount: () -> Unit) {
    val missing = stringResource(R.string.person_missing)
    AmountField(
        value = state.amount,
        onChange = viewModel::setAmount,
        label = stringResource(R.string.settle_amount),
        problem = stringResource(R.string.amount_missing).takeIf { state.showProblems && state.paise == null },
    )
    ChipGroup(stringResource(R.string.settle_from), missing.takeIf { state.showProblems && state.fromId == null }) {
        for (member in state.members) ChoiceChip(memberName(member), member.id == state.fromId, { viewModel.setFrom(member.id) })
    }
    ChipGroup(stringResource(R.string.settle_to), missing.takeIf { state.showProblems && state.toId == null }) {
        for (member in state.members.filter { it.id != state.fromId }) {
            ChoiceChip(memberName(member), member.id == state.toId, { viewModel.setTo(member.id) })
        }
    }
    if (state.needsAccount) {
        AccountChoices(
            type = if (state.isReceiving) EntryType.Income else EntryType.Expense,
            accounts = state.accounts,
            accountId = state.accountId,
            toAccountId = null,
            showProblems = state.showProblems,
            onSelect = viewModel::setAccount,
            onSelectTo = {},
            onAdd = onAddAccount,
        )
    }
    DateChoices(state.date, viewModel::setDate)
    Text(stringResource(R.string.settle_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
}
