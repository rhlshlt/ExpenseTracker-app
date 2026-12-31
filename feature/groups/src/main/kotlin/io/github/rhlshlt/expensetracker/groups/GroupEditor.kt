package io.github.rhlshlt.expensetracker.groups

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.GroupsRepository
import io.github.rhlshlt.expensetracker.data.InviteException
import io.github.rhlshlt.expensetracker.data.InviteProblem
import io.github.rhlshlt.expensetracker.data.MembersRepository
import io.github.rhlshlt.expensetracker.data.ledgers
import io.github.rhlshlt.expensetracker.domain.Group
import io.github.rhlshlt.expensetracker.domain.GroupLedger
import io.github.rhlshlt.expensetracker.domain.GroupMode
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.personal.ChipGroup
import io.github.rhlshlt.expensetracker.personal.ChoiceChip
import io.github.rhlshlt.expensetracker.personal.EditorScaffold
import io.github.rhlshlt.expensetracker.personal.RemoveDialog
import io.github.rhlshlt.expensetracker.personal.categoryIcon
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import io.github.rhlshlt.expensetracker.personal.R as PersonalR
import io.github.rhlshlt.expensetracker.ui.R as UiR

data class GroupEditorState(
    val isLoaded: Boolean = false,
    val isNew: Boolean = true,
    /** May change the name and settings, and remove people with the app. Anyone may add people. */
    val isAdmin: Boolean = true,
    val name: String = "",
    val icon: String = "travel",
    val members: List<Member> = emptyList(),
    /** A name that was typed but not added yet. */
    val newMember: String = "",
    /** Names from the user's other groups, offered when adding people. Read on this phone only. */
    val known: List<String> = emptyList(),
    val hasFewestPayments: Boolean = true,
    /** What the group is for. A new group has none until the user chooses. */
    val mode: GroupMode? = null,
    /** Chose to stop splitting before everyone was settled. */
    val isModeBlocked: Boolean = false,
    /** Someone the user tried to remove before they settled up. */
    val unsettled: String? = null,
    /** Someone with the app, who loses access when the group is saved. Asked about first. */
    val confirming: Member? = null,
    /** The user and at least one other person share this group through the app. */
    val canLeave: Boolean = false,
    val isLeaving: Boolean = false,
    val isWorking: Boolean = false,
    val problem: InviteProblem? = null,
    /** The user tried to leave before they settled up. */
    val isMeUnsettled: Boolean = false,
    val showProblems: Boolean = false,
    val outcome: Outcome? = null,
) {
    sealed interface Outcome {
        data class Saved(val groupId: String) : Outcome
        data object Deleted : Outcome
        data object Left : Outcome
    }

    val isNameMissing: Boolean get() = name.isBlank()
    val isModeMissing: Boolean get() = mode == null

    /** A name that was typed but not added is kept, rather than lost when saving. */
    val allMembers: List<Member>
        get() = if (newMember.isBlank()) members else members + Member(UUID.randomUUID().toString(), newMember.trim())

    val isAlone: Boolean get() = members.count { it.isActive } < 2 && newMember.isBlank()

    /** Known names that are not in this group yet, nor typed in already: the same person must not be added twice. */
    val suggestions: List<String>
        get() = known.filter { name ->
            !name.equals(newMember.trim(), ignoreCase = true) &&
                members.none { it.isActive && it.name.trim().equals(name, ignoreCase = true) }
        }.take(MAX_SUGGESTIONS)

    private companion object {
        const val MAX_SUGGESTIONS = 8
    }
}

/** Adds a group, or edits the one called [groupId]. */
class GroupEditorViewModel(
    private val groupId: String?,
    private val repository: GroupsRepository,
    private val people: MembersRepository,
) : ViewModel() {

    private val mutableState = MutableStateFlow(GroupEditorState(isNew = groupId == null))
    val state: StateFlow<GroupEditorState> = mutableState.asStateFlow()
    private var ledger: GroupLedger? = null
    private var isSaving = false

    init {
        viewModelScope.launch {
            val found = repository.ledgers().first().find { it.group.id == groupId }
            ledger = found
            val known = repository.groups.first().filter { it.id != groupId }
                .flatMap { group -> group.members.filter { !it.isMe && it.isActive && it.name.isNotBlank() }.map { it.name.trim() } }
                .distinctBy { it.lowercase() }
            mutableState.update { it.copy(known = known) }
            mutableState.update { state ->
                if (found == null) {
                    state.copy(isLoaded = true, members = listOf(Member(UUID.randomUUID().toString(), "", isMe = true)))
                } else {
                    state.copy(
                        isLoaded = true,
                        isAdmin = found.group.isAdmin,
                        name = found.group.name,
                        icon = found.group.icon,
                        members = found.group.members,
                        hasFewestPayments = found.group.hasFewestPayments,
                        mode = found.group.mode,
                        canLeave = found.group.canLeave,
                    )
                }
            }
        }
    }

    fun setName(name: String) = mutableState.update { it.copy(name = name.take(MAX_NAME)) }

    fun setIcon(icon: String) = mutableState.update { it.copy(icon = icon) }

    fun setFewestPayments(isOn: Boolean) = mutableState.update { it.copy(hasFewestPayments = isOn) }

    /** A group may start splitting at any time, but only stops once everyone is settled. */
    fun setMode(mode: GroupMode) = mutableState.update {
        if (ledger?.canSwitchTo(mode) == false) it.copy(isModeBlocked = true) else it.copy(mode = mode, isModeBlocked = false)
    }

    fun setNewMember(name: String) = mutableState.update { it.copy(newMember = name.take(MAX_NAME)) }

    fun addMember() = mutableState.update { it.copy(members = it.allMembers, newMember = "") }

    /** Someone from another group, added here by name. They join this group with its own invitation. */
    fun addKnown(name: String) = mutableState.update { state ->
        if (state.members.any { it.isActive && it.name.trim().equals(name, ignoreCase = true) }) return@update state
        // A name typed the same way is the same person, and is not added a second time on saving.
        val typed = state.newMember.takeIf { !it.trim().equals(name, ignoreCase = true) }.orEmpty()
        state.copy(members = state.members + Member(UUID.randomUUID().toString(), name), newMember = typed)
    }

    /** People who appear in expenses stay in the history, and can only go once they are settled up. */
    fun removeMember(member: Member) = remove(member, isConfirmed = false)

    /** After the user said yes to removing someone with the app. */
    fun confirmRemove(member: Member) = remove(member, isConfirmed = true)

    private fun remove(member: Member, isConfirmed: Boolean) = mutableState.update { state ->
        val isUsed = ledger?.isUsed(member.id) == true
        when {
            isUsed && ledger?.balances?.get(member.id) != 0L -> state.copy(unsettled = member.name)
            member.hasAccount && !isConfirmed -> state.copy(confirming = member, unsettled = null)
            !isUsed -> state.copy(members = state.members - member, unsettled = null, confirming = null)
            else -> state.copy(
                members = state.members.map { if (it.id == member.id) it.copy(isActive = false) else it },
                unsettled = null,
                confirming = null,
            )
        }
    }

    fun cancelRemove() = mutableState.update { it.copy(confirming = null) }

    /** Only someone who is settled up can leave, like anybody else who is removed. */
    fun askToLeave() = mutableState.update {
        if (ledger?.myBalance == 0L) it.copy(isLeaving = true, isMeUnsettled = false) else it.copy(isMeUnsettled = true)
    }

    fun cancelLeave() = mutableState.update { it.copy(isLeaving = false) }

    fun leave() {
        val id = groupId ?: return
        if (mutableState.value.isWorking) return
        mutableState.update { it.copy(isLeaving = false, isWorking = true, problem = null) }
        viewModelScope.launch {
            try {
                people.leave(id)
                mutableState.update { it.copy(isWorking = false, outcome = GroupEditorState.Outcome.Left) }
            } catch (e: InviteException) {
                mutableState.update { it.copy(isWorking = false, problem = e.problem) }
            }
        }
    }

    fun save() {
        val state = mutableState.value
        val mode = state.mode
        if (state.isNameMissing || state.isAlone || mode == null) {
            mutableState.update { it.copy(showProblems = true) }
            return
        }
        if (isSaving) return // a double tap must not add the group twice
        isSaving = true
        mutableState.update { it.copy(isWorking = true, problem = null) }
        viewModelScope.launch {
            val id = groupId ?: UUID.randomUUID().toString()
            // People with the app lose access first. If that fails, nothing is saved.
            val staying = state.allMembers.filter { it.isActive }.map { it.id }.toSet()
            val going = ledger?.group?.members.orEmpty().filter { it.hasAccount && !it.isMe && it.isActive && it.id !in staying }
            try {
                for (member in going) people.remove(id, member.id)
            } catch (e: InviteException) {
                isSaving = false
                mutableState.update { it.copy(isWorking = false, problem = e.problem) }
                return@launch
            }
            // Everything else about the group, such as what it is for, stays as it was.
            val group = ledger?.group ?: Group(id, "", "", emptyList())
            repository.saveGroup(
                group.copy(
                    name = state.name.trim(),
                    icon = state.icon,
                    members = state.allMembers,
                    hasFewestPayments = state.hasFewestPayments,
                    mode = mode,
                ),
                before = ledger?.group,
            )
            mutableState.update { it.copy(outcome = GroupEditorState.Outcome.Saved(id)) }
        }
    }

    fun delete() {
        val id = groupId ?: return
        if (!mutableState.value.isAdmin) return
        viewModelScope.launch {
            repository.deleteGroup(id)
            mutableState.update { it.copy(outcome = GroupEditorState.Outcome.Deleted) }
        }
    }

    private companion object {
        const val MAX_NAME = 40
    }
}

/** The icon name is saved, so it must not change. */
private val groupIcons = linkedMapOf(
    "travel" to R.string.group_kind_trip,
    "rent" to R.string.group_kind_home,
    "food" to R.string.group_kind_food,
    "family" to R.string.group_kind_family,
    "gift" to R.string.group_kind_event,
    "other" to R.string.group_kind_other,
)

@Composable
fun GroupEditorScreen(groupId: String?, onClose: () -> Unit, onSaved: (String) -> Unit, onDeleted: () -> Unit) {
    val viewModel = koinViewModel<GroupEditorViewModel> { if (groupId == null) parametersOf() else parametersOf(groupId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var isDeleting by remember { mutableStateOf(false) }
    LaunchedEffect(state.outcome) {
        when (val outcome = state.outcome) {
            null -> Unit
            is GroupEditorState.Outcome.Saved -> onSaved(outcome.groupId)
            GroupEditorState.Outcome.Deleted -> onDeleted()
            // Back to the group, which now says that the user left.
            GroupEditorState.Outcome.Left -> onClose()
        }
    }

    EditorScaffold(
        title = stringResource(if (state.isNew) R.string.group_add else R.string.group_edit),
        onClose = onClose,
        onSave = viewModel::save,
        deleteLabel = if (state.isNew || !state.isAdmin) null else stringResource(R.string.group_delete),
        onDelete = { isDeleting = true },
    ) {
        if (state.isLoaded) GroupForm(state, viewModel)
    }
    if (isDeleting) {
        RemoveDialog(state.name, stringResource(R.string.group_delete_message), viewModel::delete, onDismiss = { isDeleting = false })
    }
    state.confirming?.let { member ->
        RemoveDialog(
            name = member.name,
            message = stringResource(R.string.member_remove_message, member.name),
            onRemove = { viewModel.confirmRemove(member) },
            onDismiss = viewModel::cancelRemove,
        )
    }
    if (state.isLeaving) LeaveDialog(state.name, viewModel::leave, viewModel::cancelLeave)
}

@Composable
internal fun LeaveDialog(groupName: String, onLeave: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.leave_title, groupName)) },
    text = { Text(stringResource(R.string.leave_message)) },
    confirmButton = { TextButton(onClick = onLeave) { Text(stringResource(R.string.leave)) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(PersonalR.string.cancel)) } },
)

@Composable
private fun GroupForm(state: GroupEditorState, viewModel: GroupEditorViewModel) {
    if (!state.isAdmin) {
        Text(state.name, style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.group_not_admin), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Members(state, viewModel)
        LeaveButton(state, viewModel)
        return
    }
    val nameProblem = stringResource(R.string.group_name_missing).takeIf { state.showProblems && state.isNameMissing }
    OutlinedTextField(
        value = state.name,
        onValueChange = viewModel::setName,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.group_name)) },
        supportingText = nameProblem?.let { { Text(it) } },
        isError = nameProblem != null,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
        singleLine = true,
    )
    ChipGroup(stringResource(R.string.group_kind)) {
        for ((icon, label) in groupIcons) {
            ChoiceChip(stringResource(label), icon == state.icon, { viewModel.setIcon(icon) }, categoryIcon(icon))
        }
    }
    ModeChoice(state, viewModel)
    Members(state, viewModel)
    if (state.mode != GroupMode.Tracking) FewestPayments(state, viewModel)
    LeaveButton(state, viewModel)
}

@Composable
private fun ModeChoice(state: GroupEditorState, viewModel: GroupEditorViewModel) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.group_mode),
            modifier = Modifier.semantics { heading() },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleSmall,
        )
        ModeRow(state, GroupMode.Tracking, R.string.group_mode_tracking, R.string.group_mode_tracking_details, viewModel)
        ModeRow(state, GroupMode.Split, R.string.group_mode_split, R.string.group_mode_split_details, viewModel)
        val problem = when {
            state.isModeBlocked -> stringResource(R.string.group_mode_unsettled)
            state.showProblems && state.isModeMissing -> stringResource(R.string.group_mode_missing)
            else -> null
        }
        if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        if (!state.isNew) {
            Text(stringResource(R.string.group_mode_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ModeRow(state: GroupEditorState, mode: GroupMode, @StringRes title: Int, @StringRes details: Int, viewModel: GroupEditorViewModel) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(state.mode == mode, role = Role.RadioButton, onClick = { viewModel.setMode(mode) })
            .heightIn(min = 56.dp)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = state.mode == mode, onClick = null)
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(details), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun FewestPayments(state: GroupEditorState, viewModel: GroupEditorViewModel) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(state.hasFewestPayments, role = Role.Switch, onValueChange = viewModel::setFewestPayments),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.group_fewest), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.group_fewest_details), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = state.hasFewestPayments, onCheckedChange = null)
    }
}

@Composable
private fun LeaveButton(state: GroupEditorState, viewModel: GroupEditorViewModel) {
    state.problem?.let { ProblemText(it, notAdmin = R.string.member_not_admin) }
    if (state.canLeave) LeaveOption(state.isMeUnsettled, isEnabled = !state.isWorking, viewModel::askToLeave)
}

@Composable
internal fun LeaveOption(isUnsettled: Boolean, isEnabled: Boolean, onLeave: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = onLeave, enabled = isEnabled, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.leave))
        }
        Text(
            text = stringResource(if (isUnsettled) R.string.leave_unsettled else R.string.leave_details),
            color = if (isUnsettled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun Members(state: GroupEditorState, viewModel: GroupEditorViewModel) {
    Column {
        Text(
            text = stringResource(R.string.group_members),
            modifier = Modifier.semantics { heading() },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleSmall,
        )
        for (member in state.members.filter { it.isActive }) {
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(memberName(member), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                // Only admins take someone's access away; anyone may take back a name that was added.
                if (!member.isMe && (state.isAdmin || !member.hasAccount)) {
                    IconButton(onClick = { viewModel.removeMember(member) }) {
                        Icon(painterResource(UiR.drawable.ic_close), stringResource(R.string.member_remove, member.name))
                    }
                }
            }
        }
        val problem = when {
            state.unsettled != null -> stringResource(R.string.member_unsettled, state.unsettled)
            state.showProblems && state.isAlone -> stringResource(R.string.group_alone)
            else -> null
        }
        OutlinedTextField(
            value = state.newMember,
            onValueChange = viewModel::setNewMember,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.member_add)) },
            supportingText = { Text(problem ?: stringResource(R.string.member_add_details)) },
            isError = problem != null,
            trailingIcon = {
                if (state.newMember.isNotBlank()) {
                    IconButton(onClick = viewModel::addMember) {
                        Icon(painterResource(UiR.drawable.ic_add), stringResource(R.string.member_add_button))
                    }
                }
            },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { viewModel.addMember() }),
            singleLine = true,
        )
        if (state.suggestions.isNotEmpty()) {
            ChipGroup(stringResource(R.string.member_suggestions)) {
                for (name in state.suggestions) ChoiceChip(name, false, { viewModel.addKnown(name) })
            }
        }
    }
}
