package io.github.rhlshlt.expensetracker.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.rhlshlt.expensetracker.domain.PIN_LENGTH
import io.github.rhlshlt.expensetracker.domain.isCompletePin
import io.github.rhlshlt.expensetracker.domain.isObviousPin
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import java.time.Duration
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** Asks Android for a fingerprint or face. Calls back only after it was recognised. */
typealias AskFingerprint = (onSuccess: () -> Unit) -> Unit

/** Covers everything while the app is locked. [askFingerprint] is null if the phone has none set up. */
@Composable
fun LockScreen(lock: AppLock, askFingerprint: AskFingerprint?) {
    val settings by lock.settings.collectAsStateWithLifecycle()
    val ask = askFingerprint.takeIf { settings.useFingerprint }
    LaunchedEffect(ask != null) { ask?.invoke(lock::unlockWithFingerprint) }

    PinPrompt(
        title = stringResource(R.string.lock_title),
        lock = lock,
        onPin = lock::unlock,
        onCorrect = {},
        onFingerprint = ask?.let { { it(lock::unlockWithFingerprint) } },
    )
}

@Composable
private fun PinPrompt(
    title: String,
    lock: AppLock,
    onPin: suspend (String) -> PinResult,
    onCorrect: () -> Unit,
    onFingerprint: (() -> Unit)?,
) {
    // Never in saved state, which Android keeps outside the encrypted database.
    var pin by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<PinResult?>(null) }
    var wait by remember { mutableStateOf(lock.remainingWait()) }
    var isChecking by remember { mutableStateOf(false) }
    var showsHelp by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(result) {
        wait = lock.remainingWait()
        while (wait > Duration.ZERO) {
            delay(1_000)
            wait = lock.remainingWait()
        }
    }
    // With a fingerprint, Android's own window comes first and the keyboard would only get in the way.
    LaunchedEffect(Unit) { if (onFingerprint == null) focus.requestFocus() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            painter = painterResource(UiR.drawable.ic_lock),
            contentDescription = null,
            modifier = Modifier
                .padding(top = 48.dp)
                .size(48.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        PinField(
            label = stringResource(R.string.pin),
            value = pin,
            onChange = { text ->
                pin = text
                if (isCompletePin(text) && !isChecking) {
                    isChecking = true
                    scope.launch {
                        val checked = onPin(text)
                        pin = ""
                        isChecking = false
                        result = checked
                        if (checked == PinResult.Correct) onCorrect()
                    }
                }
            },
            modifier = Modifier.focusRequester(focus),
            enabled = wait <= Duration.ZERO,
        )
        val problem = when {
            wait > Duration.ZERO -> stringResource(R.string.pin_wait, wait.toText())
            else -> (result as? PinResult.Wrong)?.let {
                pluralStringResource(R.plurals.pin_wrong, it.triesLeft, it.triesLeft)
            }
        }
        if (problem != null) {
            Text(
                text = problem,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        if (onFingerprint != null) {
            OutlinedButton(onClick = onFingerprint) { Text(stringResource(R.string.use_fingerprint)) }
        }
        TextButton(onClick = { showsHelp = !showsHelp }) { Text(stringResource(R.string.pin_forgot)) }
        if (showsHelp) Text(stringResource(R.string.pin_forgot_help), textAlign = TextAlign.Center)
    }
}

/** "45 s" under a minute, otherwise whole minutes rounded up. */
@Composable
private fun Duration.toText(): String {
    val seconds = (toMillis() + 999) / 1_000
    return if (seconds < 60) {
        stringResource(R.string.seconds, seconds.toInt())
    } else {
        stringResource(R.string.minutes, ((seconds + 59) / 60).toInt())
    }
}

@Composable
private fun PinField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    problem: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { text -> if (text.length <= PIN_LENGTH && text.all { it in '0'..'9' }) onChange(text) },
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(label) },
        supportingText = problem?.let { { Text(it) } },
        isError = problem != null,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        singleLine = true,
    )
}

private enum class Change { NewPin, TurnOff }

@Composable
fun LockSettingsScreen(lock: AppLock, askFingerprint: AskFingerprint?, onClose: () -> Unit) {
    val settings by lock.settings.collectAsStateWithLifecycle()
    var change by remember { mutableStateOf<Change?>(null) }
    var isConfirmed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun finish() {
        change = null
        isConfirmed = false
    }

    ListScaffold(stringResource(R.string.lock), onClose = { if (change == null) onClose() else finish() }) {
        val wanted = change
        when {
            !settings.isOn -> {
                Text(stringResource(R.string.lock_intro), Modifier.padding(bottom = 12.dp))
                NewPinForm(stringResource(R.string.lock_turn_on)) { pin -> scope.launch { lock.setPin(pin) } }
            }
            wanted == null -> LockOptions(
                settings = settings,
                hasFingerprint = askFingerprint != null,
                lock = lock,
                onChangePin = { change = Change.NewPin },
                onTurnOff = { change = Change.TurnOff },
            )
            // Someone holding an unlocked phone must not be able to change the lock.
            !isConfirmed -> {
                val onConfirmed = {
                    if (wanted == Change.TurnOff) {
                        lock.turnOff()
                        finish()
                    } else {
                        isConfirmed = true
                    }
                }
                val ask = askFingerprint.takeIf { settings.useFingerprint }
                PinConfirmation(lock, onConfirmed, ask?.let { { it(onConfirmed) } })
            }
            else -> NewPinForm(stringResource(R.string.save)) { pin ->
                scope.launch {
                    lock.setPin(pin)
                    finish()
                }
            }
        }
    }
}

@Composable
private fun PinConfirmation(lock: AppLock, onConfirmed: () -> Unit, onFingerprint: (() -> Unit)?) {
    var pin by remember { mutableStateOf("") }
    var isWrong by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.lock_confirm))
        PinField(
            label = stringResource(R.string.pin_current),
            value = pin,
            onChange = { text ->
                pin = text
                if (isCompletePin(text)) {
                    scope.launch {
                        isWrong = lock.check(text) != PinResult.Correct
                        pin = ""
                        if (!isWrong) onConfirmed()
                    }
                }
            },
            problem = stringResource(R.string.pin_not_accepted).takeIf { isWrong && pin.isEmpty() },
        )
        if (onFingerprint != null) {
            OutlinedButton(onClick = onFingerprint) { Text(stringResource(R.string.use_fingerprint)) }
        }
    }
}

@Composable
private fun NewPinForm(action: String, onSave: (String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var showsProblems by remember { mutableStateOf(false) }
    val isGood = isCompletePin(pin) && !isObviousPin(pin)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PinField(
            label = stringResource(R.string.pin_new),
            value = pin,
            onChange = { pin = it },
            problem = when {
                !showsProblems || isGood -> null
                !isCompletePin(pin) -> stringResource(R.string.pin_incomplete)
                else -> stringResource(R.string.pin_obvious)
            },
        )
        PinField(
            label = stringResource(R.string.pin_repeat),
            value = repeated,
            onChange = { repeated = it },
            problem = stringResource(R.string.pin_different).takeIf { showsProblems && isGood && pin != repeated },
        )
        Text(stringResource(R.string.pin_forgot_help), style = MaterialTheme.typography.bodyMedium)
        Button(
            onClick = { if (isGood && pin == repeated) onSave(pin) else showsProblems = true },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(action) }
    }
}

@Composable
private fun LockOptions(
    settings: LockSettings,
    hasFingerprint: Boolean,
    lock: AppLock,
    onChangePin: () -> Unit,
    onTurnOff: () -> Unit,
) {
    Text(stringResource(R.string.lock_is_on), style = MaterialTheme.typography.titleMedium)
    if (hasFingerprint) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(settings.useFingerprint, role = Role.Switch, onValueChange = lock::setUseFingerprint)
                .heightIn(min = 64.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.use_fingerprint), Modifier.weight(1f))
            Switch(checked = settings.useFingerprint, onCheckedChange = null)
        }
    }
    Text(
        text = stringResource(R.string.lock_delay),
        modifier = Modifier
            .padding(top = 12.dp)
            .semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
    for (delay in LockDelay.entries) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectable(settings.delay == delay, role = Role.RadioButton, onClick = { lock.setDelay(delay) })
                .heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = settings.delay == delay, onClick = null)
            Text(stringResource(delay.label))
        }
    }
    OutlinedButton(onClick = onChangePin, Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text(stringResource(R.string.pin_change))
    }
    TextButton(onClick = onTurnOff, Modifier.fillMaxWidth()) { Text(stringResource(R.string.lock_turn_off)) }
}
