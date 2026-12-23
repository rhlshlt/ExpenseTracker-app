package io.github.rhlshlt.expensetracker.personal

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.LoansRepository
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.Loan
import io.github.rhlshlt.expensetracker.domain.LoanReturn
import io.github.rhlshlt.expensetracker.domain.LoanSide
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.ui.AmountText
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

class LoanState(val loan: Loan, val accounts: List<Account>)

class LoanViewModel(
    private val loanId: String,
    private val loans: LoansRepository,
    personal: PersonalRepository,
    private val today: () -> LocalDate = LocalDate::now,
) : ViewModel() {

    /** Null while loading, and if the loan was deleted on another phone. */
    val state: StateFlow<LoanState?> = combine(loans.loans, personal.accounts) { all, accounts ->
        all.find { it.id == loanId }?.let { LoanState(it, accounts) }
    }.stateIn(viewModelScope, whileVisible, null)

    fun closeWithoutPaying() {
        val loan = state.value?.loan?.takeIf { it.isOpen } ?: return
        viewModelScope.launch {
            loans.saveReturn(loan.id, LoanReturn(UUID.randomUUID().toString(), loan.leftPaise, today(), isWrittenOff = true))
        }
    }

    fun openAgain() {
        val closed = state.value?.loan?.returns.orEmpty().filter { it.isWrittenOff }
        viewModelScope.launch { for (item in closed) loans.delete(item.id) }
    }
}

@Composable
fun LoanScreen(
    loanId: String,
    onClose: () -> Unit,
    onEdit: () -> Unit,
    /** Null for a new one. */
    onOpenReturn: (String?) -> Unit,
) {
    val viewModel = koinViewModel<LoanViewModel> { parametersOf(loanId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var isClosing by rememberSaveable { mutableStateOf(false) }

    val loan = state?.loan
    ListScaffold(loan?.let { loanTitle(it) }.orEmpty(), onClose) {
        val loaded = state ?: return@ListScaffold
        LoanSummary(loaded.loan)
        if (loaded.loan.isOpen) {
            Button(onClick = { onOpenReturn(null) }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                Text(stringResource(R.string.loan_return_add))
            }
            OutlinedButton(onClick = { isClosing = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.loan_close))
            }
        } else if (loaded.loan.isWrittenOff) {
            OutlinedButton(onClick = viewModel::openAgain, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                Text(stringResource(R.string.loan_open_again))
            }
        }
        TextButton(onClick = onEdit, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.loan_edit)) }
        LoanHistory(loaded, onOpenReturn)
    }
    if (isClosing && loan != null) {
        CloseLoanDialog(loan, viewModel::closeWithoutPaying, onDismiss = { isClosing = false })
    }
}

@Composable
private fun LoanSummary(loan: Loan) = SectionCard(title = null) {
    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (loan.isOpen) {
            val label = if (loan.side == LoanSide.Borrowed) R.string.loan_still_owe else R.string.loan_still_get
            Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
            AmountText(loan.leftPaise, style = MaterialTheme.typography.displaySmall)
        } else {
            Text(loanStatus(loan), style = MaterialTheme.typography.headlineSmall)
        }
        LinearProgressIndicator(
            progress = { (loan.returnedPaise.toFloat() / loan.paise).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
        )
        Text(returnedText(loan), style = MaterialTheme.typography.bodyMedium)
        if (loan.isOpen) {
            val colors = MaterialTheme.colorScheme
            Text(
                text = loanStatus(loan),
                color = if (loan.isOverdue(LocalDate.now())) colors.error else colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (loan.note.isNotEmpty()) Text(loan.note, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Newest first, down to the day the money was borrowed or lent. */
@Composable
private fun LoanHistory(state: LoanState, onOpenReturn: (String?) -> Unit) {
    val loan = state.loan
    fun accountName(id: String?) = state.accounts.find { it.id == id }?.name
    Text(
        text = stringResource(R.string.loan_history),
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.titleSmall,
    )
    for (item in loan.returns.asReversed()) {
        val isWrittenOff = item.isWrittenOff
        HistoryRow(
            title = stringResource(if (isWrittenOff) R.string.loan_closed else R.string.loan_returned),
            date = item.date,
            account = accountName(item.accountId),
            paise = item.paise,
            onClick = { onOpenReturn(item.id) }.takeIf { !isWrittenOff },
        )
    }
    HistoryRow(
        title = stringResource(if (loan.side == LoanSide.Borrowed) R.string.loan_borrowed else R.string.loan_lent),
        date = loan.date,
        account = accountName(loan.accountId),
        paise = loan.paise,
        onClick = null,
    )
}

@Composable
private fun HistoryRow(title: String, date: LocalDate, account: String?, paise: Long, onClick: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .heightIn(min = 56.dp)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = listOfNotNull(dayLabel(date), account).joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        AmountText(paise, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Says what it does to spending or income, because that is the only case where a loan counts. */
@Composable
private fun CloseLoanDialog(loan: Loan, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val message = if (loan.side == LoanSide.Borrowed) R.string.loan_close_borrowed else R.string.loan_close_lent
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.loan_close_title)) },
        text = { Text(stringResource(message, formatRupees(loan.leftPaise))) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
            ) { Text(stringResource(R.string.loan_close_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
