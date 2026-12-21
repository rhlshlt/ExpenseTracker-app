package io.github.rhlshlt.expensetracker

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.rhlshlt.expensetracker.domain.Budget
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.settings.AppLock
import java.time.YearMonth
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class BudgetAlertsTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val lockPreferences = context.getSharedPreferences("lock-test", Context.MODE_PRIVATE)
    private val told = context.getSharedPreferences("budget-test", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val personal = FakeRepository()
    private val planning = FakePlanning(personal)
    private var month = YearMonth.of(2026, 12)

    private suspend fun check() =
        BudgetAlerts(context, personal, planning, AppLock(lockPreferences), told) { month }.check()

    private suspend fun spend(id: String, paise: Long, type: EntryType = EntryType.Expense) =
        personal.saveEntry(Entry(id, type, "cash", null, paise, "system:food", "", month.atDay(5)))

    private suspend fun setBudget(categoryId: String?, paise: Long) = planning.saveBudget(month, Budget(categoryId, paise))

    private fun shown(): Map<String, Notification> = manager.activeNotifications.associate { it.tag to it.notification }

    private fun Notification.text(key: String) = extras.getCharSequence(key)?.toString()

    @Test
    fun `a budget is announced at 80 percent and again above the limit, each once`() = runBlocking {
        setBudget("system:food", 1_000_00)
        spend("1", 799_00)
        check()
        assertTrue(shown().isEmpty())

        spend("2", 1_00)
        check()
        val close = shown().getValue("system:food")
        assertEquals("Food budget almost used up", close.text(Notification.EXTRA_TITLE))
        assertEquals("₹200 left of ₹1,000", close.text(Notification.EXTRA_TEXT))

        manager.cancelAll()
        spend("3", 50_00)
        check()
        assertTrue(shown().isEmpty())

        spend("4", 200_00)
        check()
        val over = shown().getValue("system:food")
        assertEquals("Food budget exceeded", over.text(Notification.EXTRA_TITLE))
        assertEquals("₹50 over the limit of ₹1,000", over.text(Notification.EXTRA_TEXT))

        manager.cancelAll()
        check()
        assertTrue(shown().isEmpty())
    }

    @Test
    fun `names and amounts stay off the lock screen`() = runBlocking {
        setBudget(null, 1_000_00)
        spend("1", 900_00)
        check()

        val alert = shown().getValue("month")
        assertEquals("Monthly budget almost used up", alert.text(Notification.EXTRA_TITLE))
        assertEquals(Notification.VISIBILITY_PRIVATE, alert.visibility)
        assertEquals("A budget is almost used up", alert.publicVersion.text(Notification.EXTRA_TITLE))
        assertNull(alert.publicVersion.text(Notification.EXTRA_TEXT))
    }

    @Test
    fun `with the app lock on, the details wait until the app is opened`() = runBlocking {
        lockPreferences.edit().putString("hash", "x").commit()
        setBudget("system:food", 1_000_00)
        spend("1", 1_500_00)
        check()

        val alert = shown().getValue("system:food")
        assertEquals("A budget is exceeded", alert.text(Notification.EXTRA_TITLE))
        assertNull(alert.text(Notification.EXTRA_TEXT))
    }

    @Test
    fun `a refund takes the message back, and passing the limit again brings it back`() = runBlocking {
        setBudget("system:food", 1_000_00)
        spend("1", 1_100_00)
        check()
        spend("2", 600_00, EntryType.Refund)
        check()
        assertTrue(shown().isEmpty())

        spend("3", 600_00)
        check()
        assertEquals("Food budget exceeded", shown().getValue("system:food").text(Notification.EXTRA_TITLE))
    }

    @Test
    fun `a new month starts again`() = runBlocking {
        setBudget("system:food", 1_000_00)
        spend("1", 900_00)
        check()
        manager.cancelAll()

        month = month.plusMonths(1)
        check()
        assertTrue(shown().isEmpty())
        spend("2", 900_00)
        check()
        assertEquals(setOf("system:food"), shown().keys)
    }

    @Test
    fun `nothing is lost while notifications are off`() = runBlocking {
        setBudget("system:food", 1_000_00)
        spend("1", 900_00)
        shadowOf(manager).setNotificationsEnabled(false)
        check()
        assertTrue(shown().isEmpty())

        shadowOf(manager).setNotificationsEnabled(true)
        check()
        assertEquals(setOf("system:food"), shown().keys)
    }
}
