package io.github.rhlshlt.expensetracker.personal

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.BackupException
import io.github.rhlshlt.expensetracker.data.BackupInfo
import io.github.rhlshlt.expensetracker.data.BackupProblem
import io.github.rhlshlt.expensetracker.data.BackupRepository
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

/**
 * Passwords live only here, in memory. They are never written to saved state, because Android
 * stores that outside the encrypted database.
 */
data class BackupState(
    val lastSaved: LocalDate? = null,
    val newPassword: String = "",
    val repeatedPassword: String = "",
    val restorePassword: String = "",
    val isPasswordVisible: Boolean = false,
    val showPasswordProblem: Boolean = false,
    val isWorking: Boolean = false,
    val message: Message? = null,
    /** A checked backup waiting for the user to confirm. */
    val found: BackupInfo? = null,
    val shouldRestart: Boolean = false,
) {
    sealed interface Message {
        data class Saved(val info: BackupInfo) : Message
        data class Failed(val problem: BackupProblem) : Message
    }

    val isTooShort: Boolean get() = newPassword.length < MIN_PASSWORD
    val isDifferent: Boolean get() = newPassword != repeatedPassword

    companion object {
        const val MIN_PASSWORD = 8
    }
}

class BackupViewModel(private val repository: BackupRepository) : ViewModel() {

    private val mutableState = MutableStateFlow(BackupState(lastSaved = repository.lastSaved))
    val state: StateFlow<BackupState> = mutableState.asStateFlow()

    fun change(update: (BackupState) -> BackupState) = mutableState.update(update)

    /** True if the password can be used. Otherwise the screen explains why not. */
    fun checkNewPassword(): Boolean {
        val isGood = mutableState.value.run { !isTooShort && !isDifferent }
        change { it.copy(showPasswordProblem = !isGood, message = null) }
        return isGood
    }

    fun save(open: () -> OutputStream?) = work {
        val info = repository.save(openOrFail(open), it.newPassword)
        change { state ->
            state.copy(
                message = BackupState.Message.Saved(info),
                lastSaved = repository.lastSaved,
                newPassword = "",
                repeatedPassword = "",
            )
        }
    }

    fun check(open: () -> InputStream?) = work {
        val info = repository.prepareRestore(openOrFail(open), it.restorePassword)
        change { state -> state.copy(found = info) }
    }

    fun confirmRestore() = work {
        repository.confirmRestore()
        change { it.copy(found = null, shouldRestart = true) }
    }

    fun cancelRestore() = work {
        repository.cancelRestore()
        change { it.copy(found = null) }
    }

    private fun work(block: suspend (BackupState) -> Unit) {
        if (mutableState.value.isWorking) return
        change { it.copy(isWorking = true, message = null) }
        viewModelScope.launch {
            try {
                block(mutableState.value)
            } catch (e: BackupException) {
                change { it.copy(message = BackupState.Message.Failed(e.problem)) }
            } finally {
                change { it.copy(isWorking = false) }
            }
        }
    }

    private fun <T : Any> openOrFail(open: () -> T?): T = try {
        open()
    } catch (e: java.io.IOException) {
        throw BackupException(BackupProblem.FileFailed, e)
    } catch (e: SecurityException) {
        throw BackupException(BackupProblem.FileFailed, e)
    } ?: throw BackupException(BackupProblem.FileFailed)
}

@Composable
fun BackupScreen(onClose: () -> Unit, onRestart: () -> Unit, viewModel: BackupViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val files = LocalContext.current.contentResolver
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(FILE_TYPE)) { uri ->
        if (uri != null) viewModel.save { files.openOutputStream(uri, "wt") }
    }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.check { files.openInputStream(uri) }
    }
    LaunchedEffect(state.shouldRestart) { if (state.shouldRestart) onRestart() }

    ListScaffold(stringResource(R.string.backup), onClose) {
        Heading(stringResource(R.string.drive_title))
        DriveSection(onChecked = { info -> viewModel.change { it.copy(found = info) } })

        Heading(stringResource(R.string.backup_save_title))
        Text(stringResource(R.string.backup_intro))
        val last = state.lastSaved?.let { dayLabel(it) } ?: stringResource(R.string.backup_never)
        Text(stringResource(R.string.backup_last, last), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)

        if (state.isWorking) CircularProgressIndicator(Modifier.padding(vertical = 16.dp))
        state.message?.let { ResultText(it) }
        SaveForm(state, viewModel::change)
        Button(
            onClick = { if (viewModel.checkNewPassword()) create.launch("expense-tracker-${LocalDate.now()}.backup") },
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            enabled = !state.isWorking,
        ) { Text(stringResource(R.string.backup_save)) }

        Heading(stringResource(R.string.backup_restore_title))
        Text(stringResource(R.string.backup_restore_intro), color = MaterialTheme.colorScheme.onSurfaceVariant)
        PasswordField(
            label = stringResource(R.string.backup_restore_password),
            value = state.restorePassword,
            onChange = { text -> viewModel.change { it.copy(restorePassword = text) } },
            isVisible = state.isPasswordVisible,
        )
        OutlinedButton(
            onClick = { choose.launch(arrayOf("*/*")) },
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            enabled = !state.isWorking && state.restorePassword.isNotEmpty(),
        ) { Text(stringResource(R.string.backup_choose)) }
    }
    state.found?.let { ConfirmRestore(it, viewModel::confirmRestore, viewModel::cancelRestore) }
}

@Composable
private fun SaveForm(state: BackupState, onChange: ((BackupState) -> BackupState) -> Unit) {
    val short = pluralStringResource(R.plurals.backup_password_short, BackupState.MIN_PASSWORD, BackupState.MIN_PASSWORD)
    PasswordField(
        label = stringResource(R.string.backup_password),
        value = state.newPassword,
        onChange = { text -> onChange { it.copy(newPassword = text) } },
        isVisible = state.isPasswordVisible,
        problem = short.takeIf { state.showPasswordProblem && state.isTooShort },
    )
    PasswordField(
        label = stringResource(R.string.backup_password_repeat),
        value = state.repeatedPassword,
        onChange = { text -> onChange { it.copy(repeatedPassword = text) } },
        isVisible = state.isPasswordVisible,
        problem = stringResource(R.string.backup_password_different)
            .takeIf { state.showPasswordProblem && !state.isTooShort && state.isDifferent },
    )
    TextButton(onClick = { onChange { it.copy(isPasswordVisible = !it.isPasswordVisible) } }) {
        Text(stringResource(if (state.isPasswordVisible) R.string.password_hide else R.string.password_show))
    }
    Text(stringResource(R.string.backup_password_warning), style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun PasswordField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    isVisible: Boolean,
    problem: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        label = { Text(label) },
        supportingText = problem?.let { { Text(it) } },
        isError = problem != null,
        visualTransformation = if (isVisible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        singleLine = true,
    )
}

@Composable
private fun ResultText(message: BackupState.Message) {
    val isProblem = message is BackupState.Message.Failed
    Text(
        text = when (message) {
            is BackupState.Message.Saved ->
                pluralStringResource(R.plurals.backup_saved, message.info.entryCount, message.info.entryCount)
            is BackupState.Message.Failed -> stringResource(
                when (message.problem) {
                    BackupProblem.WrongPasswordOrFile -> R.string.backup_wrong
                    BackupProblem.TooNew -> R.string.backup_too_new
                    BackupProblem.FileFailed -> R.string.backup_file_failed
                },
            )
        },
        modifier = Modifier
            .padding(vertical = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        color = if (isProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
private fun ConfirmRestore(info: BackupInfo, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val count = pluralStringResource(R.plurals.filter_results, info.entryCount, info.entryCount)
    val newest = info.newestEntry?.let { stringResource(R.string.backup_newest, dayLabel(it)) }.orEmpty()
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.backup_confirm_title)) },
        text = { Text(stringResource(R.string.backup_confirm_message, "$count$newest")) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.backup_confirm)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Heading(text: String) {
    Row(Modifier.padding(top = 24.dp, bottom = 4.dp)) {
        Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    }
}

/** A general type, so that every storage app offers to save and open the file. */
private const val FILE_TYPE = "application/octet-stream"
