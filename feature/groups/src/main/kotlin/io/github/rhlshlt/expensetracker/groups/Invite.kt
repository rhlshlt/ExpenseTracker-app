package io.github.rhlshlt.expensetracker.groups

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.PersistableBundle
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.set
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import io.github.rhlshlt.expensetracker.data.InviteException
import io.github.rhlshlt.expensetracker.data.InviteProblem
import io.github.rhlshlt.expensetracker.data.InviteRepository
import io.github.rhlshlt.expensetracker.ui.ListScaffold
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

data class InviteState(
    val link: String? = null,
    val isWorking: Boolean = false,
    val problem: InviteProblem? = null,
    val isStopped: Boolean = false,
)

/** Invites anyone, or with [memberId] only that person the group added by name. */
class InviteViewModel(private val groupId: String, private val memberId: String?, private val invites: InviteRepository) : ViewModel() {

    private val mutableState = MutableStateFlow(InviteState())
    val state: StateFlow<InviteState> = mutableState.asStateFlow()

    fun create() = work {
        val link = invites.create(groupId, memberId)
        mutableState.update { it.copy(link = link, isStopped = false) }
    }

    fun stopAll() = work {
        invites.stopAll(groupId)
        mutableState.update { it.copy(link = null, isStopped = true) }
    }

    private fun work(block: suspend () -> Unit) {
        if (mutableState.value.isWorking) return
        mutableState.update { it.copy(isWorking = true, problem = null, isStopped = false) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: InviteException) {
                mutableState.update { it.copy(problem = e.problem) }
            } finally {
                mutableState.update { it.copy(isWorking = false) }
            }
        }
    }
}

@Composable
fun InviteScreen(groupId: String, groupName: String, onClose: () -> Unit, memberId: String? = null, memberName: String? = null) {
    val viewModel = koinViewModel<InviteViewModel>(key = "invite-$groupId-$memberId") {
        parametersOf(*listOfNotNull(groupId, memberId).toTypedArray())
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val title = if (memberName != null) stringResource(R.string.invite_person_title, memberName) else stringResource(R.string.invite_title)
    ListScaffold(title, onClose) {
        Column(Modifier.padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.invite_intro))
            if (memberName != null) Text(stringResource(R.string.invite_person_rules, memberName), style = MaterialTheme.typography.titleSmall)
            state.problem?.let { ProblemText(it) }
            if (state.isStopped) Text(stringResource(R.string.invite_stopped), color = MaterialTheme.colorScheme.primary)
            val link = state.link
            when {
                state.isWorking -> CircularProgressIndicator()
                link == null -> Button(onClick = viewModel::create, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.invite_create))
                }
                else -> {
                    QrCode(link, stringResource(R.string.invite_qr))
                    val message = stringResource(R.string.invite_message, groupName, link)
                    Button(onClick = { share(context, message) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.invite_share)) }
                    val subject = stringResource(R.string.invite_email_subject, groupName)
                    OutlinedButton(onClick = { email(context, subject, message) }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.invite_email))
                    }
                    OutlinedButton(onClick = { copy(context, link) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.invite_copy)) }
                    if (memberName == null) Text(stringResource(R.string.invite_rules), style = MaterialTheme.typography.titleSmall)
                }
            }
            if (memberName == null) {
                TextButton(onClick = viewModel::stopAll, enabled = !state.isWorking) { Text(stringResource(R.string.invite_stop)) }
            }
        }
    }
}

@Composable
internal fun ProblemText(problem: InviteProblem, @StringRes notAdmin: Int = R.string.invite_not_admin) {
    Text(
        text = stringResource(
            when (problem) {
                InviteProblem.NotValid -> R.string.invite_not_valid
                InviteProblem.Offline -> R.string.invite_offline
                InviteProblem.NotSignedIn -> R.string.invite_sign_in
                InviteProblem.NotAdmin -> notAdmin
                InviteProblem.NotSynced -> R.string.invite_not_synced
                InviteProblem.TooMany -> R.string.invite_too_many
                InviteProblem.LastAdmin -> R.string.member_last_admin
                InviteProblem.Rejected -> R.string.invite_rejected
            },
        ),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.titleMedium,
    )
}

/** Black on white in both themes, because scanners read that best. */
@Composable
private fun QrCode(text: String, description: String) {
    val image = remember(text) { qrBitmap(text).asImageBitmap() }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Image(
            bitmap = image,
            contentDescription = description,
            modifier = Modifier
                .size(240.dp)
                .background(Color.White, RoundedCornerShape(12.dp))
                .padding(12.dp),
            filterQuality = FilterQuality.None,
        )
    }
}

private fun qrBitmap(text: String): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
    val bitmap = createBitmap(matrix.width, matrix.height)
    for (y in 0 until matrix.height) {
        for (x in 0 until matrix.width) bitmap[x, y] = if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return bitmap
}

/** Opens the user's own email app, so the invitation comes from their own address and costs nothing. */
private fun email(context: Context, subject: String, message: String) {
    val mail = Intent(Intent.ACTION_SENDTO, "mailto:".toUri())
        .putExtra(Intent.EXTRA_SUBJECT, subject)
        .putExtra(Intent.EXTRA_TEXT, message)
    context.startActivity(Intent.createChooser(mail, null))
}

private fun share(context: Context, message: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message)
    context.startActivity(Intent.createChooser(send, null))
}

/** Marked as sensitive, so Android does not show it in the preview after copying. */
private fun copy(context: Context, link: String) {
    val clip = ClipData.newPlainText("", link)
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}
