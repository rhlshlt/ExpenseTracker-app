package io.github.rhlshlt.expensetracker.personal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.rhlshlt.expensetracker.domain.hasTag
import io.github.rhlshlt.expensetracker.ui.R as UiR

private const val MAX_SUGGESTIONS = 8

/** Chosen tags and the most used ones as chips, with a field for new ones. */
@Composable
internal fun TagField(
    chosen: List<String>,
    known: List<String>,
    newTag: String,
    onToggle: (String) -> Unit,
    onNewTagChange: (String) -> Unit,
    onAddNewTag: () -> Unit,
) {
    val offered = chosen + known.filterNot { chosen.hasTag(it) }.take(MAX_SUGGESTIONS)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ChipGroup(stringResource(R.string.tags)) {
            for (tag in offered) ChoiceChip("#$tag", chosen.hasTag(tag), { onToggle(tag) })
        }
        OutlinedTextField(
            value = newTag,
            onValueChange = onNewTagChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.tag_new)) },
            trailingIcon = if (newTag.isBlank()) {
                null
            } else {
                {
                    IconButton(onClick = onAddNewTag) {
                        Icon(painterResource(UiR.drawable.ic_add), stringResource(R.string.tag_add))
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            // Done adds the tag and keeps the keyboard open for another one.
            keyboardActions = KeyboardActions { if (newTag.isBlank()) defaultKeyboardAction(ImeAction.Done) else onAddNewTag() },
            singleLine = true,
        )
    }
}
