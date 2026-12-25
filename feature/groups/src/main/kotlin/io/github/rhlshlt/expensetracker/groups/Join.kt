package io.github.rhlshlt.expensetracker.groups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.AccountRepository
import io.github.rhlshlt.expensetracker.data.AccountStatus
import io.github.rhlshlt.expensetracker.data.GroupsRepository
import io.github.rhlshlt.expensetracker.data.InviteException
import io.github.rhlshlt.expensetracker.data.InvitePreview
import io.github.rhlshlt.expensetracker.data.InviteProblem
import io.github.rhlshlt.expensetracker.data.InviteRepository
import io.github.rhlshlt.expensetracker.data.KeyStatus
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.personal.ChipGroup
import io.github.rhlshlt.expensetracker.personal.ChoiceChip
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

data class JoinState(
    val isWorking: Boolean = true,
    val needsAccount: Boolean = false,
    val preview: InvitePreview? = null,
    val problem: InviteProblem? = null,
    /** Set once joined, to go on to choosing who the user is. */
    val joined: String? = null,
    /** Set once joined as the person a personal invitation was for: straight to the group. */
    val joinedAs: String? = null,
)

/** Opens the invitation in [link]. Nothing happens on the server until the user agrees. */
class JoinViewModel(private val link: String, private val invites: InviteRepository, accounts: AccountRepository) : ViewModel() {

    private val mutableState = MutableStateFlow(JoinState())
    val state: StateFlow<JoinState> = mutableState.asStateFlow()

    init {
        // Also after coming back from signing in.
        viewModelScope.launch {
            accounts.status.collect { status ->
                val needsCode = status is AccountStatus.SignedIn &&
                    (status.keys == KeyStatus.NeedsNewCode || status.keys == KeyStatus.NeedsExistingCode)
                when {
                    status == AccountStatus.Loading -> Unit
                    status == AccountStatus.SignedOut || needsCode -> {
                        // Invited people get an account even when the ordinary places are taken.
                        accounts.rememberInvitation(link)
                        mutableState.update { it.copy(isWorking = false, needsAccount = true) }
                    }
                    // Whether the key is on this phone is checked by trying.
                    mutableState.value.preview == null && !isLooking -> look()
                }
            }
        }
    }

    private var isLooking = false

    fun retry() = look()

    private fun look() {
        isLooking = true
        work {
            try {
                val preview = invites.preview(link)
                mutableState.update { it.copy(preview = preview, needsAccount = false) }
            } finally {
                isLooking = false
            }
        }
    }

    fun join() = work {
        val preview = mutableState.value.preview
        val groupId = invites.join(link)
        val memberId = preview?.forMemberId
        if (memberId != null) {
            invites.claim(groupId, memberId, preview.forName.orEmpty())
            mutableState.update { it.copy(joinedAs = groupId) }
        } else {
            mutableState.update { it.copy(joined = groupId) }
        }
    }

    private fun work(block: suspend () -> Unit) {
        mutableState.update { it.copy(isWorking = true, problem = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: InviteException) {
                mutableState.update { it.copy(problem = e.problem, needsAccount = e.problem == InviteProblem.NotSignedIn) }
            } finally {
                mutableState.update { it.copy(isWorking = false) }
            }
        }
    }
}

@Composable
fun JoinScreen(
    link: String,
    onClose: () -> Unit,
    onSignIn: () -> Unit,
    onJoined: (String) -> Unit,
    onOpenGroup: (String) -> Unit,
) {
    val viewModel = koinViewModel<JoinViewModel> { parametersOf(link) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.joined) { state.joined?.let(onJoined) }
    LaunchedEffect(state.joinedAs) { state.joinedAs?.let(onOpenGroup) }

    ListScaffold(stringResource(R.string.join_title), onClose) {
        Column(Modifier.padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val preview = state.preview
            when {
                state.isWorking -> CircularProgressIndicator()
                state.needsAccount -> {
                    Text(stringResource(R.string.join_sign_in))
                    Button(onClick = onSignIn, Modifier.fillMaxWidth()) { Text(stringResource(R.string.join_sign_in_button)) }
                }
                state.problem != null -> {
                    ProblemText(checkNotNull(state.problem))
                    if (state.problem == InviteProblem.Offline) {
                        OutlinedButton(onClick = viewModel::retry) { Text(stringResource(R.string.try_again)) }
                    }
                }
                preview != null && preview.isMember -> {
                    Text(stringResource(R.string.join_already, preview.groupName), style = MaterialTheme.typography.titleLarge)
                    Button(onClick = { onOpenGroup(preview.groupId) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.join_open)) }
                }
                preview != null && preview.forName != null -> {
                    val forName = preview.forName.orEmpty()
                    Text(preview.groupName, style = MaterialTheme.typography.headlineMedium)
                    if (preview.from.isNotBlank()) Text(stringResource(R.string.join_from, preview.from))
                    Text(stringResource(R.string.join_as_question, preview.groupName, forName), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.join_explain), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = viewModel::join, Modifier.fillMaxWidth()) { Text(stringResource(R.string.join_as_button, forName)) }
                    OutlinedButton(onClick = onClose, Modifier.fillMaxWidth()) { Text(stringResource(R.string.join_not_me)) }
                }
                preview != null -> {
                    Text(preview.groupName, style = MaterialTheme.typography.headlineMedium)
                    if (preview.from.isNotBlank()) Text(stringResource(R.string.join_from, preview.from))
                    Text(stringResource(R.string.join_explain), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = viewModel::join, Modifier.fillMaxWidth()) { Text(stringResource(R.string.join_button)) }
                    OutlinedButton(onClick = onClose, Modifier.fillMaxWidth()) { Text(stringResource(R.string.join_not_now)) }
                }
            }
        }
    }
}

data class WhoState(
    val groupName: String = "",
    /** People the group added by name, who have not joined with the app. */
    val choices: List<Member> = emptyList(),
    /** Null for "someone else", a new person. */
    val chosen: String? = null,
    val name: String = "",
    val isLoaded: Boolean = false,
    /** The group has not reached this phone after a while. It still loads if it comes. */
    val isMissing: Boolean = false,
    val isWorking: Boolean = false,
    val problem: InviteProblem? = null,
    val isDone: Boolean = false,
)

private const val MISSING_AFTER = 5_000L

class WhoViewModel(
    private val groupId: String,
    private val groups: GroupsRepository,
    private val invites: InviteRepository,
) : ViewModel() {

    private val mutableState = MutableStateFlow(WhoState())
    val state: StateFlow<WhoState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            fun List<io.github.rhlshlt.expensetracker.domain.Group>.ours() = find { it.id == groupId }
            val group = withTimeoutOrNull(MISSING_AFTER) { groups.groups.first { it.ours() != null } }?.ours()
                ?: run {
                    mutableState.update { it.copy(isMissing = true) }
                    checkNotNull(groups.groups.first { it.ours() != null }.ours())
                }
            val choices = group.members.filter { it.isActive && !it.hasAccount && !it.isMe }
            val name = invites.myNameOrEmpty()
            // Often the person who invited added this one by the same name.
            val guess = choices.find { it.name.trim().equals(name.trim(), ignoreCase = true) }
                ?: choices.find { it.name.substringBefore(' ').equals(name.substringBefore(' '), ignoreCase = true) }
            mutableState.update {
                it.copy(groupName = group.name, choices = choices, chosen = guess?.id, name = guess?.name ?: name, isLoaded = true)
            }
        }
    }

    private suspend fun InviteRepository.myNameOrEmpty() = try {
        myName()
    } catch (_: InviteException) {
        ""
    }

    fun choose(id: String?) = mutableState.update { state ->
        state.copy(chosen = id, name = state.choices.find { it.id == id }?.name ?: state.name)
    }

    fun setName(name: String) = mutableState.update { it.copy(name = name.take(40)) }

    fun save() {
        val state = mutableState.value
        if (state.isWorking || state.name.isBlank()) return
        mutableState.update { it.copy(isWorking = true, problem = null) }
        viewModelScope.launch {
            try {
                invites.claim(groupId, state.chosen, state.name)
                mutableState.update { it.copy(isDone = true) }
            } catch (e: InviteException) {
                mutableState.update { it.copy(problem = e.problem) }
            } finally {
                mutableState.update { it.copy(isWorking = false) }
            }
        }
    }
}

@Composable
fun WhoScreen(groupId: String, onClose: () -> Unit, onDone: () -> Unit) {
    val viewModel = koinViewModel<WhoViewModel> { parametersOf(groupId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.isDone) { if (state.isDone) onDone() }

    ListScaffold(stringResource(R.string.who_title), onClose) {
        if (!state.isLoaded) {
            if (state.isMissing) MissingGroup()
            return@ListScaffold
        }
        Column(Modifier.padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.who_intro, state.groupName))
            state.problem?.let { ProblemText(it) }
            ChipGroup(stringResource(R.string.who_choose)) {
                for (member in state.choices) ChoiceChip(member.name, member.id == state.chosen, { viewModel.choose(member.id) })
                ChoiceChip(stringResource(R.string.who_new), state.chosen == null, { viewModel.choose(null) })
            }
            OutlinedTextField(
                value = state.name,
                onValueChange = viewModel::setName,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.who_name)) },
                supportingText = { Text(stringResource(R.string.who_name_details)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                singleLine = true,
            )
            Button(onClick = viewModel::save, Modifier.fillMaxWidth(), enabled = !state.isWorking && state.name.isNotBlank()) {
                Text(stringResource(R.string.who_save))
            }
        }
    }
}
