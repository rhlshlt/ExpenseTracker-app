package io.github.rhlshlt.expensetracker.personal

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.GroupsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** A group a new expense can be added to. */
data class Destination(val id: String, val name: String)

/** What was typed, carried to the other form when the user picks another destination. */
data class EntryDraft(val amount: String = "", val title: String = "") {
    val isEmpty: Boolean get() = amount.isBlank() && title.isBlank()
}

/** The groups the user can add to: shared or not, but not those they left. */
class DestinationsViewModel(groups: GroupsRepository) : ViewModel() {
    val destinations: StateFlow<List<Destination>> = groups.groups
        .map { all -> all.filter { !it.isLeft && it.me != null }.map { Destination(it.id, it.name) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

/**
 * Where a new expense goes: Personal, or one of the user's groups. [selected] is null for Personal.
 * The first few are chips; the others are under "More", so the row stays short.
 */
@Composable
fun DestinationChoices(destinations: List<Destination>, selected: String?, onSelect: (String?) -> Unit) {
    if (destinations.isEmpty()) return
    // The chosen group always shows, also when it would be under "More".
    val chosen = destinations.find { it.id == selected }
    val shown = (listOfNotNull(chosen) + destinations.filter { it.id != selected }).take(MAX_CHIPS)
    val more = destinations.filter { it !in shown }
    var isMoreOpen by remember { mutableStateOf(false) }
    ChipGroup(stringResource(R.string.destination_label)) {
        ChoiceChip(stringResource(R.string.destination_personal), selected == null, { onSelect(null) })
        for (destination in shown) ChoiceChip(destination.name, destination.id == selected, { onSelect(destination.id) })
        if (more.isNotEmpty()) {
            Box {
                ChoiceChip(stringResource(R.string.destination_more), false, { isMoreOpen = true })
                DropdownMenu(expanded = isMoreOpen, onDismissRequest = { isMoreOpen = false }) {
                    for (destination in more) {
                        DropdownMenuItem(
                            text = { Text(destination.name) },
                            onClick = {
                                isMoreOpen = false
                                onSelect(destination.id)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Asks before what was typed moves to another form. [kept] says what stays behind. */
@Composable
fun MoveDialog(to: String, kept: String, onMove: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.destination_move_title, to)) },
        text = { Text(kept) },
        confirmButton = { TextButton(onClick = onMove) { Text(stringResource(R.string.destination_move)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Personal, and four groups. More would wrap onto many lines on a small phone. */
private const val MAX_CHIPS = 4
