package io.github.rhlshlt.expensetracker.personal

import android.content.SharedPreferences
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.GroupsRepository
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.Group
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.koin.compose.viewmodel.koinViewModel
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** A group a new expense can be added to. */
data class Destination(val id: String, val name: String)

/** Stands for "Borrow / Lend" where a group's ID would be. Those are random, so it can never be one. */
const val LOANS = "loans"

/** What was typed, carried to the other form when the user picks another destination. */
data class EntryDraft(val amount: String = "", val title: String = "", val payment: MessagePayment? = null) {
    val isEmpty: Boolean get() = amount.isBlank() && title.isBlank() && payment == null
}

/** What else is known about a payment that came from a bank message. Without an account the user has to choose one. */
data class MessagePayment(val messageId: String, val type: EntryType, val date: LocalDate, val accountId: String?)

/** Money that came in would turn into an expense there. */
val MessagePayment?.fitsGroups: Boolean get() = this == null || type == EntryType.Expense

/** Where new entries start: the group the user asked for on this phone, [LOANS], or null for Personal. */
class EntryStart(private val preferences: SharedPreferences) {
    private val mutableGroupId = MutableStateFlow(preferences.getString(KEY, null))
    val groupId: StateFlow<String?> = mutableGroupId.asStateFlow()

    fun set(groupId: String?) {
        preferences.edit { putString(KEY, groupId) }
        mutableGroupId.value = groupId
    }

    private companion object {
        const val KEY = "group"
    }
}

/** The groups the user can add to: shared or not, but not those they left. */
class DestinationsViewModel(
    private val groups: GroupsRepository,
    private val start: EntryStart,
    memory: EntryMemory,
) : ViewModel() {
    // Starts with what is known, or the button would appear late and push the form down.
    val destinations: StateFlow<List<Destination>> = groups.groups.map { toDestinations(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), toDestinations(memory.knownGroups))

    val startId: StateFlow<String?> = start.groupId

    fun startWith(groupId: String?) = start.set(groupId)

    /** The group to open a new entry for, or [LOANS]. Null for Personal, also if the user is no longer in the group. */
    suspend fun startPlace(): String? {
        val id = start.groupId.value ?: return null
        if (id == LOANS) return id
        return id.takeIf { groups.groups.first().any { it.id == id && it.canAdd } }
    }

    private fun toDestinations(all: List<Group>) = all.filter { it.canAdd }.map { Destination(it.id, it.name) }

    private val Group.canAdd: Boolean get() = !isLeft && me != null
}

/**
 * Says where a new expense goes, and lets the user change it: Personal, money borrowed or lent, or
 * one of their groups. [selected] is null for Personal and [LOANS] for borrowed or lent. With
 * [hasTyped] it asks before moving; [kept] says what stays behind. Groups are left out without [offersGroups].
 */
@Composable
fun DestinationPicker(
    selected: String?,
    hasTyped: Boolean,
    kept: String,
    offersGroups: Boolean = true,
    onMove: (String?) -> Unit,
) {
    val viewModel = koinViewModel<DestinationsViewModel>()
    val groups by viewModel.destinations.collectAsStateWithLifecycle()
    val destinations = listOf(Destination(LOANS, stringResource(R.string.destination_loans))) + groups.takeIf { offersGroups }.orEmpty()
    val startId by viewModel.startId.collectAsStateWithLifecycle()
    var isOpen by rememberSaveable { mutableStateOf(false) }
    var isStart by rememberSaveable { mutableStateOf(false) }
    // Null: not moving. Empty: to Personal.
    var moving by rememberSaveable { mutableStateOf<String?>(null) }

    fun move(to: String?) {
        if (isStart) viewModel.startWith(to)
        if (to != selected) onMove(to)
    }

    DestinationButton(
        name = destinations.nameOf(selected),
        icon = destinationIcon(selected),
        onClick = {
            isStart = false
            isOpen = true
        },
    )
    if (isOpen) {
        DestinationSheet(
            destinations = destinations,
            selected = selected,
            startId = startId,
            isStart = isStart,
            onStartChange = { isStart = it },
            onSelect = { to ->
                isOpen = false
                if (hasTyped && to != selected) moving = to.orEmpty() else move(to)
            },
            onDismiss = { isOpen = false },
        )
    }
    moving?.let { target ->
        val to = target.ifEmpty { null }
        MoveDialog(
            to = destinations.nameOf(to),
            kept = kept,
            onMove = {
                moving = null
                move(to)
            },
            onDismiss = { moving = null },
        )
    }
}

@Composable
private fun List<Destination>.nameOf(id: String?): String =
    if (id == null) stringResource(R.string.destination_personal) else find { it.id == id }?.name.orEmpty()

@DrawableRes
private fun destinationIcon(id: String?): Int = when (id) {
    null -> UiR.drawable.ic_account_wallet
    LOANS -> UiR.drawable.ic_transfer
    else -> UiR.drawable.ic_groups
}

@Composable
private fun DestinationButton(name: String, @DrawableRes icon: Int, onClick: () -> Unit) {
    OutlinedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics { role = Role.DropdownList },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.destination_label),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            }
            Icon(painterResource(UiR.drawable.ic_expand), contentDescription = null)
        }
    }
}

/** Tapping a row chooses it at once, so the box about next time comes first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DestinationSheet(
    destinations: List<Destination>,
    selected: String?,
    startId: String?,
    isStart: Boolean,
    onStartChange: (Boolean) -> Unit,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Text(
            text = stringResource(R.string.destination_title),
            modifier = Modifier.padding(horizontal = 20.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = isStart, role = Role.Checkbox, onValueChange = onStartChange)
                .heightIn(min = 56.dp)
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = isStart, onCheckedChange = null)
            Text(stringResource(R.string.destination_start_next))
        }
        HorizontalDivider()
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .selectableGroup()
                .padding(vertical = 8.dp),
        ) {
            val personal = Destination("", stringResource(R.string.destination_personal))
            for (destination in listOf(personal) + destinations) {
                val id = destination.id.ifEmpty { null }
                DestinationRow(
                    name = destination.name,
                    icon = destinationIcon(id),
                    isSelected = id == selected,
                    isStart = id != null && id == startId,
                    onClick = { onSelect(id) },
                )
            }
        }
    }
}

@Composable
private fun DestinationRow(name: String, @DrawableRes icon: Int, isSelected: Boolean, isStart: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            if (isStart) {
                Text(
                    text = stringResource(R.string.destination_is_start),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        RadioButton(selected = isSelected, onClick = null)
    }
}

/** Asks before what was typed moves to another form. [kept] says what stays behind. */
@Composable
private fun MoveDialog(to: String, kept: String, onMove: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.destination_move_title, to)) },
        text = { Text(kept) },
        confirmButton = { TextButton(onClick = onMove) { Text(stringResource(R.string.destination_move)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
