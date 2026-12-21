package io.github.rhlshlt.expensetracker.personal

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.PlanningRepository
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.CategoryHabits
import io.github.rhlshlt.expensetracker.domain.CategoryKind
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.Frequency
import io.github.rhlshlt.expensetracker.domain.RecurringRule
import io.github.rhlshlt.expensetracker.domain.amountForEditing
import io.github.rhlshlt.expensetracker.domain.fallbackCategoryId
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

/** The choices people need, instead of a number and a unit to fill in. */
enum class Repeat(val frequency: Frequency, val every: Int, internal val label: Int) {
    Daily(Frequency.Daily, 1, R.string.repeat_daily),
    Weekly(Frequency.Weekly, 1, R.string.repeat_weekly),
    TwoWeeks(Frequency.Weekly, 2, R.string.repeat_two_weeks),
    Monthly(Frequency.Monthly, 1, R.string.repeat_monthly),
    ThreeMonths(Frequency.Monthly, 3, R.string.repeat_three_months),
    SixMonths(Frequency.Monthly, 6, R.string.repeat_six_months),
    Yearly(Frequency.Yearly, 1, R.string.repeat_yearly),
}

internal val RecurringRule.repeat: Repeat
    get() = Repeat.entries.firstOrNull { it.frequency == frequency && it.every == every } ?: Repeat.Monthly

data class RuleEditorState(
    val isLoaded: Boolean = false,
    val isNew: Boolean = true,
    val title: String = "",
    val type: EntryType = EntryType.Expense,
    val amount: String = "",
    val categoryId: String? = null,
    val accountId: String? = null,
    val toAccountId: String? = null,
    val repeat: Repeat = Repeat.Monthly,
    val nextDue: LocalDate,
    val endsOn: LocalDate? = null,
    val addAutomatically: Boolean = false,
    val allAccounts: List<Account> = emptyList(),
    val allCategories: List<Category> = emptyList(),
    val showProblems: Boolean = false,
    val isDone: Boolean = false,
) {
    val accounts: List<Account>
        get() = allAccounts.filter { !it.isArchived || it.id == accountId || it.id == toAccountId }
    val categories: List<Category>
        get() = allCategories.filter { it.kind == type.categoryKind && (!it.isArchived || it.id == categoryId) }
    val amountPaise: Long? get() = parseRupees(amount)?.takeIf { it > 0 }
    val isTitleMissing: Boolean get() = title.isBlank()
}

class RuleEditorViewModel(
    private val ruleId: String?,
    private val personal: PersonalRepository,
    private val planning: PlanningRepository,
    today: LocalDate = LocalDate.now(),
) : ViewModel() {

    private val mutableState = MutableStateFlow(RuleEditorState(isNew = ruleId == null, nextDue = today))
    val state: StateFlow<RuleEditorState> = mutableState.asStateFlow()
    private var original: RecurringRule? = null
    private var isSaving = false

    init {
        viewModelScope.launch {
            val accounts = personal.accounts.first()
            val habits = CategoryHabits(personal.entries.first())
            val categories = habits.sort(personal.categories.first())
            val rule = planning.rules.first().find { it.id == ruleId }
            original = rule
            mutableState.update { state ->
                val loaded = state.copy(isLoaded = true, allAccounts = accounts, allCategories = categories)
                if (rule == null) {
                    loaded.copy(accountId = accounts.firstOrNull { !it.isArchived }?.id)
                } else {
                    loaded.copy(
                        title = rule.title,
                        type = rule.type,
                        amount = amountForEditing(rule.amountPaise),
                        categoryId = rule.categoryId,
                        accountId = rule.accountId,
                        toAccountId = rule.toAccountId,
                        repeat = rule.repeat,
                        nextDue = rule.nextDue,
                        endsOn = rule.endsOn,
                        addAutomatically = rule.addAutomatically,
                    )
                }
            }
            launch { personal.accounts.collect { latest -> mutableState.update { it.copy(allAccounts = latest) } } }
            launch { personal.categories.collect(::updateCategories) }
        }
    }

    private fun updateCategories(latest: List<Category>) = mutableState.update { state ->
        val added = latest.filter { new -> state.allCategories.none { it.id == new.id } }
        val kept = state.allCategories.mapNotNull { old -> latest.find { it.id == old.id } }
        val chosen = added.firstOrNull { it.kind == state.type.categoryKind }
        state.copy(allCategories = kept + added, categoryId = chosen?.id ?: state.categoryId)
    }

    fun change(update: (RuleEditorState) -> RuleEditorState) = mutableState.update(update)

    fun setType(type: EntryType) = mutableState.update { state ->
        val changed = state.copy(type = type, toAccountId = state.toAccountId.takeIf { type == EntryType.Transfer })
        changed.copy(categoryId = state.categoryId.takeIf { id -> changed.categories.any { it.id == id } })
    }

    fun setAccount(id: String) = mutableState.update { state ->
        state.copy(accountId = id, toAccountId = state.toAccountId.takeIf { it != id })
    }

    fun save() {
        val state = mutableState.value
        val amount = state.amountPaise
        val accountId = state.accountId
        val isToAccountMissing = state.type == EntryType.Transfer && state.toAccountId == null
        if (state.isTitleMissing || amount == null || accountId == null || isToAccountMissing) {
            mutableState.update { it.copy(showProblems = true) }
            return
        }
        if (isSaving) return
        isSaving = true
        // Counting starts again only if the dates changed; see RecurringRule.startsOn.
        val keepsDates = original?.let { it.nextDue == state.nextDue && it.repeat == state.repeat } ?: false
        val rule = RecurringRule(
            id = ruleId ?: UUID.randomUUID().toString(),
            title = state.title.trim(),
            type = state.type,
            accountId = accountId,
            toAccountId = state.toAccountId,
            categoryId = state.categoryId ?: fallbackCategoryId(state.type),
            amountPaise = amount,
            frequency = state.repeat.frequency,
            every = state.repeat.every,
            startsOn = original?.startsOn.takeIf { keepsDates } ?: state.nextDue,
            nextDue = state.nextDue,
            endsOn = state.endsOn,
            addAutomatically = state.addAutomatically,
        )
        viewModelScope.launch {
            planning.saveRule(rule)
            planning.addAutomaticEntries(LocalDate.now())
            mutableState.update { it.copy(isDone = true) }
        }
    }

    fun remove() {
        val id = ruleId ?: return
        viewModelScope.launch {
            planning.removeRule(id)
            mutableState.update { it.copy(isDone = true) }
        }
    }
}

@Composable
fun RuleEditorScreen(
    ruleId: String?,
    onClose: () -> Unit,
    onAddAccount: () -> Unit,
    onAddCategory: (CategoryKind) -> Unit,
) {
    val viewModel = koinViewModel<RuleEditorViewModel> {
        if (ruleId == null) parametersOf() else parametersOf(ruleId)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var isConfirmingRemoval by rememberSaveable { mutableStateOf(false) }
    // Asked only when a reminder is really wanted. Without it everything works except the reminder.
    val askToNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    LaunchedEffect(state.isDone) {
        if (!state.isDone) return@LaunchedEffect
        if (!state.addAutomatically && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        onClose()
    }

    EditorScaffold(
        title = stringResource(if (state.isNew) R.string.recurring_add else R.string.recurring_edit),
        onClose = onClose,
        onSave = viewModel::save,
        deleteLabel = if (state.isNew) null else stringResource(R.string.recurring_remove),
        onDelete = { isConfirmingRemoval = true },
    ) {
        if (state.isLoaded) RuleForm(state, viewModel, onAddAccount, onAddCategory)
    }
    if (isConfirmingRemoval) {
        RemoveDialog(state.title, stringResource(R.string.recurring_remove_message), viewModel::remove) {
            isConfirmingRemoval = false
        }
    }
}

@Composable
private fun RuleForm(
    state: RuleEditorState,
    viewModel: RuleEditorViewModel,
    onAddAccount: () -> Unit,
    onAddCategory: (CategoryKind) -> Unit,
) {
    ChipGroup(stringResource(R.string.entry_kind)) {
        for (type in listOf(EntryType.Expense, EntryType.Income, EntryType.Transfer)) {
            ChoiceChip(stringResource(type.label), state.type == type, { viewModel.setType(type) })
        }
    }

    val nameProblem = stringResource(R.string.name_missing).takeIf { state.showProblems && state.isTitleMissing }
    OutlinedTextField(
        value = state.title,
        onValueChange = { text -> viewModel.change { it.copy(title = text.take(MAX_TITLE)) } },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.name)) },
        supportingText = { Text(nameProblem ?: stringResource(R.string.recurring_name_hint)) },
        isError = nameProblem != null,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Next,
        ),
        singleLine = true,
    )
    AmountField(
        value = state.amount,
        onChange = { text -> viewModel.change { it.copy(amount = text) } },
        label = stringResource(R.string.amount),
        problem = stringResource(R.string.amount_missing).takeIf { state.showProblems && state.amountPaise == null },
    )
    RepeatChoices(state, viewModel::change)
    state.type.categoryKind?.let { kind ->
        CategoryChoices(
            categories = state.categories,
            selectedId = state.categoryId,
            onSelect = { id -> viewModel.change { it.copy(categoryId = if (it.categoryId == id) null else id) } },
            onAdd = { onAddCategory(kind) },
        )
    }
    AccountChoices(
        type = state.type,
        accounts = state.accounts,
        accountId = state.accountId,
        toAccountId = state.toAccountId,
        showProblems = state.showProblems,
        onSelect = viewModel::setAccount,
        onSelectTo = { id -> viewModel.change { it.copy(toAccountId = id) } },
        onAdd = onAddAccount,
    )
}

@Composable
private fun RepeatChoices(state: RuleEditorState, onChange: ((RuleEditorState) -> RuleEditorState) -> Unit) {
    val today = LocalDate.now()
    var isPickingNext by rememberSaveable { mutableStateOf(false) }
    var isPickingEnd by rememberSaveable { mutableStateOf(false) }

    ChipGroup(stringResource(R.string.repeat)) {
        for (repeat in Repeat.entries) {
            ChoiceChip(stringResource(repeat.label), state.repeat == repeat, { onChange { it.copy(repeat = repeat) } })
        }
    }
    ChipGroup(stringResource(R.string.recurring_next_date)) {
        ChoiceChip(dayLabel(state.nextDue, today), true, { isPickingNext = true }, UiR.drawable.ic_calendar)
    }
    ChipGroup(stringResource(R.string.recurring_when_due)) {
        ChoiceChip(
            text = stringResource(R.string.recurring_ask),
            selected = !state.addAutomatically,
            onClick = { onChange { it.copy(addAutomatically = false) } },
        )
        ChoiceChip(
            text = stringResource(R.string.recurring_automatic),
            selected = state.addAutomatically,
            onClick = { onChange { it.copy(addAutomatically = true) } },
        )
    }
    ChipGroup(stringResource(R.string.recurring_ends)) {
        ChoiceChip(stringResource(R.string.recurring_never), state.endsOn == null, { onChange { it.copy(endsOn = null) } })
        ChoiceChip(
            text = state.endsOn?.let { dayLabel(it, today) } ?: stringResource(R.string.recurring_end_date),
            selected = state.endsOn != null,
            onClick = { isPickingEnd = true },
            icon = UiR.drawable.ic_calendar,
        )
    }

    if (isPickingNext) {
        // Earlier dates are left out: they would add entries for the past all at once.
        DateDialog(
            date = state.nextDue,
            onPick = { date -> onChange { it.copy(nextDue = date, endsOn = it.endsOn?.takeIf { end -> end >= date }) } },
            onDismiss = { isPickingNext = false },
            earliest = today,
        )
    }
    if (isPickingEnd) {
        DateDialog(
            date = state.endsOn ?: state.nextDue,
            onPick = { date -> onChange { it.copy(endsOn = date) } },
            onDismiss = { isPickingEnd = false },
            earliest = state.nextDue,
        )
    }
}

private const val MAX_TITLE = 60
