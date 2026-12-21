package io.github.rhlshlt.expensetracker.personal

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.AccountType
import io.github.rhlshlt.expensetracker.domain.amountForEditing
import io.github.rhlshlt.expensetracker.domain.parseRupees
import java.util.UUID
import kotlin.math.absoluteValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

data class AccountEditorState(
    val isLoaded: Boolean = false,
    val isNew: Boolean = true,
    val name: String = "",
    val type: AccountType = AccountType.Bank,
    /** Always positive here. For a credit card it is the amount owed. */
    val startingAmount: String = "",
    val lastDigits: String = "",
    /** The last account cannot be removed, because every entry needs one. */
    val canRemove: Boolean = false,
    val showProblems: Boolean = false,
    val isDone: Boolean = false,
) {
    val isNameMissing: Boolean get() = name.isBlank()
}

class AccountEditorViewModel(
    private val accountId: String?,
    private val repository: PersonalRepository,
) : ViewModel() {

    private val mutableState = MutableStateFlow(AccountEditorState(isNew = accountId == null))
    val state: StateFlow<AccountEditorState> = mutableState.asStateFlow()
    private var isSaving = false

    init {
        viewModelScope.launch {
            val accounts = repository.accounts.first()
            val account = accounts.find { it.id == accountId }
            mutableState.update { state ->
                if (account == null) {
                    state.copy(isLoaded = true)
                } else {
                    state.copy(
                        isLoaded = true,
                        name = account.name,
                        type = account.type,
                        lastDigits = account.lastDigits.orEmpty(),
                        startingAmount = account.openingBalancePaise.takeIf { it != 0L }
                            ?.let { amountForEditing(it.absoluteValue) }.orEmpty(),
                        canRemove = accounts.count { !it.isArchived } > 1,
                    )
                }
            }
        }
    }

    fun setName(name: String) = mutableState.update { it.copy(name = name.take(MAX_NAME)) }

    fun setType(type: AccountType) = mutableState.update { it.copy(type = type) }

    fun setStartingAmount(amount: String) = mutableState.update { it.copy(startingAmount = amount) }

    fun setLastDigits(digits: String) = mutableState.update { state ->
        state.copy(lastDigits = digits.filter { it in '0'..'9' }.take(LAST_DIGITS))
    }

    fun save() {
        val state = mutableState.value
        if (state.isNameMissing) {
            mutableState.update { it.copy(showProblems = true) }
            return
        }
        if (isSaving) return
        isSaving = true
        val amount = parseRupees(state.startingAmount) ?: 0
        viewModelScope.launch {
            repository.saveAccount(
                Account(
                    id = accountId ?: UUID.randomUUID().toString(),
                    name = state.name.trim(),
                    type = state.type,
                    openingBalancePaise = if (state.type == AccountType.Credit) -amount else amount,
                    lastDigits = state.lastDigits.takeIf { it.isNotEmpty() && state.type != AccountType.Cash },
                ),
            )
            mutableState.update { it.copy(isDone = true) }
        }
    }

    fun remove() {
        val id = accountId ?: return
        viewModelScope.launch {
            repository.removeAccount(id)
            mutableState.update { it.copy(isDone = true) }
        }
    }

    private companion object {
        const val MAX_NAME = 40
        const val LAST_DIGITS = 4
    }
}

@Composable
fun AccountEditorScreen(accountId: String?, onClose: () -> Unit) {
    val viewModel = koinViewModel<AccountEditorViewModel> {
        if (accountId == null) parametersOf() else parametersOf(accountId)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var isConfirmingRemoval by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.isDone) { if (state.isDone) onClose() }

    EditorScaffold(
        title = stringResource(if (state.isNew) R.string.account_add else R.string.account_edit),
        onClose = onClose,
        onSave = viewModel::save,
        deleteLabel = if (state.canRemove) stringResource(R.string.account_remove) else null,
        onDelete = { isConfirmingRemoval = true },
    ) {
        if (state.isLoaded) AccountForm(state, viewModel)
    }

    if (isConfirmingRemoval) {
        RemoveDialog(state.name, stringResource(R.string.account_remove_message), viewModel::remove) { isConfirmingRemoval = false }
    }
}

@Composable
private fun AccountForm(state: AccountEditorState, viewModel: AccountEditorViewModel) {
    ChipGroup(stringResource(R.string.account_type)) {
        for (type in AccountType.entries) {
            ChoiceChip(stringResource(type.label), state.type == type, { viewModel.setType(type) }, type.icon)
        }
    }

    val nameProblem = stringResource(R.string.name_missing).takeIf { state.showProblems && state.isNameMissing }
    OutlinedTextField(
        value = state.name,
        onValueChange = viewModel::setName,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.name)) },
        supportingText = { Text(nameProblem ?: stringResource(R.string.account_name_hint)) },
        isError = nameProblem != null,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Words,
            imeAction = ImeAction.Next,
        ),
        singleLine = true,
    )

    AmountField(
        value = state.startingAmount,
        onChange = viewModel::setStartingAmount,
        label = stringResource(
            if (state.type == AccountType.Credit) R.string.account_starting_debt else R.string.account_starting_balance,
        ),
    )
    Text(
        text = stringResource(R.string.account_starting_hint),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )

    if (state.type != AccountType.Cash) {
        OutlinedTextField(
            value = state.lastDigits,
            onValueChange = viewModel::setLastDigits,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.account_digits)) },
            supportingText = { Text(stringResource(R.string.account_digits_hint)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            singleLine = true,
        )
    }
}
