package io.github.rhlshlt.expensetracker.personal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.CategoryKind
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

data class CategoryEditorState(
    val isLoaded: Boolean = false,
    val isNew: Boolean = true,
    val name: String = "",
    val kind: CategoryKind,
    val icon: String = "other",
    val color: String = categoryColors.first(),
    val showProblems: Boolean = false,
    val isDone: Boolean = false,
) {
    val isNameMissing: Boolean get() = name.isBlank()
}

/** Adds a category of [newKind], or edits the one called [categoryId]. */
class CategoryEditorViewModel(
    private val categoryId: String?,
    newKind: CategoryKind,
    private val repository: PersonalRepository,
) : ViewModel() {

    private val mutableState = MutableStateFlow(CategoryEditorState(isNew = categoryId == null, kind = newKind))
    val state: StateFlow<CategoryEditorState> = mutableState.asStateFlow()
    private var isSaving = false

    init {
        viewModelScope.launch {
            val category = repository.categories.first().find { it.id == categoryId }
            mutableState.update { state ->
                if (category == null) {
                    state.copy(isLoaded = true)
                } else {
                    state.copy(
                        isLoaded = true,
                        name = category.name,
                        kind = category.kind,
                        icon = category.icon,
                        color = category.color,
                    )
                }
            }
        }
    }

    fun setName(name: String) = mutableState.update { it.copy(name = name.take(MAX_NAME)) }

    fun setKind(kind: CategoryKind) = mutableState.update { it.copy(kind = kind) }

    fun setIcon(icon: String) = mutableState.update { it.copy(icon = icon) }

    fun setColor(color: String) = mutableState.update { it.copy(color = color) }

    fun save() {
        val state = mutableState.value
        if (state.isNameMissing) {
            mutableState.update { it.copy(showProblems = true) }
            return
        }
        if (isSaving) return
        isSaving = true
        viewModelScope.launch {
            val id = categoryId ?: UUID.randomUUID().toString()
            repository.saveCategory(Category(id, state.kind, state.name.trim(), state.color, state.icon))
            mutableState.update { it.copy(isDone = true) }
        }
    }

    fun remove() {
        val id = categoryId ?: return
        viewModelScope.launch {
            repository.removeCategory(id)
            mutableState.update { it.copy(isDone = true) }
        }
    }

    private companion object {
        const val MAX_NAME = 30
    }
}

@Composable
fun CategoryEditorScreen(categoryId: String?, newKind: CategoryKind, onClose: () -> Unit) {
    val viewModel = koinViewModel<CategoryEditorViewModel> { parametersOf(CategoryTarget(categoryId, newKind)) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var isConfirmingRemoval by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.isDone) { if (state.isDone) onClose() }

    EditorScaffold(
        title = stringResource(if (state.isNew) R.string.category_add else R.string.category_edit),
        onClose = onClose,
        onSave = viewModel::save,
        deleteLabel = if (state.isNew) null else stringResource(R.string.category_remove),
        onDelete = { isConfirmingRemoval = true },
    ) {
        if (state.isLoaded) CategoryForm(state, viewModel)
    }

    if (isConfirmingRemoval) {
        RemoveDialog(state.name, stringResource(R.string.category_remove_message), viewModel::remove) { isConfirmingRemoval = false }
    }
}

/** What to open, passed to the view model. */
internal data class CategoryTarget(val id: String?, val newKind: CategoryKind)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryForm(state: CategoryEditorState, viewModel: CategoryEditorViewModel) {
    if (state.isNew) {
        ChipGroup(stringResource(R.string.category_kind)) {
            for (kind in CategoryKind.entries) {
                ChoiceChip(stringResource(kind.label), state.kind == kind, { viewModel.setKind(kind) })
            }
        }
    }

    val nameProblem = stringResource(R.string.name_missing).takeIf { state.showProblems && state.isNameMissing }
    OutlinedTextField(
        value = state.name,
        onValueChange = viewModel::setName,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.name)) },
        supportingText = nameProblem?.let { { Text(it) } },
        isError = nameProblem != null,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Done,
        ),
        singleLine = true,
    )

    // Pictures and colours have no names to read out, so screen readers hear their position instead.
    ChipGroup(stringResource(R.string.icon)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            categoryIcons.entries.forEachIndexed { index, (name, icon) ->
                Swatch(
                    color = if (name == state.icon) categoryColor(state.color) else MaterialTheme.colorScheme.outline,
                    description = stringResource(R.string.icon_position, index + 1, categoryIcons.size),
                    selected = name == state.icon,
                    onClick = { viewModel.setIcon(name) },
                ) {
                    Icon(painterResource(icon), contentDescription = null, Modifier.size(22.dp), tint = Color.White)
                }
            }
        }
    }
    ChipGroup(stringResource(R.string.color)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            categoryColors.forEachIndexed { index, color ->
                Swatch(
                    color = categoryColor(color),
                    description = stringResource(R.string.color_position, index + 1, categoryColors.size),
                    selected = color == state.color,
                    onClick = { viewModel.setColor(color) },
                )
            }
        }
    }
}

/** A round choice. The chosen one has a ring, so the choice does not depend on colour alone. */
@Composable
private fun Swatch(
    color: Color,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit = {},
) {
    val ring = BorderStroke(3.dp, if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent)
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = description }
            .border(ring, CircleShape)
            .padding(6.dp)
            .background(color, CircleShape),
        contentAlignment = Alignment.Center,
    ) { content() }
}

internal val CategoryKind.label: Int
    get() = when (this) {
        CategoryKind.Expense -> R.string.entry_type_expense
        CategoryKind.Income -> R.string.entry_type_income
    }
