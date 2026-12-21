package io.github.rhlshlt.expensetracker.groups

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import io.github.rhlshlt.expensetracker.data.GroupsRepository
import io.github.rhlshlt.expensetracker.domain.GroupLedger
import io.github.rhlshlt.expensetracker.domain.GroupMode
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.personal.RoundIcon
import io.github.rhlshlt.expensetracker.personal.categoryIcon
import io.github.rhlshlt.expensetracker.ui.EmptyState
import io.github.rhlshlt.expensetracker.ui.TitledScreen
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.koin.compose.viewmodel.koinViewModel
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** Every group with its money worked out. */
internal fun GroupsRepository.ledgers(): Flow<List<GroupLedger>> =
    combine(groups, expenses, settlements) { groups, expenses, settlements ->
        val expensesByGroup = expenses.groupBy { it.groupId }
        val settlementsByGroup = settlements.groupBy { it.groupId }
        groups.map { GroupLedger(it, expensesByGroup[it.id].orEmpty(), settlementsByGroup[it.id].orEmpty()) }
    }

/** How long to keep working after the screen goes away, so rotating the phone does not reload. */
internal val whileVisible = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000)

class GroupsViewModel(repository: GroupsRepository) : ViewModel() {
    /** Null while loading. */
    val groups: StateFlow<List<GroupLedger>?> = repository.ledgers().stateIn(viewModelScope, whileVisible, null)
}

@Composable
fun GroupsScreen(
    onOpen: (String) -> Unit,
    onAdd: () -> Unit,
    onJoin: (String) -> Unit,
    viewModel: GroupsViewModel = koinViewModel(),
) {
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun scan() {
        scope.launch {
            val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
            // Cancelling, or a phone without Google's scanner, simply leaves the screen as it was.
            val text = try {
                GmsBarcodeScanning.getClient(context, options).startScan().await().rawValue
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (text != null) onJoin(text)
        }
    }

    TitledScreen(
        title = stringResource(R.string.groups_title),
        action = {
            IconButton(onClick = onAdd) { Icon(painterResource(UiR.drawable.ic_add), stringResource(R.string.group_add)) }
        },
    ) {
        val loaded = groups ?: return@TitledScreen
        if (loaded.isEmpty()) {
            EmptyState(
                icon = UiR.drawable.ic_groups,
                title = stringResource(R.string.groups_empty_title),
                message = stringResource(R.string.groups_empty_message),
            )
            Button(onClick = onAdd, Modifier.fillMaxWidth()) { Text(stringResource(R.string.group_create)) }
            OutlinedButton(onClick = ::scan, Modifier.fillMaxWidth()) { Text(stringResource(R.string.join_scan)) }
            return@TitledScreen
        }
        Column {
            Text(
                text = stringResource(R.string.groups_overall),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleMedium,
            )
            BalanceText(loaded.sumOf { it.myBalance }, isLarge = true)
        }
        val isShared = loaded.any { ledger ->
            !ledger.group.isLeft && ledger.group.members.any { !it.isMe && it.isActive && it.hasAccount }
        }
        if (isShared) AskToNotify()
        Column { for (ledger in loaded) GroupRow(ledger, onClick = { onOpen(ledger.group.id) }) }
        TextButton(onClick = ::scan) { Text(stringResource(R.string.join_scan)) }
    }
}

@Composable
private fun GroupRow(ledger: GroupLedger, onClick: () -> Unit) {
    val group = ledger.group
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 72.dp)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIcon(categoryIcon(group.icon), MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            val count = group.members.count { it.isActive }
            Text(group.name, style = MaterialTheme.typography.titleMedium)
            Text(
                text = if (group.isLeft) stringResource(R.string.group_left) else pluralStringResource(R.plurals.group_people, count, count),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (group.mode == GroupMode.Tracking) {
                Text(stringResource(R.string.group_spent, formatRupees(ledger.totalPaise)), style = MaterialTheme.typography.bodyMedium)
            } else {
                BalanceText(ledger.myBalance)
            }
        }
    }
}

/** Says who owes in words, so it never depends on a colour or a sign alone. */
@Composable
internal fun BalanceText(paise: Long, isLarge: Boolean = false) {
    Text(
        text = when {
            paise > 0 -> stringResource(R.string.balance_owed, formatRupees(paise))
            paise < 0 -> stringResource(R.string.balance_owe, formatRupees(abs(paise)))
            else -> stringResource(R.string.balance_settled)
        },
        color = when {
            paise > 0 -> MaterialTheme.colorScheme.primary
            paise < 0 -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurface
        },
        style = if (isLarge) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge,
    )
}

@Composable
internal fun memberName(member: Member?): String = when {
    member == null -> stringResource(R.string.member_unknown)
    member.isMe -> stringResource(R.string.you)
    else -> member.name
}

/**
 * Asked once, when the user first shares a group with someone else who uses the app. Without it,
 * changes still show up whenever the app is opened.
 */
@Composable
private fun AskToNotify() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("notifications", Context.MODE_PRIVATE) }
    var isAnswered by remember { mutableStateOf(preferences.getBoolean(ASKED, false)) }
    var isAllowed by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    fun answer() {
        preferences.edit { putBoolean(ASKED, true) }
        isAnswered = true
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        isAllowed = granted
        answer()
    }
    if (isAllowed || isAnswered) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.notify_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.notify_details))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text(stringResource(R.string.notify_allow)) }
                TextButton(onClick = ::answer) { Text(stringResource(R.string.notify_later)) }
            }
        }
    }
}

private const val ASKED = "asked-for-groups"
