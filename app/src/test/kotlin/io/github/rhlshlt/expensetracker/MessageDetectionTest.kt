package io.github.rhlshlt.expensetracker

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.readBankMessage
import io.github.rhlshlt.expensetracker.settings.AppLock
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class MessageDetectionTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val lockPreferences = context.getSharedPreferences("lock-test", Context.MODE_PRIVATE)
    private val seen = context.getSharedPreferences("seen-test", Context.MODE_PRIVATE)
    private val personal = FakeRepository()
    private val today = LocalDate.now()

    private val payment = "Gamma Bank Acct XX789 debited for Rs 854.00; TEST SHOP credited. UPI:600000000002."

    private fun check(vararg texts: String) = runBlocking {
        MessageDetector(context, personal, AppLock(lockPreferences), seen) { today }.check(texts.toList())
    }

    private fun shown() = manager.activeNotifications.map { it.notification }

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    @Test
    fun `a payment is offered once, and nothing is added`() {
        check(payment)
        val offer = shown().single()
        assertEquals("₹854 at TEST SHOP. Add it?", offer.title())
        assertEquals(Notification.VISIBILITY_PRIVATE, offer.visibility)
        assertEquals("New payment. Add it?", offer.publicVersion.title())
        assertTrue(runBlocking { personal.entries.first() }.isEmpty())

        manager.cancelAll()
        check(payment)
        assertTrue(shown().isEmpty())
    }

    @Test
    fun `a card payment is offered even if the bank does not say which card`() {
        check("Hi! Your txn of ₹450.00 at TEST SHOP on your Delta Bank Blue credit card was successful. Not you? Reply to us. - Delta Bank")
        assertEquals("₹450 at TEST SHOP. Add it?", shown().single().title())
    }

    @Test
    fun `a UPI AutoPay payment is offered`() {
        check("Rs 1499.00 successfully debited from Gamma Bank XX789 on 08-Nov-26 towards TESTFLIX via UPI AutoPay mandate . RRN: 600000000004")
        assertEquals("₹1,499 at TESTFLIX. Add it?", shown().single().title())
    }

    @Test
    fun `tapping the offer opens what was found`() {
        check(payment)
        val intent = shadowOf(shown().single().contentIntent).savedIntent
        assertEquals(readBankMessage(payment, today).copy(date = today), foundMessage(intent))
    }

    @Test
    fun `the text is not remembered`() {
        check(payment)
        val kept = seen.all.values.joinToString()
        assertEquals(readBankMessage(payment, today).id, kept)
    }

    @Test
    fun `with the app lock on, the offer shows no details`() {
        lockPreferences.edit().putString("hash", "x").commit()
        check(payment)
        assertEquals("New payment. Add it?", shown().single().title())
    }

    @Test
    fun `messages that are not payments stay quiet`() {
        check(
            "123456 is your OTP for a payment of Rs 500.00 at TESTSHOP on card XX789.",
            "I paid Rs 500 for dinner, you owe me half",
            "I paid Rs 500 with your credit card",
            "Rs 499.00 will be debited from A/c XX789 on 20-12-26 for TESTFLIX",
            "Avl bal in A/c XX789 is Rs 9,000.00",
            "See you at the station",
        )
        assertTrue(shown().isEmpty())
    }

    @Test
    fun `a message the user already added is not offered`() {
        val id = readBankMessage(payment, today).id
        runBlocking { personal.saveEntry(Entry(id, EntryType.Expense, "cash", null, 854_00, date = today)) }
        check(payment)
        assertTrue(shown().isEmpty())
    }

    @Test
    fun `of a conversation, only the message that just arrived is read`() {
        val now = 1_800_000_000_000
        val bank = Person.Builder().setName("TESTBK").build()
        val conversation = NotificationCompat.Builder(context, "sms")
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setStyle(
                NotificationCompat.MessagingStyle(Person.Builder().setName("Me").build())
                    .addMessage("from yesterday", now - 86_400_000, bank)
                    .addMessage("just now", now - 1_000, bank),
            )
            .build()
        assertEquals(listOf("just now"), newTexts(conversation, now))

        val plain = NotificationCompat.Builder(context, "sms")
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentText("short")
            .setStyle(NotificationCompat.BigTextStyle().bigText("the whole message"))
            .build()
        assertEquals(listOf("the whole message"), newTexts(plain, now))
    }

    @Test
    fun `an intent made up by another app is refused`() {
        val good = readBankMessage(payment, today)
        assertNull(foundMessage(Intent(Intent.ACTION_MAIN)))
        assertNull(foundMessage(foundMessageIntent(context, good.copy(id = "not an id"))))
        assertNull(foundMessage(foundMessageIntent(context, good.copy(amountPaise = -5))))
        assertNull(foundMessage(foundMessageIntent(context, good.copy(type = null))))
    }
}
