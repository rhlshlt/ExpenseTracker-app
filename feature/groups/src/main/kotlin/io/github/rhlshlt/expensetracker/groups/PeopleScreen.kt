package io.github.rhlshlt.expensetracker.groups

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.GroupsRepository
import io.github.rhlshlt.expensetracker.data.InviteException
import io.github.rhlshlt.expensetracker.data.InviteProblem
import io.github.rhlshlt.expensetracker.data.InviteRepository
import io.github.rhlshlt.expensetracker.data.MembersRepository
import io.github.rhlshlt.expensetracker.data.OpenInvite
import io.github.rhlshlt.expensetracker.domain.Group
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** What is known from the server, which needs a connection. Null until it answered. */
data class PeopleExtras(
    val admins: Set<String>? = null,
    /** Only for admins. */
    val invites: List<OpenInvite>? = null,
    val isWorking: Boolean = false,
    val problem: InviteProblem? = null,
)

data class PeopleState(val group: Group, val extras: PeopleExtras) {
    /** Guests with a personal invitation that still works. */
    val invited: Set<String> get() = extras.invites.orEmpty().mapNotNull { it.forMemberId }.toSet()
}

/** Who is in a group, and the invitations that are open. */
class PeopleViewModel(
    private val groupId: String,
    groups: GroupsRepository,
    private val invites: InviteRepository,
    private val members: MembersRepository,
) : ViewModel() {

    private val extras = MutableStateFlow(PeopleExtras())

    /** Null while loading, and if the group is gone. */
    val state: StateFlow<PeopleState?> = combine(groups.groups, extras) { all, extras ->
        all.find { it.id == groupId }?.let { PeopleState(it, extras) }
    }.stateIn(viewModelScope, whileVisible, null)

    /** Asks the server again, as when the screen opens. */
    fun refresh(isAdmin: Boolean) = work {
        val admins = members.admins(groupId)
        val open = if (isAdmin) invites.open(groupId) else null
        extras.update { it.copy(admins = admins, invites = open) }
    }

    fun setAdmin(memberId: String, isAdmin: Boolean, iAmAdmin: Boolean) = work {
        members.setAdmin(groupId, memberId, isAdmin)
        val admins = members.admins(groupId)
        extras.update { it.copy(admins = admins) }
        refreshInvites(iAmAdmin)
    }

    fun stop(inviteId: String) = work {
        invites.stop(groupId, inviteId)
        refreshInvites(true)
    }

    private suspend fun refreshInvites(isAdmin: Boolean) {
        val open = if (isAdmin) invites.open(groupId) else null
        extras.update { it.copy(invites = open) }
    }

    private fun work(block: suspend () -> Unit) {
        if (extras.value.isWorking) return
        extras.update { it.copy(isWorking = true, problem = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: InviteException) {
                extras.update { it.copy(problem = e.problem) }
            } finally {
                extras.update { it.copy(isWorking = false) }
            }
        }
    }
}

@Composable
fun PeopleScreen(
    groupId: String,
    onClose: () -> Unit,
    onInvite: (memberId: String?, memberName: String?) -> Unit,
) {
    val viewModel = koinViewModel<PeopleViewModel> { parametersOf(groupId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val loaded = state
    // The group's own role decides what to ask for. Also again after coming back from inviting.
    val isAdmin = loaded?.group?.isAdmin == true
    LaunchedEffect(loaded != null, isAdmin) { if (loaded != null) viewModel.refresh(isAdmin) }

    ListScaffold(stringResource(R.string.people_title), onClose) {
        if (loaded == null) return@ListScaffold
        val group = loaded.group
        Column(Modifier.padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            loaded.extras.problem?.let { ProblemText(it) }
            if (!isAdmin) Text(stringResource(R.string.people_not_admin), color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (member in group.members.filter { it.isActive }) {
                PersonRow(member, loaded, isAdmin, onInvite, viewModel)
                HorizontalDivider()
            }
            val former = group.members.filter { !it.isActive }
            if (former.isNotEmpty()) {
                Heading(stringResource(R.string.people_left))
                for (member in former) Text(memberName(member), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (isAdmin && !group.isLeft) {
                Button(onClick = { onInvite(null, null) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.people_invite_new)) }
                OpenInvites(loaded, viewModel)
            }
        }
    }
}

@Composable
private fun PersonRow(
    member: Member,
    state: PeopleState,
    isAdmin: Boolean,
    onInvite: (String?, String?) -> Unit,
    viewModel: PeopleViewModel,
) {
    val admins = state.extras.admins
    val isMemberAdmin = admins?.contains(member.id) == true
    val label = when {
        member.hasAccount && isMemberAdmin -> stringResource(R.string.people_admin)
        member.hasAccount || member.isMe -> stringResource(R.string.people_member)
        member.id in state.invited -> stringResource(R.string.people_invited)
        else -> stringResource(R.string.people_guest)
    }
    val shownName = memberName(member)
    val inviteLabel = stringResource(if (member.id in state.invited) R.string.people_invite_again_for else R.string.people_invite_for_label, member.name)
    val adminLabel = stringResource(if (isMemberAdmin) R.string.people_not_admin_for else R.string.people_make_admin_for, shownName)
    fun actionFor() = if (!member.hasAccount && !member.isMe) inviteLabel else adminLabel
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(shownName, style = MaterialTheme.typography.bodyLarge)
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        if (!isAdmin || state.group.isLeft || state.extras.isWorking) return@Row
        when {
            // Screen readers hear whose button it is, not just "Invite".
            !member.hasAccount && !member.isMe -> TextButton(
                onClick = { onInvite(member.id, member.name) },
                modifier = Modifier.semantics { contentDescription = actionFor() },
            ) {
                Text(stringResource(if (member.id in state.invited) R.string.people_invite_again else R.string.people_invite))
            }
            // Roles are only offered once the server said who has them.
            admins != null && member.hasAccount -> TextButton(
                onClick = { viewModel.setAdmin(member.id, !isMemberAdmin, isAdmin) },
                modifier = Modifier.semantics { contentDescription = actionFor() },
            ) {
                Text(stringResource(if (isMemberAdmin) R.string.people_not_admin_button else R.string.people_make_admin))
            }
        }
    }
}

@Composable
private fun OpenInvites(state: PeopleState, viewModel: PeopleViewModel) {
    val invites = state.extras.invites ?: return
    Heading(stringResource(R.string.people_open_invites))
    if (invites.isEmpty()) {
        Text(stringResource(R.string.people_no_invites), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val context = LocalContext.current
    for (invite in invites) {
        val who = invite.forMemberId?.let { id -> state.group.members.find { it.id == id }?.name }
        val until = DateUtils.formatDateTime(context, invite.expiresAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (who != null) stringResource(R.string.people_invite_for, who) else stringResource(R.string.people_invite_anyone))
                Text(
                    stringResource(R.string.people_invite_left, invite.usesLeft, until),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            val stopLabel = stringResource(R.string.people_stop_for, who ?: stringResource(R.string.people_invite_anyone))
            TextButton(
                onClick = { viewModel.stop(invite.id) },
                enabled = !state.extras.isWorking,
                modifier = Modifier.semantics { contentDescription = stopLabel },
            ) {
                Text(stringResource(R.string.people_stop))
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text = text,
        modifier = Modifier.semantics { heading() },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.titleSmall,
    )
}
