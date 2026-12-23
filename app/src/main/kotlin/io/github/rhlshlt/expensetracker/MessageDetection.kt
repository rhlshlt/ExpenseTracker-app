package io.github.rhlshlt.expensetracker

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import io.github.rhlshlt.expensetracker.data.DatabaseKeyLostException
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.domain.BankMessage
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.domain.isPaymentAlert
import io.github.rhlshlt.expensetracker.domain.readBankMessage
import io.github.rhlshlt.expensetracker.settings.AppLock
import java.time.Duration
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import io.github.rhlshlt.expensetracker.ui.R as UiR

/**
 * Android tells this service about each new notification, also while the app is closed, once the user
 * allows it in Android's settings. Everything that is not from the messages app is dropped unread.
 * Notifications that were already there are never looked at.
 */
class MessageListener : NotificationListenerService(), KoinComponent {
    private val detector: MessageDetector by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != Telephony.Sms.getDefaultSmsPackage(this)) return
        val texts = newTexts(sbn.notification, sbn.postTime)
        if (texts.isNotEmpty()) scope.launch { detector.check(texts) }
    }

    /** Android sometimes stops the service to save memory. This asks for it back. */
    override fun onListenerDisconnected() = requestRebind(ComponentName(this, MessageListener::class.java))

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

/** A conversation's notification repeats earlier messages, so only those that just arrived count. */
internal fun newTexts(notification: Notification, postedAt: Long): List<String> {
    if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return emptyList()
    val conversation = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
    if (conversation != null) {
        return conversation.messages
            .filter { it.timestamp >= postedAt - JUST_NOW.toMillis() }
            .mapNotNull { it.text?.toString() }
    }
    val extras = notification.extras
    val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT)
    return listOfNotNull(text?.toString())
}

private val JUST_NOW = Duration.ofMinutes(5)

/** Asks whether to add a payment that a new message tells about. Never adds anything itself. */
class MessageDetector(
    private val context: Context,
    private val personal: PersonalRepository,
    private val lock: AppLock,
    /** Remembers which messages were dealt with, by fingerprint and never by text. */
    private val seen: SharedPreferences,
    private val today: () -> LocalDate = LocalDate::now,
) {
    private val mutex = Mutex()

    suspend fun check(texts: List<String>) = mutex.withLock {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return@withLock
        for (text in texts) {
            val message = readBankMessage(text, today())
            // Stricter than for a message the user picked: friends write about money as well.
            if (message.amountPaise == null || message.type == null) continue
            if (message.lastDigits == null && !isPaymentAlert(text)) continue
            val known = seen.getString(SEEN, null).orEmpty().split(',').filter { it.isNotEmpty() }
            if (message.id in known || isAdded(message.id)) continue
            // The user may open it days later.
            ask(manager, message.copy(date = message.date ?: today()))
            seen.edit { putString(SEEN, (known + message.id).takeLast(MAX_SEEN).joinToString(",")) }
        }
    }

    private suspend fun isAdded(id: String): Boolean = try {
        personal.entries.first().any { it.id == id }
    } catch (_: DatabaseKeyLostException) {
        true // the app explains this when it is opened, and nothing can be added until then
    }

    @SuppressLint("MissingPermission") // only called when notifications are enabled
    private fun ask(manager: NotificationManagerCompat, message: BankMessage) {
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.detection_channel))
                .setDescription(context.getString(R.string.detection_channel_details))
                .build(),
        )
        val amount = formatRupees(message.amountPaise ?: return)
        val title = when {
            message.type != EntryType.Expense -> context.getString(R.string.detection_received, amount)
            message.merchant.isEmpty() -> context.getString(R.string.detection_spent, amount)
            else -> context.getString(R.string.detection_spent_at, amount, message.merchant)
        }
        fun builder() = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(UiR.drawable.ic_add)
            .setContentText(context.getString(R.string.detection_tap))
            .setContentIntent(openForm(message))
            .setAutoCancel(true)
        val general = builder().setContentTitle(context.getString(R.string.detection_hidden))
        val details = builder()
            .setContentTitle(title)
            // Names and amounts stay off the lock screen.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(general.build())
        // With the app lock on, the details wait until the app is opened, as on the widget.
        manager.notify(message.id, NOTIFICATION, (if (lock.settings.value.isOn) general else details).build())
    }

    private fun openForm(message: BankMessage): PendingIntent = PendingIntent.getActivity(
        context,
        message.id.hashCode(),
        foundMessageIntent(context, message),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private companion object {
        const val CHANNEL = "bank-messages"
        const val NOTIFICATION = 5
        const val SEEN = "seen"
        const val MAX_SEEN = 50
    }
}

private const val ACTION_FOUND_MESSAGE = "io.github.rhlshlt.expensetracker.FOUND_MESSAGE"

/** Carries only what was found, not the message. */
internal fun foundMessageIntent(context: Context, message: BankMessage): Intent =
    Intent(context, MainActivity::class.java)
        .setAction(ACTION_FOUND_MESSAGE)
        .putExtra("id", message.id)
        .putExtra("type", message.type?.name)
        .putExtra("paise", message.amountPaise ?: 0)
        .putExtra("merchant", message.merchant)
        .putExtra("digits", message.lastDigits)
        .putExtra("date", message.date?.toEpochDay() ?: 0)

// It becomes the ID of the entry, and the server accepts nothing else.
private val UUID_FORMAT = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

/** Null for any other intent, and for one that another app made up badly. */
internal fun foundMessage(intent: Intent): BankMessage? {
    if (intent.action != ACTION_FOUND_MESSAGE) return null
    val type = EntryType.entries.find { it.name == intent.getStringExtra("type") && it != EntryType.Transfer } ?: return null
    return BankMessage(
        id = intent.getStringExtra("id")?.takeIf { UUID_FORMAT.matches(it) } ?: return null,
        type = type,
        amountPaise = intent.getLongExtra("paise", 0).takeIf { it > 0 } ?: return null,
        merchant = intent.getStringExtra("merchant").orEmpty(),
        lastDigits = intent.getStringExtra("digits"),
        date = intent.getLongExtra("date", 0).takeIf { it in 1..LocalDate.now().toEpochDay() }?.let(LocalDate::ofEpochDay),
    )
}

/** Android's own switch is the only one, so the app can never show something else than what is true. */
internal object MessageAccess {
    private fun service(context: Context) = ComponentName(context, MessageListener::class.java)

    /** False in versions that leave the service out of their manifest. */
    fun isOffered(context: Context): Boolean = try {
        context.packageManager.getServiceInfo(service(context), 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    fun isAllowed(context: Context): Boolean =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    fun openSettings(context: Context) {
        val list = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return context.startActivity(list)
        val details = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, service(context).flattenToString())
        try {
            context.startActivity(details)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(list)
        }
    }
}
