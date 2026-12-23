package io.github.rhlshlt.expensetracker

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.rhlshlt.expensetracker.data.DatabaseKeyLostException
import io.github.rhlshlt.expensetracker.data.DriveBackupRepository
import io.github.rhlshlt.expensetracker.data.PlanningRepository
import io.github.rhlshlt.expensetracker.data.SyncRepository
import io.github.rhlshlt.expensetracker.domain.RecurringRule
import io.github.rhlshlt.expensetracker.domain.formatRupees
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** Once a day: adds automatic entries and reminds the user about the ones that need an answer. */
class DailyWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters), KoinComponent {

    private val planning: PlanningRepository by inject()
    private val sync: SyncRepository by inject()
    private val drive: DriveBackupRepository by inject()
    private val budgets: BudgetAlerts by inject()
    private val loans: LoanReminders by inject()

    override suspend fun doWork(): Result {
        try {
            val today = LocalDate.now()
            planning.addAutomaticEntries(today)
            val due = planning.rules.first().filter { !it.addAutomatically && it.isDue(today) }
            if (due.isNotEmpty()) remind(applicationContext, due)
            loans.check(today)
            sync.syncNow() // also keeps the free server from being paused as unused
            drive.backUpIfDue()
            if (drive.shouldTellAboutPermission()) askForDrive(applicationContext)
            budgets.check()
            SpendingWidget().updateAll(applicationContext)
        } catch (_: DatabaseKeyLostException) {
            // The app explains this when it is opened. Trying again would not help.
        }
        return Result.success()
    }

    companion object {
        private val REMINDER_TIME: LocalTime = LocalTime.of(9, 0)

        /** Android may run it somewhat later than [REMINDER_TIME] to save battery. */
        fun schedule(context: Context) {
            val now = LocalDateTime.now()
            val today = now.toLocalDate().atTime(REMINDER_TIME)
            val first = if (today.isAfter(now)) today else today.plusDays(1)
            val request = PeriodicWorkRequestBuilder<DailyWorker>(Duration.ofDays(1))
                .setInitialDelay(Duration.between(now, first))
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork("daily", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}

private const val CHANNEL = "recurring"
private const val REMINDER_ID = 1
private const val BACKUP_CHANNEL = "backup"
private const val BACKUP_ID = 2

internal fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
    context,
    0,
    Intent(context, MainActivity::class.java),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

/** Without this, backups would stop and nobody would notice until one is needed. */
@SuppressLint("MissingPermission") // areNotificationsEnabled() is false without the permission
private fun askForDrive(context: Context) {
    val manager = NotificationManagerCompat.from(context)
    if (!manager.areNotificationsEnabled()) return

    manager.createNotificationChannel(
        NotificationChannelCompat.Builder(BACKUP_CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
            .setName(context.getString(R.string.backup_channel))
            .build(),
    )
    val details = context.getString(R.string.backup_paused_message)
    manager.notify(
        BACKUP_ID,
        NotificationCompat.Builder(context, BACKUP_CHANNEL)
            .setSmallIcon(UiR.drawable.ic_calendar)
            .setContentTitle(context.getString(R.string.backup_paused))
            .setContentText(details)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build(),
    )
}

@SuppressLint("MissingPermission") // areNotificationsEnabled() is false without the permission
private fun remind(context: Context, due: List<RecurringRule>) {
    val manager = NotificationManagerCompat.from(context)
    if (!manager.areNotificationsEnabled()) return

    manager.createNotificationChannel(
        NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
            .setName(context.getString(R.string.reminder_channel))
            .build(),
    )
    val count = context.resources.getQuantityString(R.plurals.reminder_title, due.size, due.size)
    val details = due.joinToString("\n") { "${it.title}: ${formatRupees(it.amountPaise)}" }
    fun builder() = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(UiR.drawable.ic_calendar)
        .setContentTitle(count)

    manager.notify(
        REMINDER_ID,
        builder()
            .setContentText(details)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            // Names and amounts stay off the lock screen.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(builder().build())
            .build(),
    )
}
