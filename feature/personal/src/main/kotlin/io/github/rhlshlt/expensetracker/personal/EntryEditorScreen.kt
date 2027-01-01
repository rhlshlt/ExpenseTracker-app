package io.github.rhlshlt.expensetracker.personal

import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.rhlshlt.expensetracker.domain.BankMessage
import io.github.rhlshlt.expensetracker.domain.CategoryKind
import io.github.rhlshlt.expensetracker.domain.EntryType
import java.time.LocalDate
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import io.github.rhlshlt.expensetracker.ui.R as UiR

@Composable
fun EntryEditorScreen(
    entryId: String?,
    onClose: () -> Unit,
    onDeleted: (String) -> Unit,
    onAddAccount: () -> Unit,
    onAddCategory: (CategoryKind) -> Unit,
    message: BankMessage? = null,
    draft: EntryDraft? = null,
    /** For a new entry: the user chose a group or [LOANS] instead. What they typed goes along. */
    onMoveTo: ((place: String, draft: EntryDraft) -> Unit)? = null,
) {
    val viewModel = koinViewModel<EntryEditorViewModel> {
        when {
            entryId != null -> parametersOf(entryId)
            message != null -> parametersOf(message)
            draft != null -> parametersOf(draft)
            else -> parametersOf()
        }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(state.outcome) {
        when (val outcome = state.outcome) {
            null -> Unit
            EntryEditorState.Outcome.Saved -> {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                onClose()
            }
            is EntryEditorState.Outcome.Deleted -> {
                onClose()
                onDeleted(outcome.id)
            }
        }
    }

    val destinations by koinViewModel<DestinationsViewModel>().destinations.collectAsStateWithLifecycle()
    // Without groups there is nothing to mix up, so the button stays short.
    val namesPlace = state.isNew && onMoveTo != null && destinations.isNotEmpty()
    EditorScaffold(
        title = stringResource(if (state.isNew) R.string.entry_add else R.string.entry_edit),
        onClose = onClose,
        onSave = viewModel::save,
        deleteLabel = if (state.isNew) null else stringResource(R.string.entry_delete),
        onDelete = viewModel::delete,
        saveLabel = if (namesPlace) stringResource(R.string.save_to, stringResource(R.string.destination_personal)) else null,
    ) {
        if (state.isLoaded) {
            EntryForm(state, viewModel, onAddAccount, onAddCategory) {
                if (state.isNew && onMoveTo != null) {
                    DestinationPicker(
                        selected = null,
                        hasTyped = state.hasTyped,
                        kept = stringResource(
                            if (state.payment == null) R.string.destination_kept_personal else R.string.destination_kept_message,
                        ),
                        offersGroups = state.payment.fitsGroups,
                        onMove = { place ->
                            if (place != null) onMoveTo(place, EntryDraft(state.amount, state.description, state.payment))
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun EntryForm(
    state: EntryEditorState,
    viewModel: EntryEditorViewModel,
    onAddAccount: () -> Unit,
    onAddCategory: (CategoryKind) -> Unit,
    destination: @Composable () -> Unit,
) {
    val amountFocus = remember { FocusRequester() }
    var hasFocusedAmount by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // The number pad opens by itself for a new entry, but not again after rotating the phone.
        if (state.isNew && state.notice == null && !hasFocusedAmount) amountFocus.requestFocus()
        hasFocusedAmount = true
    }

    val part = rememberFormPart(last = 2)
    state.notice?.let { MessageCard(it, state.unknownDigits) }

    ChipGroup(stringResource(R.string.entry_kind)) {
        for (type in EntryType.entries) {
            ChoiceChip(stringResource(type.label), state.type == type, { viewModel.setType(type) })
        }
    }
    DateChoices(state.date, viewModel::setDate)

    AmountField(
        value = state.amount,
        onChange = viewModel::setAmount,
        label = stringResource(R.string.amount),
        modifier = Modifier.focusRequester(amountFocus),
        problem = stringResource(R.string.amount_missing).takeIf { state.showProblems && state.isAmountMissing },
    )

    // Straight after the amount: easier to reach than the top, and closer to the keyboard than the rest.
    destination()

    if (part < 1) return
    state.type.categoryKind?.let { kind ->
        CategoryChoices(state.categories, state.categoryId, viewModel::setCategory, onAdd = { onAddCategory(kind) })
    }

    if (part < 2) return
    AccountChoices(
        type = state.type,
        accounts = state.accounts,
        accountId = state.accountId,
        toAccountId = state.toAccountId,
        showProblems = state.showProblems,
        onSelect = viewModel::setAccount,
        onSelectTo = viewModel::setToAccount,
        onAdd = onAddAccount,
    )
    OutlinedTextField(
        value = state.description,
        onValueChange = viewModel::setDescription,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.entry_description)) },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Done,
        ),
        singleLine = true,
    )
    TagField(
        chosen = state.tags,
        known = state.knownTags,
        newTag = state.newTag,
        onToggle = viewModel::toggleTag,
        onNewTagChange = viewModel::setNewTag,
        onAddNewTag = viewModel::addNewTag,
    )
    if (state.isNew) PasteButton(viewModel::paste)
}

@Composable
private fun MessageCard(notice: MessageNotice, unknownDigits: String?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(
                    when (notice) {
                        MessageNotice.Check -> R.string.message_check
                        MessageNotice.NoAmount -> R.string.message_no_amount
                        MessageNotice.OneTimePassword -> R.string.message_password
                        MessageNotice.AlreadyAdded -> R.string.message_added
                    },
                ),
            )
            when (unknownDigits) {
                null -> Unit
                "" -> Text(stringResource(R.string.message_which_account))
                else -> Text(stringResource(R.string.message_account, unknownDigits))
            }
        }
    }
}

/** Reads the clipboard only when tapped. */
@Composable
private fun PasteButton(onPaste: (String) -> Unit) {
    val context = LocalContext.current
    TextButton(
        onClick = {
            val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
            onPaste(clip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty())
        },
    ) {
        Text(stringResource(R.string.message_paste))
    }
}

@Composable
fun DateChoices(date: LocalDate, onChange: (LocalDate) -> Unit) {
    val today = LocalDate.now()
    val yesterday = today.minusDays(1)
    var isPicking by rememberSaveable { mutableStateOf(false) }

    ChipGroup(stringResource(R.string.date)) {
        ChoiceChip(stringResource(R.string.today), date == today, { onChange(today) })
        ChoiceChip(stringResource(R.string.yesterday), date == yesterday, { onChange(yesterday) })
        val isOther = date != today && date != yesterday
        ChoiceChip(
            text = if (isOther) dayLabel(date, today) else stringResource(R.string.date_other),
            selected = isOther,
            onClick = { isPicking = true },
            icon = UiR.drawable.ic_calendar,
        )
    }
    if (isPicking) DateDialog(date, onChange, onDismiss = { isPicking = false }, latest = today)
}
