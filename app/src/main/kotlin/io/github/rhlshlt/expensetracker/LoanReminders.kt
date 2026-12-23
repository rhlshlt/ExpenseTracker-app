package io.github.rhlshlt.expensetracker

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import io.github.rhlshlt.expensetracker.data.LoansRepository
import io.github.rhlshlt.expensetracker.domain.Loan
import io.github.rhlshlt.expensetracker.domain.LoanSide
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.domain.reminderStage
import io.github.rhlshlt.expensetracker.settings.AppLock
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import io.github.rhlshlt.expensetracker.ui.R as UiR

/**
 * Reminds the user on the day borrowed or lent money is due, and once more a few days later.
 * [told] remembers what was said. It holds no names or amounts, because it is not encrypted.
 */
class LoanReminders(
    private val context: Context,
    private val loans: LoansRepository,
    private val lock: AppLock,
    private val told: SharedPreferences,
) {
    suspend fun check(today: LocalDate) {
        val manager = NotificationManagerCompat.from(context)
        // Nothing is remembered while notifications are off, so the reminder still comes once they are on.
        if (!manager.areNotificationsEnabled()) return

        val due = loans.loans.first().associateWith { it.reminderStage(today) }.filterValues { it > 0 }
        val said = mutableMapOf<String, String>()
        for ((loan, stage) in due) {
            // With the date, because a loan that gets a new date is reminded of again.
            val state = "${loan.dueOn}|$stage"
            if (told.getString(loan.id, null) != state) show(manager, loan)
            said[loan.id] = state
        }
        // Paid back in the meantime, or due later now.
        for (id in told.all.keys - said.keys) manager.cancel(id, NOTIFICATION)
        told.edit {
            clear()
            for ((id, state) in said) putString(id, state)
        }
    }

    @SuppressLint("MissingPermission") // only called when notifications are enabled
    private fun show(manager: NotificationManagerCompat, loan: Loan) {
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.loan_channel))
                .setDescription(context.getString(R.string.loan_channel_details))
                .build(),
        )
        val isBorrowed = loan.side == LoanSide.Borrowed
        fun builder() = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(UiR.drawable.ic_calendar)
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
        val general = builder().setContentTitle(context.getString(R.string.loan_reminder_hidden))
        val title = if (isBorrowed) R.string.loan_reminder_owe else R.string.loan_reminder_get
        val details = builder()
            .setContentTitle(context.getString(title, loan.person, formatRupees(loan.leftPaise)))
            .setContentText(context.getString(R.string.loan_reminder_details))
            // Names and amounts stay off the lock screen.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(general.build())
        // With the app lock on, the details wait until the app is opened, as on the widget.
        manager.notify(loan.id, NOTIFICATION, (if (lock.settings.value.isOn) general else details).build())
    }

    private companion object {
        const val CHANNEL = "loans"
        const val NOTIFICATION = 6
    }
}
