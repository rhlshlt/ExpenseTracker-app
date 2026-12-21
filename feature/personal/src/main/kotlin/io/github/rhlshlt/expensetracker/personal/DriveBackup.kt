package io.github.rhlshlt.expensetracker.personal

import android.app.Activity
import android.app.PendingIntent
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.BackupException
import io.github.rhlshlt.expensetracker.data.BackupInfo
import io.github.rhlshlt.expensetracker.data.BackupProblem
import io.github.rhlshlt.expensetracker.data.DriveBackup
import io.github.rhlshlt.expensetracker.data.DriveBackupRepository
import io.github.rhlshlt.expensetracker.data.DriveException
import io.github.rhlshlt.expensetracker.data.DriveProblem
import io.github.rhlshlt.expensetracker.data.DriveState
import io.github.rhlshlt.expensetracker.data.DriveStatus
import io.github.rhlshlt.expensetracker.domain.RecoveryCode
import io.github.rhlshlt.expensetracker.ui.RecoveryCodeField
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

enum class DriveMessage(internal val text: Int, internal val isGood: Boolean = false) {
    Saved(R.string.drive_saved, isGood = true),
    NothingThere(R.string.drive_nothing),
    Offline(R.string.drive_offline),
    NoPermission(R.string.drive_no_permission),
    Rejected(R.string.drive_rejected),
    Full(R.string.drive_full),
    NoAccount(R.string.drive_no_account),
    NotACode(R.string.drive_not_a_code),
    WrongCode(R.string.drive_wrong_code),
    Damaged(R.string.drive_damaged),
    TooNew(R.string.backup_too_new),
    Failed(R.string.backup_file_failed),
}

/** The recovery code is only kept here, in memory, like a password. */
data class DriveScreenState(
    val isWorking: Boolean = false,
    val message: DriveMessage? = null,
    /** Google's own question, to be shown by the screen. */
    val question: PendingIntent? = null,
    val backups: List<DriveBackup> = emptyList(),
    /** The backup that only opens with the recovery code. */
    val lockedId: String? = null,
    val code: String = "",
    /** A checked backup that the user still has to confirm. */
    val checked: BackupInfo? = null,
)

class DriveBackupViewModel(private val repository: DriveBackupRepository) : ViewModel() {

    private enum class Action { Save, Find }

    private val mutableState = MutableStateFlow(DriveScreenState())
    val state: StateFlow<DriveScreenState> = mutableState.asStateFlow()
    val status: StateFlow<DriveStatus?> = repository.status.stateIn(viewModelScope, whileVisible, null)

    /** What the user wanted when Google asked its question. */
    private var waiting: Action? = null

    /** Turns weekly backups on, or makes one right now if they already are. */
    fun save() = start(Action.Save)

    fun find() = start(Action.Find)

    fun onQuestionShown() = mutableState.update { it.copy(question = null) }

    fun onAnswer(isAllowed: Boolean) {
        val action = waiting ?: return
        waiting = null
        if (isAllowed) work { perform(action) } else show(DriveMessage.NoPermission)
    }

    fun turnOff() = work { repository.turnOff() }

    fun changeCode(text: String) = mutableState.update { it.copy(code = text) }

    fun check(id: String) = work {
        mutableState.update { it.copy(lockedId = null) }
        try {
            check(id, null)
        } catch (e: DriveException) {
            if (e.problem != DriveProblem.NeedsCode) throw e
            mutableState.update { it.copy(lockedId = id) }
        }
    }

    fun checkWithCode() {
        val id = mutableState.value.lockedId ?: return
        val code = RecoveryCode.parse(mutableState.value.code)
        if (code == null) show(DriveMessage.NotACode) else work { check(id, code) }
    }

    fun onCheckedShown() = mutableState.update { it.copy(checked = null) }

    private suspend fun check(id: String, code: RecoveryCode?) {
        val info = repository.prepareRestore(id, code)
        mutableState.update { it.copy(checked = info, lockedId = null, code = "") }
    }

    private fun start(action: Action) = work {
        val question = repository.permission()
        if (question == null) {
            perform(action)
        } else {
            waiting = action
            mutableState.update { it.copy(question = question) }
        }
    }

    private suspend fun perform(action: Action) {
        when (action) {
            Action.Save -> {
                repository.turnOn()
                show(DriveMessage.Saved)
            }
            Action.Find -> {
                val found = repository.backups()
                mutableState.update { it.copy(backups = found, lockedId = null) }
                if (found.isEmpty()) show(DriveMessage.NothingThere)
            }
        }
    }

    private fun show(message: DriveMessage) = mutableState.update { it.copy(message = message) }

    private fun work(block: suspend () -> Unit) {
        if (mutableState.value.isWorking) return
        mutableState.update { it.copy(isWorking = true, message = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: DriveException) {
                show(e.problem.message)
            } catch (e: BackupException) {
                show(
                    when (e.problem) {
                        BackupProblem.WrongPasswordOrFile -> DriveMessage.Damaged
                        BackupProblem.TooNew -> DriveMessage.TooNew
                        BackupProblem.FileFailed -> DriveMessage.Failed
                    },
                )
            } finally {
                mutableState.update { it.copy(isWorking = false) }
            }
        }
    }
}

private val DriveProblem.message: DriveMessage
    get() = when (this) {
        DriveProblem.Offline -> DriveMessage.Offline
        DriveProblem.NeedsPermission -> DriveMessage.NoPermission
        DriveProblem.Rejected -> DriveMessage.Rejected
        DriveProblem.DriveFull -> DriveMessage.Full
        DriveProblem.NoAccount -> DriveMessage.NoAccount
        DriveProblem.NeedsCode, DriveProblem.WrongCode -> DriveMessage.WrongCode
    }

/** The Google Drive part of the backup screen. */
@Composable
internal fun DriveSection(onChecked: (BackupInfo) -> Unit, viewModel: DriveBackupViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        viewModel.onAnswer(it.resultCode == Activity.RESULT_OK)
    }
    LaunchedEffect(state.question) {
        state.question?.let {
            viewModel.onQuestionShown()
            ask.launch(IntentSenderRequest.Builder(it).build())
        }
    }
    LaunchedEffect(state.checked) {
        state.checked?.let {
            onChecked(it)
            viewModel.onCheckedShown()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.drive_intro))
        StatusText(status)
        if (state.isWorking) CircularProgressIndicator()
        state.message?.let {
            Text(
                text = stringResource(it.text),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = if (it.isGood) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.titleMedium,
            )
        }
        val isOn = status?.state == DriveState.On || status?.state == DriveState.NeedsPermission
        if (status != null && status?.state != DriveState.NoAccount) {
            Button(viewModel::save, Modifier.fillMaxWidth(), enabled = !state.isWorking) {
                Text(
                    stringResource(
                        when (status?.state) {
                            DriveState.On -> R.string.drive_save_now
                            DriveState.NeedsPermission -> R.string.drive_allow
                            else -> R.string.drive_turn_on
                        },
                    ),
                )
            }
        }
        OutlinedButton(viewModel::find, Modifier.fillMaxWidth(), enabled = !state.isWorking) {
            Text(stringResource(R.string.drive_find))
        }
        for (backup in state.backups) {
            TextButton({ viewModel.check(backup.id) }, Modifier.fillMaxWidth(), enabled = !state.isWorking) {
                Text(stringResource(R.string.drive_restore, dateAndTime(backup.savedAt.toEpochMilli())))
            }
        }
        if (state.lockedId != null) CodeForm(state, viewModel)
        if (isOn) {
            TextButton(viewModel::turnOff, enabled = !state.isWorking) { Text(stringResource(R.string.drive_turn_off)) }
        }
    }
}

@Composable
private fun StatusText(status: DriveStatus?) {
    val text = when (status?.state) {
        null -> return
        DriveState.NoAccount -> R.string.drive_no_account
        DriveState.Off -> R.string.drive_off
        DriveState.On -> R.string.drive_on
        DriveState.NeedsPermission -> R.string.drive_needs_permission
    }
    Text(
        text = stringResource(text),
        color = if (status.state == DriveState.NeedsPermission) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.titleSmall,
    )
    status.lastSavedAt?.let { Text(stringResource(R.string.drive_last, dateAndTime(it))) }
}

@Composable
private fun CodeForm(state: DriveScreenState, viewModel: DriveBackupViewModel) {
    Text(stringResource(R.string.drive_needs_code))
    RecoveryCodeField(stringResource(R.string.drive_code), state.code, viewModel::changeCode)
    Button(viewModel::checkWithCode, Modifier.fillMaxWidth().padding(bottom = 8.dp), enabled = !state.isWorking && state.code.isNotBlank()) {
        Text(stringResource(R.string.drive_open))
    }
}

@Composable
private fun dateAndTime(time: Long): String = DateUtils.formatDateTime(
    LocalContext.current,
    time,
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
)
