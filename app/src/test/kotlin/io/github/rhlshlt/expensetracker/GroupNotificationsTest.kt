package io.github.rhlshlt.expensetracker

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.rhlshlt.expensetracker.data.GroupNews
import io.github.rhlshlt.expensetracker.settings.AppLock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GroupNotificationsTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val preferences = context.getSharedPreferences("lock-test", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(NotificationManager::class.java)

    private val news = listOf(
        GroupNews("goa", "Goa trip", "Bilal", GroupNews.Kind.Added, "Dinner", 840_00),
        GroupNews("goa", "Goa trip", "Chen", GroupNews.Kind.Settled, "You", 210_00, isToMe = true, isPayment = true),
        GroupNews("goa", "Goa trip", "", GroupNews.Kind.Commented, "Dinner", 0, comment = "I had two slices"),
        GroupNews("flat", "Flat", "Dev", GroupNews.Kind.Deleted, "Dev", 500_00, isPayment = true),
    )

    private fun shown(): Map<String, Notification> = manager.activeNotifications.associate { it.tag to it.notification }

    @Test
    fun `each group gets one notification, worded on the phone, with nothing on the lock screen`() = runBlocking {
        GroupNotifications(context, AppLock(preferences)).show(news)

        val goa = shown().getValue("goa")
        assertEquals("Goa trip", goa.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(
            listOf("Bilal added Dinner, ₹840", "Chen paid you ₹210", "Someone on Dinner: I had two slices"),
            goa.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() },
        )
        assertEquals(Notification.VISIBILITY_PRIVATE, goa.visibility)
        assertEquals("Goa trip changed", goa.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertNull(goa.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertEquals("Dev deleted a payment to Dev", shown().getValue("flat").extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }

    @Test
    fun `signing out takes away what was shown about groups, and nothing else`() = runBlocking {
        val notifications = GroupNotifications(context, AppLock(preferences))
        notifications.show(news)
        val other = Notification.Builder(context, "other").setSmallIcon(android.R.drawable.ic_dialog_info).build()
        manager.notify("other", 99, other)
        notifications.clear()

        assertEquals(setOf("other"), shown().keys)
    }

    @Test
    fun `with the app lock on, the details wait until the app is opened`() = runBlocking {
        preferences.edit().putString("hash", "x").commit()
        val lock = AppLock(preferences)
        assertTrue(lock.settings.value.isOn)
        GroupNotifications(context, lock).show(news)

        val goa = shown().getValue("goa")
        assertEquals("Goa trip changed", goa.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertNull(goa.extras.getCharSequence(Notification.EXTRA_TEXT))
    }
}
