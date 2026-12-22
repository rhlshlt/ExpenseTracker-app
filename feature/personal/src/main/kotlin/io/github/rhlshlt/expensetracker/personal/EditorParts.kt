package io.github.rhlshlt.expensetracker.personal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.rhlshlt.expensetracker.domain.isAmountInProgress
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** A full-screen form with Close at the top and Save always within reach above the keyboard. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScaffold(
    title: String,
    onClose: () -> Unit,
    onSave: () -> Unit,
    deleteLabel: String?,
    onDelete: () -> Unit,
    saveLabel: String? = null,
    /** False for something the user may only look at. */
    canSave: Boolean = true,
    content: @Composable () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(UiR.drawable.ic_close), stringResource(UiR.string.close))
                    }
                },
                actions = {
                    if (deleteLabel != null) {
                        IconButton(onClick = onDelete) {
                            Icon(painterResource(UiR.drawable.ic_delete), deleteLabel)
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (canSave) Button(
                onClick = onSave,
                modifier = Modifier
                    .imePadding()
                    .navigationBarsPadding()
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text(saveLabel ?: stringResource(R.string.save), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            content()
        }
    }
}

@Composable
fun AmountField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    problem: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (isAmountInProgress(it)) onChange(it) },
        modifier = modifier.fillMaxWidth(),
        textStyle = MaterialTheme.typography.headlineLarge,
        label = { Text(label) },
        prefix = { Text("₹", style = MaterialTheme.typography.headlineLarge) },
        supportingText = problem?.let { { Text(it) } },
        isError = problem != null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        singleLine = true,
    )
}

/**
 * Lets a long form appear from the top down, one part in each frame, instead of freezing the screen
 * until all of it is drawn. Counts from 0 to [last], and stays there when the user comes back.
 */
@Composable
fun rememberFormPart(last: Int): Int {
    var part by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (part < last) {
            withFrameNanos {}
            part++
        }
    }
    return part
}

/** A labelled set of chips where one can be chosen. Wraps onto more lines when text is large. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipGroup(label: String, problem: String? = null, chips: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            modifier = Modifier.semantics { heading() },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleSmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { chips() }
        if (problem != null) {
            Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun ChoiceChip(text: String, selected: Boolean, onClick: () -> Unit, icon: Int? = null) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text) },
        leadingIcon = icon?.let {
            { Icon(painterResource(it), contentDescription = null, Modifier.size(FilterChipDefaults.IconSize)) }
        },
    )
}

@Composable
fun RemoveDialog(name: String, message: String, onRemove: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.remove_title, name)) },
        text = { Text(message) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onRemove()
                },
            ) { Text(stringResource(R.string.remove)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
