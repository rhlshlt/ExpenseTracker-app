package io.github.rhlshlt.expensetracker.personal

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.PdfReport
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.ReportLabels
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.ExportPeriod
import io.github.rhlshlt.expensetracker.domain.ExportRow
import io.github.rhlshlt.expensetracker.domain.GroupPartKind
import io.github.rhlshlt.expensetracker.domain.exportCsv
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.viewmodel.koinViewModel

data class ExportState(
    val period: ExportPeriod = ExportPeriod.ThisMonth,
    val isWorking: Boolean = false,
    /** Null until something was exported. */
    val isSaved: Boolean? = null,
)

class ExportViewModel(repository: PersonalRepository, private val today: LocalDate = LocalDate.now()) : ViewModel() {

    private val mutableState = MutableStateFlow(ExportState())
    val state: StateFlow<ExportState> = mutableState.asStateFlow()

    /** Null while loading. */
    val items: StateFlow<List<EntryItem>?> =
        combine(repository.entries, repository.accounts, repository.categories, mutableState) { entries, accounts, categories, state ->
            entries.filter { state.period.includes(it.date, today) && !it.isOnlyForOthers() }.toItems(accounts, categories)
        }.stateIn(viewModelScope, whileVisible, null)

    fun choose(period: ExportPeriod) = mutableState.update { it.copy(period = period, isSaved = null) }

    fun save(open: () -> OutputStream?, write: (OutputStream) -> Unit) {
        if (mutableState.value.isWorking) return
        mutableState.update { it.copy(isWorking = true, isSaved = null) }
        viewModelScope.launch {
            val isSaved = withContext(Dispatchers.IO) {
                try {
                    open()?.use(write) != null
                } catch (_: IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            }
            mutableState.update { it.copy(isWorking = false, isSaved = isSaved) }
        }
    }
}

@Composable
fun ExportScreen(onClose: () -> Unit, viewModel: ExportViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val items by viewModel.items.collectAsStateWithLifecycle()
    val rows = items.orEmpty().map { exportRow(it) }
    val headers = csvHeaders()
    val labels = reportLabels(stringResource(state.period.label))
    val files = LocalContext.current.contentResolver

    val createCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            viewModel.save({ files.openOutputStream(uri, "wt") }) { it.write(exportCsv(rows, headers).toByteArray()) }
        }
    }
    val createPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) viewModel.save({ files.openOutputStream(uri, "wt") }) { PdfReport(rows, labels).write(it) }
    }
    val name = "expenses-${state.period.fileName}-${LocalDate.now()}"
    val canSave = rows.isNotEmpty() && !state.isWorking

    ListScaffold(stringResource(R.string.export), onClose) {
        ChipGroup(stringResource(R.string.export_period)) {
            for (period in ExportPeriod.entries) {
                ChoiceChip(stringResource(period.label), period == state.period, { viewModel.choose(period) })
            }
        }
        if (items != null) {
            Text(
                text = pluralStringResource(R.plurals.filter_results, rows.size, rows.size),
                modifier = Modifier.padding(vertical = 12.dp),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Button({ createPdf.launch("$name.pdf") }, Modifier.fillMaxWidth(), enabled = canSave) {
            Text(stringResource(R.string.export_pdf))
        }
        Text(stringResource(R.string.export_pdf_details), color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton({ createCsv.launch("$name.csv") }, Modifier.fillMaxWidth().padding(top = 16.dp), enabled = canSave) {
            Text(stringResource(R.string.export_csv))
        }
        Text(stringResource(R.string.export_csv_details), color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.isSaved?.let { isSaved ->
            Text(
                text = stringResource(if (isSaved) R.string.export_saved else R.string.export_failed),
                modifier = Modifier
                    .padding(top = 16.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                color = if (isSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Text(
            text = stringResource(R.string.export_warning),
            modifier = Modifier.padding(vertical = 16.dp),
            style = MaterialTheme.typography.titleSmall,
        )
    }
}

/** Paid for a group without having a share of it, so it is neither spending nor settled yet. */
private fun Entry.isOnlyForOthers() = group?.kind == GroupPartKind.Expense && spendingPaise == 0L

@Composable
private fun exportRow(item: EntryItem) = ExportRow(
    // The name alone would not say who owes whom.
    entry = loanEntryTitle(item.entry)?.let { item.entry.copy(description = it) } ?: item.entry,
    type = stringResource(item.entry.shownType.label),
    category = item.category?.takeIf { item.entry.type != EntryType.Transfer }?.let { categoryName(it) }.orEmpty(),
    account = item.account?.name.orEmpty(),
    toAccount = item.toAccount?.name.orEmpty(),
)

@Composable
private fun csvHeaders() = listOf(
    R.string.export_date,
    R.string.export_type,
    R.string.export_amount,
    R.string.category,
    R.string.export_account,
    R.string.export_to_account,
    R.string.export_description,
    R.string.export_tags,
).map { stringResource(it) }

@Composable
private fun reportLabels(period: String) = ReportLabels(
    title = stringResource(R.string.export_title),
    period = period,
    spent = stringResource(R.string.filter_spent),
    income = stringResource(R.string.entry_type_income),
    date = stringResource(R.string.export_date),
    details = stringResource(R.string.export_description),
    account = stringResource(R.string.export_account),
    amount = stringResource(R.string.export_amount),
)

private val ExportPeriod.label: Int
    get() = when (this) {
        ExportPeriod.ThisMonth -> R.string.filter_this_month
        ExportPeriod.LastMonth -> R.string.filter_last_month
        ExportPeriod.ThisYear -> R.string.filter_this_year
        ExportPeriod.Everything -> R.string.export_everything
    }

private val ExportPeriod.fileName: String
    get() = when (this) {
        ExportPeriod.ThisMonth -> "this-month"
        ExportPeriod.LastMonth -> "last-month"
        ExportPeriod.ThisYear -> "this-year"
        ExportPeriod.Everything -> "all"
    }
