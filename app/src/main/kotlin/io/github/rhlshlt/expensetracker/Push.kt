package io.github.rhlshlt.expensetracker

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import io.github.rhlshlt.expensetracker.data.DatabaseKeyLostException
import io.github.rhlshlt.expensetracker.data.GroupNews
import io.github.rhlshlt.expensetracker.data.NewsListener
import io.github.rhlshlt.expensetracker.data.PushRepository
import io.github.rhlshlt.expensetracker.data.SyncRepository
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.settings.AppLock
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import io.github.rhlshlt.expensetracker.ui.R as UiR

/**
 * The app's place in the Firebase project. The test version and the final app each have their own ID.
 * None of these values is secret: they are in every
 * copy of the app. Set here rather than with Google's build plugin, which would need one more file.
 */
internal object Firebase {
    fun start(context: Context) {
        if (FirebaseApp.getApps(context).isNotEmpty()) return
        FirebaseApp.initializeApp(
            context,
            FirebaseOptions.Builder()
                .setProjectId("expense-tracker-517617")
                .setGcmSenderId("1086655899569")
                .setApplicationId(context.getString(R.string.firebase_app_id))
                .setApiKey("AIzaSyA8Hiz2PfeSLDrhwypCIDyOayNWZMZfTBs")
                .build(),
        )
    }

    /** Tells the server where to reach this phone. Without a connection it is tried at the next start. */
    suspend fun register(push: PushRepository) {
        try {
            push.register(FirebaseMessaging.getInstance().token.await())
        } catch (_: Exception) {
            // No Google Play services, or no connection. Changes still arrive when the app opens.
        }
    }
}

/** Receives Firebase's messages. They say only which group changed, so the phone syncs to see what. */
class PushService : FirebaseMessagingService(), KoinComponent {
    private val push: PushRepository by inject()

    override fun onNewToken(token: String) {
        MainScope().launch { push.register(token) }
    }

    override fun onMessageReceived(message: RemoteMessage) = SyncWorker.runSoon(applicationContext)
}

/** One sync, as soon as there is a connection. */
class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters), KoinComponent {
    private val sync: SyncRepository by inject()
    private val budgets: BudgetAlerts by inject()

    override suspend fun doWork(): Result {
        try {
            sync.syncNow()
            budgets.check() // a shared expense counts towards them too
        } catch (_: DatabaseKeyLostException) {
            // The app explains this when it is opened.
        }
        return Result.success()
    }

    companion object {
        fun runSoon(context: Context) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            // A message during a sync gets one more sync afterwards, not a lost one.
            WorkManager.getInstance(context).enqueueUniqueWork("push-sync", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}

/** Words what other members did, one notification for each group. */
class GroupNotifications(private val context: Context, private val lock: AppLock) : NewsListener {

    @SuppressLint("MissingPermission") // areNotificationsEnabled() is false without the permission
    override suspend fun show(news: List<GroupNews>) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.groups_channel))
                .setDescription(context.getString(R.string.groups_channel_details))
                .build(),
        )
        for ((groupId, items) in news.groupBy { it.groupId }) {
            val groupName = items.first().groupName
            val lines = items.map(::line)
            val changed = context.getString(R.string.group_changed, groupName)
            fun builder() = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(UiR.drawable.ic_groups)
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .setGroup(GROUP)
            val details = builder()
                .setContentTitle(groupName)
                .setContentText(lines.last())
                .setStyle(NotificationCompat.InboxStyle().also { style -> lines.takeLast(MAX_LINES).forEach(style::addLine) })
                .setNumber(lines.size)
                // Names and amounts stay off the lock screen.
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(builder().setContentTitle(changed).build())
            // With the app lock on, the details wait until the app is opened, as on the widget.
            val shown = if (lock.settings.value.isOn) builder().setContentTitle(changed) else details
            manager.notify(groupId, NOTIFICATION, shown.build())
        }
    }

    private fun line(news: GroupNews): String {
        val who = news.who.ifBlank { context.getString(R.string.news_someone) }
        val title = news.title.ifBlank { context.getString(R.string.news_untitled) }
        val amount = formatRupees(news.paise)
        return when (news.kind) {
            GroupNews.Kind.Added -> context.getString(R.string.news_added, who, title, amount)
            GroupNews.Kind.Settled ->
                if (news.isToMe) context.getString(R.string.news_paid_you, who, amount) else context.getString(R.string.news_paid, who, title, amount)
            GroupNews.Kind.Commented -> context.getString(R.string.news_commented, who, title, news.comment)
            GroupNews.Kind.Changed ->
                context.getString(if (news.isPayment) R.string.news_changed_payment else R.string.news_changed, who, title)
            GroupNews.Kind.Deleted ->
                context.getString(if (news.isPayment) R.string.news_deleted_payment else R.string.news_deleted, who, title)
            GroupNews.Kind.Restored ->
                context.getString(if (news.isPayment) R.string.news_restored_payment else R.string.news_restored, who, title)
        }
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private companion object {
        const val CHANNEL = "groups"
        const val GROUP = "groups"
        const val NOTIFICATION = 3
        const val MAX_LINES = 6
    }
}
