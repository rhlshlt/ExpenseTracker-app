package io.github.rhlshlt.expensetracker.personal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.LoansRepository
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.LoanReturn
import io.github.rhlshlt.expensetracker.domain.LoanSide
import io.github.rhlshlt.expensetracker.domain.amountForEditing
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.domain.parseRupees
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

/** [returnId] is null when adding. */
data class LoanReturnTarget(val loanId: String, val returnId: String? = null)

data class LoanReturnState(
    val isLoaded: Boolean = false,
    val isNew: Boolean = true,
    val side: LoanSide = LoanSide.Borrowed,
    val amount: String = "",
    /** What is still open, without this return. */
    val mostPaise: Long = 0,
    val date: LocalDate,
    /** Null: no balance changes. */
    val accountId: String? = null,
    val allAccounts: List<Account> = emptyList(),
    val showProblems: Boolean = false,
    val outcome: Outcome? = null,
) {
    sealed interface Outcome {
        data object Saved : Outcome
        data class Deleted(val id: String) : Outcome
    }

    val accounts: List<Account> get() = allAccounts.filter { !it.isArchived || it.id == accountId }
    val amountPaise: Long? get() = parseRupees(amount)?.takeIf { it > 0 }
    val isTooMuch: Boolean get() = (amountPaise ?: 0) > mostPaise
}

class LoanReturnViewModel(
    private val target: LoanReturnTarget,
    private val loans: LoansRepository,
    personal: PersonalRepository,
    today: LocalDate = LocalDate.now(),
) : ViewModel() {

    private val mutableState = MutableStateFlow(LoanReturnState(isNew = target.returnId == null, date = today))
    val state: StateFlow<LoanReturnState> = mutableState.asStateFlow()
    private var isSaving = false

    init {
        viewModelScope.launch {
            val accounts = personal.accounts.first()
            val loan = loans.loans.first().find { it.id == target.loanId } ?: return@launch
            val existing = loan.returns.find { it.id == target.returnId }
            val usable = accounts.filter { !it.isArchived }.map { it.id }
            // Most often it goes back the way it came.
            val usualAccount = loan.accountId?.let { id -> id.takeIf { it in usable } ?: usable.firstOrNull() }
            val most = loan.mostFor(target.returnId)
            mutableState.update {
                it.copy(
                    isLoaded = true,
                    side = loan.side,
                    amount = amountForEditing(existing?.paise ?: most),
                    mostPaise = most,
                    date = existing?.date ?: it.date,
                    accountId = if (existing == null) usualAccount else existing.accountId,
                    allAccounts = accounts,
                )
            }
        }
    }

    fun change(update: (LoanReturnState) -> LoanReturnState) = mutableState.update(update)

    fun save() {
        val state = mutableState.value
        val amount = state.amountPaise
        if (!state.isLoaded) return
        if (amount == null || state.isTooMuch) {
            mutableState.update { it.copy(showProblems = true) }
            return
        }
        if (isSaving) return
        isSaving = true
        val item = LoanReturn(target.returnId ?: UUID.randomUUID().toString(), amount, state.date, state.accountId)
        viewModelScope.launch {
            loans.saveReturn(target.loanId, item)
            mutableState.update { it.copy(outcome = LoanReturnState.Outcome.Saved) }
        }
    }

    fun delete() {
        val id = target.returnId ?: return
        viewModelScope.launch {
            loans.delete(id)
            mutableState.update { it.copy(outcome = LoanReturnState.Outcome.Deleted(id)) }
        }
    }
}

/** Starts with everything that is left. A smaller amount is a part payment. */
@Composable
fun LoanReturnScreen(target: LoanReturnTarget, onClose: () -> Unit, onDeleted: (String) -> Unit) {
    val viewModel = koinViewModel<LoanReturnViewModel> { parametersOf(target) }
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.outcome) {
        when (val outcome = state.outcome) {
            null -> Unit
            LoanReturnState.Outcome.Saved -> onClose()
            is LoanReturnState.Outcome.Deleted -> {
                onClose()
                onDeleted(outcome.id)
            }
        }
    }

    EditorScaffold(
        title = stringResource(if (state.isNew) R.string.loan_return_add else R.string.loan_return_edit),
        onClose = onClose,
        onSave = viewModel::save,
        deleteLabel = if (state.isNew) null else stringResource(R.string.loan_return_remove),
        onDelete = viewModel::delete,
    ) {
        if (state.isLoaded) {
            AmountField(
                value = state.amount,
                onChange = { text -> viewModel.change { it.copy(amount = text) } },
                label = stringResource(R.string.amount),
                problem = when {
                    !state.showProblems -> null
                    state.amountPaise == null -> stringResource(R.string.amount_missing)
                    state.isTooMuch -> stringResource(R.string.loan_amount_high, formatRupees(state.mostPaise))
                    else -> null
                },
            )
            DateChoices(state.date, onChange = { date -> viewModel.change { it.copy(date = date) } })
            LoanAccountChoices(
                label = stringResource(
                    if (state.side == LoanSide.Borrowed) R.string.account_paid_from else R.string.account_received_in,
                ),
                accounts = state.accounts,
                accountId = state.accountId,
                onSelect = { id -> viewModel.change { it.copy(accountId = id) } },
            )
        }
    }
}
