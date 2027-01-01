package io.github.rhlshlt.expensetracker.personal

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.LoansRepository
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.Loan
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
import io.github.rhlshlt.expensetracker.ui.R as UiR

enum class DueChoice { None, Week, Month, Date }

data class LoanEditorState(
    val isLoaded: Boolean = false,
    val isNew: Boolean = true,
    val side: LoanSide = LoanSide.Borrowed,
    val amount: String = "",
    val person: String = "",
    val date: LocalDate,
    /** Null: no balance changes. */
    val accountId: String? = null,
    val due: DueChoice = DueChoice.None,
    val pickedDue: LocalDate? = null,
    val note: String = "",
    /** What already came back, or was closed. The amount cannot be less. */
    val settledPaise: Long = 0,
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
    val isAmountTooLow: Boolean get() = (amountPaise ?: Long.MAX_VALUE) < settledPaise
    val dueOn: LocalDate?
        get() = when (due) {
            DueChoice.None -> null
            DueChoice.Week -> date.plusWeeks(1)
            DueChoice.Month -> date.plusMonths(1)
            DueChoice.Date -> pickedDue
        }
    val hasTyped: Boolean get() = amount.isNotBlank() || person.isNotBlank() || note.isNotBlank()
}

class LoanEditorViewModel(
    private val loanId: String?,
    private val loans: LoansRepository,
    personal: PersonalRepository,
    private val usedMessages: UsedMessages,
    private val draft: EntryDraft? = null,
    today: LocalDate = LocalDate.now(),
) : ViewModel() {

    private val mutableState = MutableStateFlow(LoanEditorState(isNew = loanId == null, date = today))
    val state: StateFlow<LoanEditorState> = mutableState.asStateFlow()
    private var isSaving = false

    init {
        viewModelScope.launch {
            val accounts = personal.accounts.first()
            val loan = loanId?.let { id -> loans.loans.first().find { it.id == id } }
            mutableState.update { state ->
                val loaded = state.copy(isLoaded = true, allAccounts = accounts)
                if (loan == null) {
                    loaded.copy(
                        accountId = accounts.firstOrNull { !it.isArchived }?.id,
                        amount = draft?.amount.orEmpty(),
                        note = draft?.title.orEmpty(),
                    ).let { if (draft?.payment == null) it else it.with(draft.payment) }
                } else {
                    loaded.copy(
                        side = loan.side,
                        amount = amountForEditing(loan.paise),
                        person = loan.person,
                        date = loan.date,
                        accountId = loan.accountId,
                        due = if (loan.dueOn == null) DueChoice.None else DueChoice.Date,
                        pickedDue = loan.dueOn,
                        note = loan.note,
                        settledPaise = loan.returns.sumOf { it.paise },
                    )
                }
            }
        }
    }

    /** Money that went out was lent, money that came in was borrowed. */
    private fun LoanEditorState.with(payment: MessagePayment) = copy(
        side = if (payment.type == EntryType.Expense) LoanSide.Lent else LoanSide.Borrowed,
        date = payment.date,
        accountId = payment.accountId,
    )

    fun change(update: (LoanEditorState) -> LoanEditorState) = mutableState.update(update)

    fun save() {
        val state = mutableState.value
        val amount = state.amountPaise
        if (!state.isLoaded) return
        if (amount == null || state.isAmountTooLow || state.person.isBlank()) {
            mutableState.update { it.copy(showProblems = true) }
            return
        }
        if (isSaving) return
        isSaving = true
        val loan = Loan(
            id = loanId ?: UUID.randomUUID().toString(),
            side = state.side,
            person = state.person.trim(),
            paise = amount,
            date = state.date,
            accountId = state.accountId,
            dueOn = state.dueOn,
            note = state.note.trim(),
        )
        viewModelScope.launch {
            loans.saveLoan(loan)
            draft?.payment?.let { usedMessages.add(it.messageId, loan.id) }
            mutableState.update { it.copy(outcome = LoanEditorState.Outcome.Saved) }
        }
    }

    fun delete() {
        val id = loanId ?: return
        viewModelScope.launch {
            loans.delete(id)
            mutableState.update { it.copy(outcome = LoanEditorState.Outcome.Deleted(id)) }
        }
    }
}

@Composable
fun LoanEditorScreen(
    loanId: String?,
    onClose: () -> Unit,
    onDeleted: (String) -> Unit,
    draft: EntryDraft? = null,
    /** For a new one: the user chose Personal, which is null, or a group instead. */
    onMoveTo: (place: String?, draft: EntryDraft) -> Unit = { _, _ -> },
) {
    val viewModel = koinViewModel<LoanEditorViewModel> {
        when {
            loanId != null -> parametersOf(loanId)
            draft != null -> parametersOf(draft)
            else -> parametersOf()
        }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var isConfirmingRemoval by rememberSaveable { mutableStateOf(false) }
    // Asked only when a reminder is really wanted. Without it everything works except the reminder.
    val askToNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    LaunchedEffect(state.outcome) {
        when (val outcome = state.outcome) {
            null -> Unit
            LoanEditorState.Outcome.Saved -> {
                if (state.dueOn != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                onClose()
            }
            is LoanEditorState.Outcome.Deleted -> {
                onClose()
                onDeleted(outcome.id)
            }
        }
    }

    EditorScaffold(
        title = stringResource(if (state.isNew) R.string.loan_new else R.string.loan_edit),
        onClose = onClose,
        onSave = viewModel::save,
        deleteLabel = if (state.isNew) null else stringResource(R.string.remove),
        onDelete = { isConfirmingRemoval = true },
    ) {
        if (state.isLoaded) {
            LoanForm(state, viewModel) {
                if (state.isNew) {
                    val payment = draft?.payment?.copy(
                        type = if (state.side == LoanSide.Lent) EntryType.Expense else EntryType.Income,
                        date = state.date,
                        accountId = state.accountId,
                    )
                    DestinationPicker(
                        selected = LOANS,
                        hasTyped = state.hasTyped,
                        kept = stringResource(R.string.loan_kept),
                        offersGroups = payment.fitsGroups,
                        onMove = { place -> onMoveTo(place, EntryDraft(state.amount, state.note, payment)) },
                    )
                }
            }
        }
    }
    if (isConfirmingRemoval) {
        RemoveDialog(
            name = stringResource(R.string.loan_with, state.person),
            message = stringResource(R.string.loan_remove_message),
            onRemove = viewModel::delete,
            onDismiss = { isConfirmingRemoval = false },
        )
    }
}

@Composable
private fun LoanForm(state: LoanEditorState, viewModel: LoanEditorViewModel, destination: @Composable () -> Unit) {
    val isBorrowed = state.side == LoanSide.Borrowed
    val amountFocus = remember { FocusRequester() }
    var hasFocusedAmount by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // The number pad opens by itself for a new one, but not again after rotating the phone.
        if (state.isNew && !hasFocusedAmount) amountFocus.requestFocus()
        hasFocusedAmount = true
    }

    // Changing this after money came back would turn the returns around as well.
    if (state.settledPaise == 0L) {
        ChipGroup(stringResource(R.string.entry_kind)) {
            ChoiceChip(
                text = stringResource(R.string.loan_i_borrowed),
                selected = isBorrowed,
                onClick = { viewModel.change { it.copy(side = LoanSide.Borrowed) } },
                icon = UiR.drawable.ic_money_in,
            )
            ChoiceChip(
                text = stringResource(R.string.loan_i_lent),
                selected = !isBorrowed,
                onClick = { viewModel.change { it.copy(side = LoanSide.Lent) } },
                icon = UiR.drawable.ic_money_out,
            )
        }
    }
    DateChoices(state.date, onChange = { date -> viewModel.change { it.copy(date = date) } })

    AmountField(
        value = state.amount,
        onChange = { text -> viewModel.change { it.copy(amount = text) } },
        label = stringResource(R.string.amount),
        modifier = Modifier.focusRequester(amountFocus),
        problem = when {
            !state.showProblems -> null
            state.amountPaise == null -> stringResource(R.string.amount_missing)
            state.isAmountTooLow -> stringResource(R.string.loan_amount_low, formatRupees(state.settledPaise))
            else -> null
        },
    )
    destination()

    val nameProblem = stringResource(R.string.name_missing).takeIf { state.showProblems && state.person.isBlank() }
    OutlinedTextField(
        value = state.person,
        onValueChange = { text -> viewModel.change { it.copy(person = text.take(MAX_PERSON)) } },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(if (isBorrowed) R.string.loan_from_whom else R.string.loan_to_whom)) },
        supportingText = nameProblem?.let { { Text(it) } },
        isError = nameProblem != null,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        singleLine = true,
    )
    LoanAccountChoices(
        label = stringResource(if (isBorrowed) R.string.account_received_in else R.string.account_paid_from),
        accounts = state.accounts,
        accountId = state.accountId,
        onSelect = { id -> viewModel.change { it.copy(accountId = id) } },
    )
    DueChoices(state, viewModel::change)
    OutlinedTextField(
        value = state.note,
        onValueChange = { text -> viewModel.change { it.copy(note = text.take(MAX_NOTE)) } },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.loan_note)) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        singleLine = true,
    )
}

/** The accounts, and a choice for money that never went through one of them. */
@Composable
internal fun LoanAccountChoices(label: String, accounts: List<Account>, accountId: String?, onSelect: (String?) -> Unit) {
    ChipGroup(label) {
        for (account in accounts) {
            ChoiceChip(account.name, account.id == accountId, { onSelect(account.id) }, account.type.icon)
        }
        ChoiceChip(stringResource(R.string.loan_no_account), accountId == null, { onSelect(null) })
    }
}

@Composable
private fun DueChoices(state: LoanEditorState, onChange: ((LoanEditorState) -> LoanEditorState) -> Unit) {
    var isPicking by rememberSaveable { mutableStateOf(false) }
    fun choose(due: DueChoice) = onChange { it.copy(due = due) }

    ChipGroup(stringResource(R.string.loan_return_by)) {
        ChoiceChip(stringResource(R.string.loan_no_time), state.due == DueChoice.None, { choose(DueChoice.None) })
        ChoiceChip(stringResource(R.string.loan_week), state.due == DueChoice.Week, { choose(DueChoice.Week) })
        ChoiceChip(stringResource(R.string.loan_month), state.due == DueChoice.Month, { choose(DueChoice.Month) })
        val picked = state.pickedDue?.takeIf { state.due == DueChoice.Date }
        ChoiceChip(
            text = picked?.let { shortDate(it) } ?: stringResource(R.string.loan_pick_date),
            selected = picked != null,
            onClick = { isPicking = true },
            icon = UiR.drawable.ic_calendar,
        )
    }
    state.dueOn?.let {
        Text(
            text = stringResource(R.string.loan_reminder_hint, shortDate(it)),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (isPicking) {
        DateDialog(
            date = state.dueOn ?: maxOf(state.date, LocalDate.now()),
            onPick = { date -> onChange { it.copy(due = DueChoice.Date, pickedDue = date) } },
            onDismiss = { isPicking = false },
            earliest = state.date,
        )
    }
}

private const val MAX_PERSON = 60
private const val MAX_NOTE = 200
