package io.github.rhlshlt.expensetracker.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.rhlshlt.expensetracker.ui.ListScaffold

/** Explains what Android's notification access is used for before sending the user there. */
@Composable
fun MessageDetectionScreen(isAllowed: () -> Boolean, onOpenAccess: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    fun canNotify() = NotificationManagerCompat.from(context).areNotificationsEnabled()
    var isOn by remember { mutableStateOf(isAllowed()) }
    var isAudible by remember { mutableStateOf(canNotify()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isAudible = canNotify() }
    // Both are changed in Android's settings, so look again after coming back.
    LifecycleResumeEffect(Unit) {
        isOn = isAllowed()
        isAudible = canNotify()
        onPauseOrDispose {}
    }

    ListScaffold(stringResource(R.string.detection), onClose) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = stringResource(if (isOn) R.string.detection_on else R.string.detection_off),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(stringResource(R.string.detection_intro))
            Text(stringResource(R.string.detection_privacy))
            if (isOn) {
                if (!isAudible) {
                    Text(stringResource(R.string.detection_needs_notifications), color = MaterialTheme.colorScheme.error)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Button(onClick = { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text(stringResource(R.string.detection_allow_notifications))
                        }
                    }
                }
                OutlinedButton(onClick = onOpenAccess) { Text(stringResource(R.string.detection_turn_off)) }
            } else {
                Button(onClick = onOpenAccess) { Text(stringResource(R.string.detection_turn_on)) }
            }
        }
    }
}
