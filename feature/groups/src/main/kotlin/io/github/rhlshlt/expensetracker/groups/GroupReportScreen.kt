package io.github.rhlshlt.expensetracker.groups

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.GroupsRepository
import io.github.rhlshlt.expensetracker.data.PdfReport
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.ReportLabels
import io.github.rhlshlt.expensetracker.data.ledgers
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.ExportRow
import io.github.rhlshlt.expensetracker.domain.Group
import io.github.rhlshlt.expensetracker.domain.GroupFilter
import io.github.rhlshlt.expensetracker.domain.GroupMode
import io.github.rhlshlt.expensetracker.domain.GroupReport
import io.github.rhlshlt.expensetracker.domain.SharedExpense
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.domain.groupCsv
import io.github.rhlshlt.expensetracker.personal.ChipGroup
import io.github.rhlshlt.expensetracker.personal.ChoiceChip
import io.github.rhlshlt.expensetracker.personal.DateChoice
import io.github.rhlshlt.expensetracker.personal.DateFilter
import io.github.rhlshlt.expensetracker.personal.categoryIcon
import io.github.rhlshlt.expensetracker.personal.categoryName
import io.github.rhlshlt.expensetracker.personal.dayLabel
import io.github.rhlshlt.expensetracker.ui.AmountText
import io.github.rhlshlt.expensetracker.ui.ChartColors
import io.github.rhlshlt.expensetracker.ui.ChartColumn
import io.github.rhlshlt.expensetracker.ui.ColumnChart
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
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
import org.koin.core.parameter.parametersOf

/** The filters of a group's report, as the user left them. */
data class GroupReportChoices(
    val dates: DateChoice = DateChoice.Any,
    val categoryId: String? = null,
    val addedBy: String? = null,
    val paidBy: String? = null,
    val partOf: String? = null,
) {
    fun toFilter(today: LocalDate): GroupFilter {
        val (from, to) = dates.range(today)
        return GroupFilter(from = from, to = to, categoryId = categoryId, addedBy = addedBy, paidBy = paidBy, partOf = partOf)
    }
}

data class GroupReportState(
    val group: Group,
    val report: GroupReport,
    val categories: Map<String, Category>,
    /** Categories the group used at all, to filter by. */
    val used: List<Category>,
)

/** The full amounts of a group's expenses, filtered, with totals by person and category. */
class GroupReportViewModel(
    groupId: String,
    groups: GroupsRepository,
    personal: PersonalRepository,
    private val today: () -> LocalDate = LocalDate::now,
) : ViewModel() {

    private val mutableChoices = MutableStateFlow(GroupReportChoices())
    val choices: StateFlow<GroupReportChoices> = mutableChoices.asStateFlow()

    /** Null while loading. */
    val state: StateFlow<GroupReportState?> = combine(groups.ledgers(), personal.categories, mutableChoices) { ledgers, categories, choices ->
        val ledger = ledgers.find { it.group.id == groupId } ?: return@combine null
        val filter = choices.toFilter(today())
        val byId = categories.associateBy { it.id }
        GroupReportState(
            group = ledger.group,
            report = GroupReport(ledger.expenses.filter { filter.matches(it) }.sortedByDescending { it.date }),
            categories = byId,
            used = ledger.expenses.map { it.categoryId }.distinct().mapNotNull { byId[it] },
        )
    }.stateIn(viewModelScope, whileVisible, null)

    /** True after saving, false if it could not be saved, null before. */
    val saved = MutableStateFlow<Boolean?>(null)

    fun change(update: (GroupReportChoices) -> GroupReportChoices) {
        saved.value = null
        mutableChoices.update(update)
    }

    fun save(open: () -> java.io.OutputStream?, write: (java.io.OutputStream) -> Unit) {
        viewModelScope.launch {
            saved.value = withContext(Dispatchers.IO) {
                try {
                    open()?.use(write) != null
                } catch (_: IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            }
        }
    }
}

@Composable
fun GroupReportScreen(groupId: String, onClose: () -> Unit) {
    val viewModel = koinViewModel<GroupReportViewModel> { parametersOf(groupId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val choices by viewModel.choices.collectAsStateWithLifecycle()
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    val loaded = state
    ListScaffold(stringResource(R.string.report_title, loaded?.group?.name.orEmpty()), onClose) {
        if (loaded == null) return@ListScaffold
        Column(Modifier.padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Filters(loaded, choices, viewModel)
            Totals(loaded, choices, viewModel)
            Trend(loaded)
            Highlights(loaded)
            ExportButtons(loaded, viewModel)
            saved?.let {
                Text(
                    stringResource(if (it) R.string.report_saved else R.string.report_not_saved),
                    color = if (it) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            Heading(stringResource(R.string.report_expenses))
            for (expense in loaded.report.expenses) ExpenseLine(expense, loaded)
        }
    }
}

@Composable
private fun Filters(state: GroupReportState, choices: GroupReportChoices, viewModel: GroupReportViewModel) {
    val members = state.group.members
    DateFilter(choices.dates) { dates -> viewModel.change { it.copy(dates = dates) } }
    MemberFilter(stringResource(R.string.report_added_by), members.filter { it.hasAccount || it.isMe }, choices.addedBy) { id ->
        viewModel.change { it.copy(addedBy = id) }
    }
    MemberFilter(stringResource(R.string.report_paid_by), members, choices.paidBy) { id -> viewModel.change { it.copy(paidBy = id) } }
    // In a group that only records spending, everyone's part is what they paid.
    if (state.group.mode == GroupMode.Split) {
        MemberFilter(stringResource(R.string.report_part_of), members, choices.partOf) { id -> viewModel.change { it.copy(partOf = id) } }
    }
    if (state.used.size > 1) {
        ChipGroup(stringResource(R.string.report_category)) {
            for (category in state.used) {
                val chosen = choices.categoryId == category.id
                ChoiceChip(categoryName(category), chosen, { viewModel.change { it.copy(categoryId = if (chosen) null else category.id) } }, categoryIcon(category.icon))
            }
        }
    }
}

@Composable
private fun MemberFilter(label: String, members: List<io.github.rhlshlt.expensetracker.domain.Member>, chosen: String?, onChoose: (String?) -> Unit) {
    if (members.size < 2) return
    ChipGroup(label) {
        for (member in members) {
            val isChosen = chosen == member.id
            ChoiceChip(memberName(member), isChosen, { onChoose(if (isChosen) null else member.id) })
        }
    }
}

@Composable
private fun Totals(state: GroupReportState, choices: GroupReportChoices, viewModel: GroupReportViewModel) {
    val report = state.report
    val isSplit = state.group.mode == GroupMode.Split
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.report_total, formatRupees(report.totalPaise)), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.report_count, report.expenses.size), color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider()
            for (member in state.group.members) {
                val paid = report.paid[member.id] ?: 0
                val share = report.shares[member.id] ?: 0
                if (paid == 0L && share == 0L) continue
                // Tapping someone shows only what they paid; tapping again shows everything.
                val isChosen = choices.paidBy == member.id
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClickLabel = stringResource(R.string.report_show_paid, memberName(member))) {
                            viewModel.change { it.copy(paidBy = if (isChosen) null else member.id) }
                        }
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(memberName(member), Modifier.weight(1f))
                    Text(
                        if (isSplit) {
                            stringResource(R.string.report_paid_share, formatRupees(paid), formatRupees(share))
                        } else {
                            stringResource(R.string.tracking_paid, formatRupees(paid))
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (report.byCategory.size > 1) {
                HorizontalDivider()
                for ((id, paise) in report.byCategory) {
                    val name = state.categories[id]?.let { categoryName(it) } ?: id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(onClickLabel = stringResource(R.string.report_show_category, name)) {
                                viewModel.change { it.copy(categoryId = if (choices.categoryId == id) null else id) }
                            }
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(name, Modifier.weight(1f))
                        AmountText(paise)
                    }
                }
            }
        }
    }
}

/** The last six months of what is shown, as columns. */
@Composable
private fun Trend(state: GroupReportState) {
    val report = state.report
    if (report.expenses.isEmpty()) return
    val months = report.byMonth(YearMonth.from(report.expenses.maxOf { it.date }))
    if (months.count { it.second > 0 } < 2) return
    var selected by remember(months) { mutableStateOf<Int?>(months.lastIndex) }
    val format = remember { DateTimeFormatter.ofPattern("LLL") }
    Heading(stringResource(R.string.report_by_month))
    ColumnChart(
        columns = months.map { (month, paise) -> ChartColumn(month.format(format), listOf(paise)) },
        colors = listOf(ChartColors.spending),
        selected = selected,
        onSelect = { selected = it },
        description = stringResource(R.string.report_by_month_description),
    )
    selected?.let { index ->
        val (month, paise) = months[index]
        Text(stringResource(R.string.report_month_total, month.format(DateTimeFormatter.ofPattern("LLLL yyyy")), formatRupees(paise)))
    }
}

/** The largest expenses, and who added the most. */
@Composable
private fun Highlights(state: GroupReportState) {
    val report = state.report
    if (report.expenses.size < 2) return
    Heading(stringResource(R.string.report_largest))
    for (expense in report.largest()) ExpenseLine(expense, state)
    val most = report.added.firstOrNull() ?: return
    val member = state.group.members.find { it.id == most.first } ?: return
    Text(
        stringResource(R.string.report_added_most, memberName(member), most.second),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ExportButtons(state: GroupReportState, viewModel: GroupReportViewModel) {
    val context = LocalContext.current
    val files = context.contentResolver
    val expenses = state.report.expenses
    val you = stringResource(R.string.you)
    fun name(id: String): String = state.group.members.find { it.id == id }?.let { if (it.isMe) you else it.name }.orEmpty()
    fun category(id: String) = state.categories[id]?.let { categoryName(context, it) } ?: id
    val headers = listOf(
        stringResource(R.string.report_csv_date),
        stringResource(R.string.report_csv_title),
        stringResource(R.string.report_category),
        stringResource(R.string.report_csv_total),
        stringResource(R.string.report_paid_by),
        stringResource(R.string.report_csv_shares),
    )
    val labels = ReportLabels(
        title = state.group.name,
        period = stringResource(R.string.report_expenses),
        spent = stringResource(R.string.report_csv_total),
        income = "",
        date = stringResource(R.string.report_csv_date),
        details = stringResource(R.string.report_csv_title),
        account = stringResource(R.string.report_paid_by),
        amount = stringResource(R.string.report_csv_total),
    )
    val createCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            viewModel.save({ files.openOutputStream(uri, "wt") }) { it.write(groupCsv(expenses, headers, ::name, ::category).toByteArray()) }
        }
    }
    val createPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) {
            val rows = expenses.map { expense ->
                ExportRow(
                    entry = Entry(expense.id, EntryType.Expense, "", amountPaise = expense.totalPaise, categoryId = expense.categoryId, description = expense.title, date = expense.date),
                    type = "",
                    category = category(expense.categoryId),
                    account = expense.paid.joinToString(", ") { name(it.memberId) },
                )
            }
            viewModel.save({ files.openOutputStream(uri, "wt") }) { PdfReport(rows, labels).write(it) }
        }
    }
    val file = "group-${LocalDate.now()}"
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = { createCsv.launch("$file.csv") }, Modifier.weight(1f), enabled = expenses.isNotEmpty()) {
            Text(stringResource(R.string.report_csv))
        }
        OutlinedButton(onClick = { createPdf.launch("$file.pdf") }, Modifier.weight(1f), enabled = expenses.isNotEmpty()) {
            Text(stringResource(R.string.report_pdf))
        }
    }
}

@Composable
private fun ExpenseLine(expense: SharedExpense, state: GroupReportState) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(expense.title.ifEmpty { state.categories[expense.categoryId]?.let { categoryName(it) }.orEmpty() })
            Text(dayLabel(expense.date), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        AmountText(expense.totalPaise)
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text = text,
        modifier = Modifier.semantics { heading() },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.titleSmall,
    )
}
