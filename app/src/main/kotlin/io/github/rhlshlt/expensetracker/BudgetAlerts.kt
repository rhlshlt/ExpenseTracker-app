package io.github.rhlshlt.expensetracker

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.PlanningRepository
import io.github.rhlshlt.expensetracker.domain.BudgetLevel
import io.github.rhlshlt.expensetracker.domain.BudgetProgress
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.domain.progress
import io.github.rhlshlt.expensetracker.personal.categoryName
import io.github.rhlshlt.expensetracker.settings.AppLock
import java.time.YearMonth
import kotlin.math.absoluteValue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import io.github.rhlshlt.expensetracker.ui.R as UiR

/**
 * Tells the user once when a budget is almost used up, and once more when it is exceeded.
 * [told] remembers the level of each budget this month. It holds no amounts, because it is not encrypted.
 */
class BudgetAlerts(
    private val context: Context,
    private val personal: PersonalRepository,
    private val planning: PlanningRepository,
    private val lock: AppLock,
    private val told: SharedPreferences,
    private val month: () -> YearMonth = YearMonth::now,
) {
    // The open app and the background work may check at the same time.
    private val mutex = Mutex()

    suspend fun check() = mutex.withLock {
        val manager = NotificationManagerCompat.from(context)
        // Nothing is remembered while notifications are off, so the news still arrives once they are on.
        if (!manager.areNotificationsEnabled()) return@withLock

        val thisMonth = month()
        val progress = planning.budgets(thisMonth).first().filter { it.amountPaise > 0 }.progress(personal.entries.first(), thisMonth)
        val categories = personal.categories.first().associateBy { it.id }
        val levels = mutableMapOf<String, Int>()
        for (item in progress) {
            val categoryId = item.budget.categoryId
            val name = if (categoryId == null) {
                context.getString(R.string.budget_alert_month)
            } else {
                categoryName(context, categories[categoryId] ?: continue)
            }
            val tag = categoryId ?: WHOLE_MONTH
            val before = told.getInt("$thisMonth|$tag", BudgetLevel.Fine.ordinal)
            val now = item.level.ordinal
            when {
                now > before -> show(manager, tag, name, item)
                // A refund or a higher budget made the earlier message wrong.
                now < before -> manager.cancel(tag, NOTIFICATION)
            }
            levels["$thisMonth|$tag"] = now
        }
        // Also forgets earlier months and removed budgets.
        told.edit {
            clear()
            for ((key, level) in levels) putInt(key, level)
        }
    }

    @SuppressLint("MissingPermission") // only called when notifications are enabled
    private fun show(manager: NotificationManagerCompat, tag: String, name: String, progress: BudgetProgress) {
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.budget_channel))
                .setDescription(context.getString(R.string.budget_channel_details))
                .build(),
        )
        val isOver = progress.level == BudgetLevel.Over
        val amount = formatRupees(progress.leftPaise.absoluteValue)
        val limit = formatRupees(progress.budget.amountPaise)
        fun builder() = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(UiR.drawable.ic_chart)
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
        val general = builder()
            .setContentTitle(context.getString(if (isOver) R.string.budget_alert_over_hidden else R.string.budget_alert_close_hidden))
        val details = builder()
            .setContentTitle(context.getString(if (isOver) R.string.budget_alert_over else R.string.budget_alert_close, name))
            .setContentText(context.getString(if (isOver) R.string.budget_alert_over_by else R.string.budget_alert_left, amount, limit))
            // Names and amounts stay off the lock screen.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(general.build())
        // With the app lock on, the details wait until the app is opened, as on the widget.
        manager.notify(tag, NOTIFICATION, (if (lock.settings.value.isOn) general else details).build())
    }

    private companion object {
        const val CHANNEL = "budgets"
        const val NOTIFICATION = 4
        const val WHOLE_MONTH = "month"
    }
}
