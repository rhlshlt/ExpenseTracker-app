package io.github.rhlshlt.expensetracker

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.LaunchedEffect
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.compose.viewmodel.koinViewModel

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

    @Test
    fun `a payment from a message can go to a group, and is then known as added`() {
        addBank(lastDigits = "5789")
        runBlocking { storage.groups.addExamples() }
        val app = openInApp(message)
        button("For").performScrollTo().assertTextContains("Personal")
        moveTo("Goa trip")

        field("Total").performScrollTo().assertTextContains("854")
        button("Save to Goa trip").performClick()
        compose.waitForIdle()
        val added = storage.groups.expenses.value.single { it.title == "TEST SHOP" }
        assertEquals("goa", added.groupId)
        assertEquals(854_00L, added.totalPaise)
        assertEquals(LocalDate.of(2026, 11, 8), added.date)
        assertEquals("bank", storage.groups.accounts[added.id])
        // The message's own ID follows from its text, so it must not leave the phone.
        assertNotEquals(message.id, added.id)
        assertTrue(entries().isEmpty())

        // The real storage lists the user's part of a group expense among the entries.
        saveEntry(added.id, "TEST SHOP", "system:other")
        app().openMessage(message)
        compose.waitForIdle()
        compose.onNodeWithText("You already added this message. Saving adds it a second time.").assertIsDisplayed()
    }

    @Test
    fun `an unknown account has to be chosen in a group as well`() {
        addBank(lastDigits = null)
        runBlocking { storage.groups.addExamples() }
        val before = storage.groups.expenses.value.size
        openInApp(message)
        moveTo("Goa trip")
        button("Save to Goa trip").performClick()
        compose.waitForIdle()
        assertEquals(before, storage.groups.expenses.value.size)

        button("My bank").performScrollTo().performClick()
        button("Save to Goa trip").performClick()
        compose.waitForIdle()
        val added = storage.groups.expenses.value.single { it.title == "TEST SHOP" }
        assertEquals("bank", storage.groups.accounts[added.id])
    }

    @Test
    fun `going to a group and back to personal loses nothing from the message`() {
        addBank(lastDigits = "5789")
        runBlocking { storage.groups.addExamples() }
        openInApp(message)
        moveTo("Goa trip")
        moveTo("Personal")
        button("Save to Personal").performClick()
        compose.waitForIdle()

        val saved = entries().single()
        assertEquals(message.id, saved.id)
        assertEquals("bank", saved.accountId)
        assertEquals(854_00L, saved.amountPaise)
        assertEquals(LocalDate.of(2026, 11, 8), saved.date)
    }

    @Test
    fun `money that came in can be a loan, but not a group expense`() {
        addBank(lastDigits = "5789")
        runBlocking { storage.groups.addExamples() }
        openInApp(message.copy(type = EntryType.Income))
        button("For").performScrollTo().performClick()
        button("Goa trip").assertDoesNotExist()
        button("Borrow / Lend").performClick()
        button("Move").performClick()
        compose.waitForIdle()

        button("I borrowed").performScrollTo().assertIsSelected()
        button("My bank").performScrollTo().assertIsSelected()
    }

    /** Opens the message the way its notification does. Returns what can open another. */
    private fun openInApp(message: BankMessage): () -> AppViewModel {
        lateinit var app: AppViewModel
        compose.setContent {
            app = koinViewModel<AppViewModel>()
            LaunchedEffect(Unit) { app.openMessage(message) }
            ExpenseTheme { ExpenseApp(openLock(), null, viewModel = app) }
        }
        compose.waitForIdle()
        return { app }
    }

    private fun moveTo(place: String) {
        button("For").performScrollTo().performClick()
        button(place).performClick()
        button("Move").performClick()
        compose.waitForIdle()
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
