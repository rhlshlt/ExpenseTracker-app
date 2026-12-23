package io.github.rhlshlt.expensetracker

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.rhlshlt.expensetracker.domain.Loan
import io.github.rhlshlt.expensetracker.domain.LoanReturn
import io.github.rhlshlt.expensetracker.domain.LoanSide
import io.github.rhlshlt.expensetracker.settings.AppLock
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LoanRemindersTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val lockPreferences = context.getSharedPreferences("lock-test", Context.MODE_PRIVATE)
    private val told = context.getSharedPreferences("loan-test", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val loans = FakeLoans()
    private val due = LocalDate.of(2027, 1, 23)
    private val sam = Loan("sam", LoanSide.Borrowed, "Sam", 3_000_00, due.minusMonths(1), "cash", due)

    private suspend fun check(today: LocalDate) = LoanReminders(context, loans, AppLock(lockPreferences), told).check(today)

    private fun shown(): Map<String, Notification> = manager.activeNotifications.associate { it.tag to it.notification }

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    @Test
    fun `reminds on the day and once more three days later`() = runBlocking {
        loans.saveLoan(sam)
        loans.saveLoan(sam.copy(id = "free", dueOn = null))
        check(due.minusDays(1))
        assertTrue(shown().isEmpty())

        check(due)
        assertEquals(setOf("sam"), shown().keys)
        assertEquals("Return ₹3,000 to Sam", shown().getValue("sam").title())

        for ((day, isShown) in listOf(1L to false, 2L to false, 3L to true, 4L to false, 30L to false)) {
            manager.cancelAll()
            check(due.plusDays(day))
            assertEquals("day $day", isShown, shown().isNotEmpty())
        }
    }

    @Test
    fun `a new date starts again, and paying back takes the reminder away`() = runBlocking {
        loans.saveLoan(sam.copy(side = LoanSide.Lent))
        check(due)
        assertEquals("Sam should return ₹3,000 to you", shown().getValue("sam").title())

        loans.saveLoan(sam.copy(dueOn = due.plusDays(7)))
        check(due.plusDays(1))
        assertTrue(shown().isEmpty())
        check(due.plusDays(7))
        assertEquals(setOf("sam"), shown().keys)

        loans.saveReturn("sam", LoanReturn("all", 3_000_00, due.plusDays(8), "cash"))
        check(due.plusDays(8))
        assertTrue(shown().isEmpty())
    }

    @Test
    fun `names and amounts stay off the lock screen, and hidden with the app lock on`() = runBlocking {
        loans.saveLoan(sam)
        check(due)
        val reminder = shown().getValue("sam")
        assertEquals(Notification.VISIBILITY_PRIVATE, reminder.visibility)
        assertEquals("Borrowed or lent money is due", reminder.publicVersion.title())

        lockPreferences.edit().putString("hash", "x").commit()
        check(due.plusDays(3))
        assertEquals("Borrowed or lent money is due", shown().getValue("sam").title())
        assertNull(shown().getValue("sam").extras.getCharSequence(Notification.EXTRA_TEXT))
    }
}
