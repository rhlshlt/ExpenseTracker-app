package io.github.rhlshlt.expensetracker

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.AccountType
import io.github.rhlshlt.expensetracker.domain.BankMessage
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.readBankMessage
import io.github.rhlshlt.expensetracker.personal.EntryEditorScreen
import io.github.rhlshlt.expensetracker.ui.ExpenseTheme
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BankMessageScreenTest {

    @get:Rule(order = 0)
    val storage = FakeRepositoryRule()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val text = "Gamma Bank Acct XX789 debited for Rs 854.00 on 08-Nov-26; TEST SHOP credited. UPI:600000000002."
    private val message = readBankMessage(text, LocalDate.of(2026, 12, 19))

    @Test
    fun `a message fills in the form, and nothing is saved before the user agrees`() {
        addBank(lastDigits = "5789")
        saveEntry("earlier", "Test Shop", "system:shopping")
        open(message)

        compose.onNodeWithText("Filled in from your message. Check it before saving.").assertIsDisplayed()
        field("Amount").assertTextContains("854")
        field("Description (optional)").performScrollTo().assertTextContains("TEST SHOP")
        assertEquals(1, entries().size)

        button("Save").performClick()
        compose.waitForIdle()
        val saved = entries().first { it.id == message.id }
        assertEquals(
            Entry(message.id, EntryType.Expense, "bank", null, 854_00, "system:shopping", "TEST SHOP", LocalDate.of(2026, 11, 8)),
            saved,
        )
    }

    @Test
    fun `an unknown account has to be chosen`() {
        addBank(lastDigits = null)
        open(message)
        compose.onNodeWithText("No account has the digits 789.", substring = true).assertIsDisplayed()

        button("Save").performClick()
        compose.waitForIdle()
        assertTrue(entries().isEmpty())

        button("My bank").performScrollTo().performClick().assertIsSelected()
        button("Save").performClick()
        compose.waitForIdle()
        assertEquals("bank", entries().single().accountId)
    }

    @Test
    fun `the account has to be chosen if the message does not name it`() {
        addBank(lastDigits = "789")
        open(readBankMessage("Your txn of ₹450.00 at TEST SHOP on your Delta Bank credit card was successful. Not you?", LocalDate.now()))
        compose.onNodeWithText("The message does not say which card or account it was. Choose it below.").assertIsDisplayed()

        button("Save").performClick()
        compose.waitForIdle()
        assertTrue(entries().isEmpty())

        button("My bank").performScrollTo().performClick()
        button("Save").performClick()
        compose.waitForIdle()
        assertEquals("bank", entries().single().accountId)
    }

    @Test
    fun `the same message again gives a warning, and can still be added`() {
        addBank(lastDigits = "789")
        saveEntry(message.id, "TEST SHOP", "system:other")
        open(message)
        compose.onNodeWithText("You already added this message. Saving adds it a second time.").assertIsDisplayed()

        button("Save").performClick()
        compose.waitForIdle()
        assertEquals(2, entries().size)
    }

    @Test
    fun `nothing is taken from a one-time password`() {
        open(readBankMessage("123456 is your OTP for a payment of Rs 500.00 at TESTSHOP.", LocalDate.now()))
        compose.onNodeWithText("This message contains a one-time password, so nothing was taken from it.").assertIsDisplayed()

        button("Save").performClick()
        compose.waitForIdle()
        assertTrue(entries().isEmpty())
    }

    @Test
    fun `a copied message can be pasted into a new entry`() {
        addBank(lastDigits = "789")
        compose.activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", text))
        open(null)
        button("Fill in from a copied bank message").performScrollTo().performClick()
        compose.waitForIdle()

        field("Amount").performScrollTo().assertTextContains("854")
        button("Save").performClick()
        compose.waitForIdle()
        assertEquals(message.id, entries().single().id)
    }

    @Test
    fun `the digits of an account can be set`() {
        addBank(lastDigits = null)
        compose.setContent { ExpenseTheme { ExpenseApp(openLock(), null) } }
        button("My bank").performScrollTo().performClick()
        field("Last digits of the account or card (optional)").performScrollTo().performTextInput("XX 5789")
        button("Save").performClick()
        compose.waitForIdle()

        val accounts = runBlocking { storage.repository.accounts.first() }
        assertEquals("5789", accounts.first { it.id == "bank" }.lastDigits)
        compose.onNodeWithContentDescription("Add expense").assertIsDisplayed()
    }

    private fun open(message: BankMessage?) =
        compose.setContent { ExpenseTheme { EntryEditorScreen(null, {}, {}, {}, {}, message) } }

    private fun addBank(lastDigits: String?) = runBlocking {
        storage.repository.saveAccount(Account("bank", "My bank", AccountType.Bank, 0, lastDigits = lastDigits))
    }

    private fun saveEntry(id: String, description: String, category: String) = runBlocking {
        storage.repository.saveEntry(
            Entry(id, EntryType.Expense, "cash", null, 100_00, category, description, LocalDate.of(2026, 11, 1)),
        )
    }

    private fun entries() = runBlocking { storage.repository.entries.first() }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction() and !hasSetTextAction())

    private fun field(label: String) = compose.onNode(hasText(label) and hasSetTextAction())
}
