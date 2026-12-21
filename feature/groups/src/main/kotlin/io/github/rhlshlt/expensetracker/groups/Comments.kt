package io.github.rhlshlt.expensetracker.groups

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.GroupsRepository
import io.github.rhlshlt.expensetracker.domain.Comment
import io.github.rhlshlt.expensetracker.domain.Member
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** One comment as shown: [author] is null when it is the user's own. */
data class CommentLine(val id: String, val author: Member?, val text: String, val at: Long, val isMine: Boolean)

data class CommentsState(
    val lines: List<CommentLine> = emptyList(),
    val draft: String = "",
    /** Nobody can write in a group the user left. */
    val canWrite: Boolean = false,
)

class CommentsViewModel(private val groupId: String, private val recordId: String, private val groups: GroupsRepository) : ViewModel() {

    private val draft = MutableStateFlow("")

    val state: StateFlow<CommentsState> =
        combine(groups.comments(recordId), groups.groups, draft) { comments, allGroups, draft ->
            val group = allGroups.find { it.id == groupId }
            val members = group?.members.orEmpty().associateBy { it.id }
            CommentsState(
                lines = comments.map {
                    val isMine = it.memberId == group?.me?.id
                    CommentLine(it.id, members[it.memberId].takeIf { !isMine }, it.text, it.at, isMine)
                },
                draft = draft,
                canWrite = group != null && !group.isLeft && group.me != null,
            )
        }.stateIn(viewModelScope, whileVisible, CommentsState())

    fun setDraft(text: String) = draft.update { text.take(Comment.MAX_LENGTH) }

    fun send() {
        val text = draft.value
        if (text.isBlank()) return
        draft.value = ""
        viewModelScope.launch { groups.addComment(groupId, recordId, text) }
    }

    fun remove(id: String) {
        viewModelScope.launch { groups.removeComment(id) }
    }
}

/** The conversation about an expense, under its details. */
@Composable
fun Comments(groupId: String, recordId: String) {
    val viewModel = koinViewModel<CommentsViewModel>(key = "comments-$recordId") { parametersOf(groupId, recordId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.comments),
            modifier = Modifier.semantics { heading() },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleSmall,
        )
        if (state.lines.isEmpty()) {
            Text(stringResource(R.string.comments_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        for (line in state.lines) CommentRow(line, onRemove = { viewModel.remove(line.id) })
        if (state.canWrite) {
            OutlinedTextField(
                value = state.draft,
                onValueChange = viewModel::setDraft,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.comment_write)) },
                trailingIcon = {
                    if (state.draft.isNotBlank()) {
                        IconButton(onClick = viewModel::send) {
                            Icon(painterResource(UiR.drawable.ic_send), stringResource(R.string.comment_send))
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { viewModel.send() }),
            )
        }
    }
}

@Composable
private fun CommentRow(line: CommentLine, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            val who = if (line.isMine) stringResource(R.string.you) else memberName(line.author)
            val time = DateUtils.getRelativeTimeSpanString(line.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
            Text("$who · $time", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text(line.text, style = MaterialTheme.typography.bodyLarge)
        }
        if (line.isMine) {
            IconButton(onClick = onRemove) {
                Icon(painterResource(UiR.drawable.ic_close), stringResource(R.string.comment_remove))
            }
        }
    }
}
