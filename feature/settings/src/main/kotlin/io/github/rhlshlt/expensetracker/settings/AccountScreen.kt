package io.github.rhlshlt.expensetracker.settings

import android.app.Activity
import android.text.format.DateUtils
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.AccountException
import io.github.rhlshlt.expensetracker.data.AccountProblem
import io.github.rhlshlt.expensetracker.data.AccountRepository
import io.github.rhlshlt.expensetracker.data.AccountStatus
import io.github.rhlshlt.expensetracker.data.KeyStatus
import io.github.rhlshlt.expensetracker.data.SyncRepository
import io.github.rhlshlt.expensetracker.data.SyncState
import io.github.rhlshlt.expensetracker.data.SyncStatus
import io.github.rhlshlt.expensetracker.domain.RecoveryCode
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import io.github.rhlshlt.expensetracker.ui.RecoveryCodeField
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

enum class AccountMessage(internal val text: Int) {
    Offline(R.string.account_offline),
    Rejected(R.string.account_rejected),
    GoogleFailed(R.string.account_google_failed),
    NotACode(R.string.recovery_not_a_code),
    WrongCode(R.string.recovery_wrong),
    CodeSaved(R.string.recovery_saved),
}

/** The recovery code is only ever kept here, in memory, and is gone when the screen closes. */
data class AccountScreenState(
    val isBusy: Boolean = false,
    val message: AccountMessage? = null,
    /** Shown until the user proves it was written down. */
    val newCode: RecoveryCode? = null,
)

class AccountViewModel(private val repository: AccountRepository, private val sync: SyncRepository) : ViewModel() {

    val syncStatus: StateFlow<SyncStatus?> =
        sync.status.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val status: StateFlow<AccountStatus> =
        repository.status.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountStatus.Loading)
    private val mutableState = MutableStateFlow(AccountScreenState())
    val state: StateFlow<AccountScreenState> = mutableState.asStateFlow()

    fun signIn(result: GoogleResult) {
        when (result) {
            is GoogleResult.Token -> work { repository.signIn(result.idToken, result.nonce) }
            GoogleResult.Cancelled -> Unit
            GoogleResult.Failed -> mutableState.update { it.copy(message = AccountMessage.GoogleFailed) }
        }
    }

    fun checkKeys() = work { repository.checkKeys() }

    fun createCode() = mutableState.update { it.copy(newCode = RecoveryCode.create(), message = null) }

    fun forgetNewCode() = mutableState.update { it.copy(newCode = null) }

    fun saveCode() = work {
        repository.useNewCode(checkNotNull(mutableState.value.newCode))
        mutableState.update { it.copy(newCode = null, message = AccountMessage.CodeSaved) }
        sync.syncNow()
    }

    fun unlock(text: String) {
        val code = RecoveryCode.parse(text)
        if (code == null) {
            mutableState.update { it.copy(message = AccountMessage.NotACode) }
            return
        }
        work {
            if (repository.unlock(code)) {
                sync.syncNow()
            } else {
                mutableState.update { it.copy(message = AccountMessage.WrongCode) }
            }
        }
    }

    fun syncNow() = work { sync.syncNow() }

    fun signOut() = work { repository.signOut() }

    fun deleteAccount() = work { repository.deleteAccount() }

    private fun work(block: suspend () -> Unit) {
        if (mutableState.value.isBusy) return
        mutableState.update { it.copy(isBusy = true, message = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: AccountException) {
                val message = when (e.problem) {
                    AccountProblem.Offline -> AccountMessage.Offline
                    AccountProblem.Rejected -> AccountMessage.Rejected
                }
                mutableState.update { it.copy(message = message) }
            } finally {
                mutableState.update { it.copy(isBusy = false) }
            }
        }
    }
}

@Composable
fun AccountScreen(
    onClose: () -> Unit,
    askGoogle: suspend (Activity) -> GoogleResult = ::askGoogle,
    viewModel: AccountViewModel = koinViewModel(),
) {
    val status by viewModel.status.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val syncStatus by viewModel.syncStatus.collectAsStateWithLifecycle()

    ListScaffold(stringResource(R.string.account), onClose) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            state.message?.let {
                val isGood = it == AccountMessage.CodeSaved
                Text(
                    text = stringResource(it.text),
                    color = if (isGood) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (state.isBusy) CircularProgressIndicator()
            val newCode = state.newCode
            when (val current = status) {
                AccountStatus.Loading -> if (!state.isBusy) CircularProgressIndicator()
                AccountStatus.SignedOut -> SignIn(state.isBusy, askGoogle, viewModel::signIn)
                is AccountStatus.SignedIn -> {
                    Text(stringResource(R.string.account_signed_in, current.email))
                    when {
                        newCode != null -> NewCode(newCode, state.isBusy, viewModel)
                        current.keys == KeyStatus.Unknown -> CheckKeys(state.isBusy, viewModel::checkKeys)
                        current.keys == KeyStatus.NeedsNewCode -> Introduction(viewModel::createCode)
                        current.keys == KeyStatus.NeedsExistingCode -> ExistingCode(state.isBusy, viewModel::unlock)
                        else -> SyncCard(syncStatus, state.isBusy, viewModel::syncNow)
                    }
                    if (newCode == null) AccountActions(current.keys, state.isBusy, viewModel)
                }
            }
        }
    }
}

@Composable
private fun SyncCard(status: SyncStatus?, isBusy: Boolean, onSync: () -> Unit) {
    Text(stringResource(R.string.account_ready))
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(
                    when (status?.state) {
                        null, SyncState.Off, SyncState.Waiting -> R.string.sync_waiting
                        SyncState.Syncing -> R.string.sync_running
                        SyncState.Synced -> R.string.sync_done
                        SyncState.OtherAccount -> R.string.sync_other_account
                        SyncState.NeedsUpdate -> R.string.sync_needs_update
                    },
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            status?.lastSyncedAt?.let {
                val time = DateUtils.getRelativeDateTimeString(
                    LocalContext.current,
                    it,
                    DateUtils.MINUTE_IN_MILLIS,
                    DateUtils.WEEK_IN_MILLIS,
                    0,
                )
                Text(stringResource(R.string.sync_last, time), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    Button(onClick = onSync, Modifier.fillMaxWidth(), enabled = !isBusy) { Text(stringResource(R.string.sync_now)) }
}

@Composable
private fun SignIn(isBusy: Boolean, askGoogle: suspend (Activity) -> GoogleResult, onResult: (GoogleResult) -> Unit) {
    val activity = LocalActivity.current
    var isAsking by remember { mutableStateOf(false) }
    LaunchedEffect(isAsking) {
        if (isAsking && activity != null) onResult(askGoogle(activity))
        isAsking = false
    }
    Text(stringResource(R.string.account_intro))
    Text(stringResource(R.string.account_privacy), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Button(onClick = { isAsking = true }, Modifier.fillMaxWidth(), enabled = !isBusy && !isAsking) {
        Text(stringResource(R.string.account_google))
    }
}

@Composable
private fun CheckKeys(isBusy: Boolean, onCheck: () -> Unit) {
    LaunchedEffect(Unit) { onCheck() }
    if (!isBusy) OutlinedButton(onClick = onCheck) { Text(stringResource(R.string.try_again)) }
}

@Composable
private fun Introduction(onCreate: () -> Unit) {
    Text(stringResource(R.string.recovery_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.recovery_intro))
    Button(onClick = onCreate, Modifier.fillMaxWidth()) { Text(stringResource(R.string.recovery_show)) }
}

/** Saved only after two parts are typed back, because a code nobody wrote down protects nothing. */
@Composable
private fun NewCode(code: RecoveryCode, isBusy: Boolean, viewModel: AccountViewModel) {
    BlockScreenshots()
    var second by remember(code) { mutableStateOf("") }
    var fifth by remember(code) { mutableStateOf("") }
    var isWrong by remember(code) { mutableStateOf(false) }

    Text(stringResource(R.string.recovery_write_down), style = MaterialTheme.typography.titleLarge)
    Card(Modifier.fillMaxWidth()) {
        Text(
            text = code.groups.chunked(2).joinToString("\n") { it.joinToString("  ") },
            modifier = Modifier.padding(20.dp),
            style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace),
        )
    }
    Text(stringResource(R.string.recovery_warning), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.recovery_confirm))
    CodeField(stringResource(R.string.recovery_group, 2), second, { second = it }, isWrong)
    CodeField(stringResource(R.string.recovery_group, 5), fifth, { fifth = it }, isWrong)
    Button(
        onClick = {
            isWrong = !second.trim().equals(code.groups[1], true) || !fifth.trim().equals(code.groups[4], true)
            if (!isWrong) viewModel.saveCode()
        },
        modifier = Modifier.fillMaxWidth(),
        enabled = !isBusy,
    ) { Text(stringResource(R.string.recovery_done)) }
    TextButton(onClick = viewModel::forgetNewCode, enabled = !isBusy) { Text(stringResource(R.string.not_now)) }
}

@Composable
private fun ExistingCode(isBusy: Boolean, onUnlock: (String) -> Unit) {
    BlockScreenshots()
    var text by remember { mutableStateOf("") }
    Text(stringResource(R.string.recovery_enter_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.recovery_enter))
    RecoveryCodeField(stringResource(R.string.recovery_code), text, { text = it })
    Button(onClick = { onUnlock(text) }, Modifier.fillMaxWidth(), enabled = !isBusy && text.isNotBlank()) {
        Text(stringResource(R.string.recovery_unlock))
    }
    Text(stringResource(R.string.recovery_lost), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** One part of a new code, typed back as a check. */
@Composable
private fun CodeField(label: String, value: String, onChange: (String) -> Unit, isWrong: Boolean) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        supportingText = if (isWrong) {
            { Text(stringResource(R.string.recovery_mismatch)) }
        } else {
            null
        },
        isError = isWrong,
        // Password type keeps the keyboard from learning the code.
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
        ),
        singleLine = true,
    )
}

@Composable
private fun AccountActions(keys: KeyStatus, isBusy: Boolean, viewModel: AccountViewModel) {
    var isConfirmingDelete by remember { mutableStateOf(false) }
    if (keys == KeyStatus.Ready) {
        OutlinedButton(onClick = viewModel::createCode, Modifier.fillMaxWidth(), enabled = !isBusy) {
            Text(stringResource(R.string.recovery_new))
        }
    }
    OutlinedButton(onClick = viewModel::signOut, Modifier.fillMaxWidth(), enabled = !isBusy) {
        Text(stringResource(R.string.account_sign_out))
    }
    TextButton(onClick = { isConfirmingDelete = true }, Modifier.fillMaxWidth(), enabled = !isBusy) {
        Text(stringResource(R.string.account_delete), color = MaterialTheme.colorScheme.error)
    }
    if (isConfirmingDelete) {
        AlertDialog(
            onDismissRequest = { isConfirmingDelete = false },
            title = { Text(stringResource(R.string.account_delete_title)) },
            text = { Text(stringResource(R.string.account_delete_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        isConfirmingDelete = false
                        viewModel.deleteAccount()
                    },
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { isConfirmingDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/** A picture of the code would end up in the gallery, and often in the cloud. */
@Composable
private fun BlockScreenshots() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val wasBlocked = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (!wasBlocked) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}
