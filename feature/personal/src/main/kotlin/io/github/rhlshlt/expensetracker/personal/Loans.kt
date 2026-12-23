package io.github.rhlshlt.expensetracker.personal

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.LoansRepository
import io.github.rhlshlt.expensetracker.domain.Loan
import io.github.rhlshlt.expensetracker.domain.LoanSide
import io.github.rhlshlt.expensetracker.domain.LoanTotals
import io.github.rhlshlt.expensetracker.domain.byDueDate
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.domain.totals
import io.github.rhlshlt.expensetracker.ui.AmountText
import io.github.rhlshlt.expensetracker.ui.EmptyState
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import org.koin.compose.viewmodel.koinViewModel
import io.github.rhlshlt.expensetracker.ui.R as UiR

class LoansViewModel(repository: LoansRepository) : ViewModel() {
    /** Null until the first data arrives. */
    val loans: StateFlow<List<Loan>?> = repository.loans.stateIn(viewModelScope, whileVisible, null)
}

/** Everything borrowed and lent. What is still open comes first. */
@Composable
fun LoansScreen(
    onClose: () -> Unit,
    onOpen: (String) -> Unit,
    onAdd: () -> Unit,
    viewModel: LoansViewModel = koinViewModel(),
) {
    val state by viewModel.loans.collectAsStateWithLifecycle()

    ListScaffold(stringResource(R.string.loans), onClose) {
        val loans = state ?: return@ListScaffold
        if (loans.isEmpty()) {
            EmptyState(
                icon = UiR.drawable.ic_transfer,
                title = stringResource(R.string.loans_empty_title),
                message = stringResource(R.string.loans_empty_message),
            )
        } else {
            LoanTotalCards(loans.totals())
        }
        val (open, settled) = loans.partition { it.isOpen }
        val (borrowed, lent) = open.byDueDate().partition { it.side == LoanSide.Borrowed }
        LoanSection(stringResource(R.string.loans_you_owe), borrowed, onOpen)
        LoanSection(stringResource(R.string.loans_you_get), lent, onOpen)
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
            Text(stringResource(R.string.loan_add))
        }
        LoanSection(stringResource(R.string.loans_settled), settled, onOpen)
    }
}

@Composable
private fun LoanTotalCards(totals: LoanTotals) {
    val items = listOf(R.string.loans_you_owe to totals.owePaise, R.string.loans_you_get to totals.getPaise)

    @Composable
    fun Item(item: Pair<Int, Long>, modifier: Modifier) = OutlinedCard(modifier, colors = sectionCardColors()) {
        Column(Modifier.padding(16.dp).semantics(mergeDescendants = true) {}) {
            Text(stringResource(item.first), style = MaterialTheme.typography.bodyMedium)
            AmountText(item.second, style = MaterialTheme.typography.titleLarge)
        }
    }
    if (LocalDensity.current.fontScale > LARGE_TEXT) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { for (item in items) Item(item, Modifier.fillMaxWidth()) }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { for (item in items) Item(item, Modifier.weight(1f)) }
    }
}

@Composable
private fun LoanSection(title: String, loans: List<Loan>, onOpen: (String) -> Unit) {
    if (loans.isEmpty()) return
    Text(
        text = title,
        modifier = Modifier.padding(top = 20.dp, bottom = 4.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.titleSmall,
    )
    for (loan in loans) LoanRow(loan, onClick = { onOpen(loan.id) })
}

@Composable
private fun LoanRow(loan: Loan, onClick: () -> Unit) {
    val isOverdue = loan.isOverdue(LocalDate.now())
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIcon(
            icon = if (loan.side == LoanSide.Borrowed) UiR.drawable.ic_money_in else UiR.drawable.ic_money_out,
            color = MaterialTheme.colorScheme.outline,
        )
        Column(Modifier.weight(1f)) {
            Text(loan.person, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = loanStatus(loan),
                color = if (isOverdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (loan.isOpen && loan.returnedPaise > 0) {
                Text(
                    text = returnedText(loan),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        AmountText(if (loan.isOpen) loan.leftPaise else loan.paise, style = MaterialTheme.typography.bodyLarge)
    }
}

/** When the money is due, or how it ended. */
@Composable
internal fun loanStatus(loan: Loan): String {
    val due = loan.dueOn
    return when {
        loan.isWrittenOff && !loan.isOpen -> stringResource(R.string.loan_closed)
        !loan.isOpen -> stringResource(R.string.loan_all_returned)
        due == null -> stringResource(R.string.loan_no_time)
        loan.isOverdue(LocalDate.now()) -> stringResource(R.string.loan_was_due, shortDate(due))
        else -> stringResource(R.string.loan_due, shortDate(due))
    }
}

@Composable
internal fun returnedText(loan: Loan): String =
    stringResource(R.string.loan_returned_of, formatRupees(loan.returnedPaise), formatRupees(loan.paise))

@Composable
internal fun loanTitle(loan: Loan): String =
    stringResource(if (loan.side == LoanSide.Borrowed) R.string.loan_borrowed_from else R.string.loan_lent_to, loan.person)

/** Always a date, because "by Tomorrow" would read strangely inside a sentence. */
@Composable
internal fun shortDate(date: LocalDate, today: LocalDate = LocalDate.now()): String {
    val locale = LocalConfiguration.current.locales[0]
    val parts = if (date.year == today.year) "dMMM" else "dMMMyyyy"
    return date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, parts), locale))
}
