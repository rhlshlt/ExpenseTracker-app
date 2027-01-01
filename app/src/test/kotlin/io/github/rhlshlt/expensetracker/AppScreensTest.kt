package io.github.rhlshlt.expensetracker

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.rhlshlt.expensetracker.data.StorageStatus
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.AccountType
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.ui.ExpenseTheme
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class AppScreensTest {

    @get:Rule(order = 0)
    val storage = FakeRepositoryRule()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `every tab opens its screen and Back returns to Home`() {
        start()
        button("Home").assertIsSelected()

        for (tab in listOf("Entries", "Groups", "Analytics")) {
            button(tab).performClick().assertIsSelected()
            assertOn(tab)
        }

        pressBack()
        button("Home").assertIsSelected()

        pressBack()
        assertTrue("Back on Home should leave the app", compose.activity.isFinishing)
    }

    @Test
    fun `a newer version leads to the install page, or waits`() {
        storage.latestVersion = "0.9.2"
        start()

        compose.onNodeWithText("New version: HisaabSaathi 0.9.2").assertIsDisplayed()
        button("Get it").performClick()
        val opened = shadowOf(compose.activity).nextStartedActivity
        assertEquals("https://rhlshlt.github.io/install/", opened.dataString)

        button("Later").performClick()
        compose.onNodeWithText("New version", substring = true).assertDoesNotExist()
    }

    @Test
    fun `the setting for bank messages opens its page where the app can notice them`() {
        val service = ComponentName(compose.activity, MessageListener::class.java)
        shadowOf(compose.activity.packageManager).addServiceIfNotPresent(service)
        start()
        compose.onNodeWithContentDescription("Settings").performClick()
        button("Notice bank messages").performScrollTo().assertTextContains("Offers to add a payment when its message arrives").performClick()
        compose.onNodeWithText("This is off").assertIsDisplayed()
    }

    @Test
    fun `the downloaded app says that bank messages need the Play Store version`() {
        // Like the website version, which leaves the service out of its manifest.
        shadowOf(compose.activity.packageManager).removeService(ComponentName(compose.activity, MessageListener::class.java))
        start()
        compose.onNodeWithContentDescription("Settings").performClick()
        button("Notice bank messages").performScrollTo()
            .assertTextContains("Only works in the Play Store version. Tap to see how to get it").performClick()

        assertEquals("https://rhlshlt.github.io/install/", shadowOf(compose.activity).nextStartedActivity.dataString)
        compose.onNodeWithText("This is off").assertDoesNotExist()
    }

    @Test
    fun `adding an expense updates the list, the total and the balance`() {
        start()

        compose.onNodeWithContentDescription("Add expense").performClick()
        field("Amount").performTextInput("840.50")
        field("Description (optional)").performTextInput("Dinner")
        button("Food").performScrollTo().performClick().assertIsSelected()
        button("Save").performClick()

        button("Home").assertIsSelected()
        compose.onNodeWithText("Spent this month").assertIsDisplayed()
        button("Cash").assertTextContains("−₹840.50")
        button("Entries").performClick()
        compose.onNodeWithText("Dinner").assertIsDisplayed()
        val saved = entries().single()
        assertEquals(840_50L, saved.amountPaise)
        assertEquals("system:food", saved.categoryId)
        assertEquals(LocalDate.now(), saved.date)
    }

    @Test
    fun `an entry without an amount is not saved`() {
        start()
        compose.onNodeWithContentDescription("Add expense").performClick()

        button("Save").performClick()

        compose.onNodeWithText("Enter an amount").assertIsDisplayed()
        field("Amount").performTextInput("0")
        button("Save").performClick()
        compose.onNodeWithText("Enter an amount").assertIsDisplayed()
        assertTrue(entries().isEmpty())
    }

    @Test
    fun `the amount field refuses letters and extra decimals`() {
        start()
        compose.onNodeWithContentDescription("Add expense").performClick()

        field("Amount").performTextInput("12.34")
        field("Amount").performTextInput("5")
        field("Amount").performTextInput("a")

        field("Amount").assertTextContains("12.34")
    }

    @Test
    fun `a transfer needs a second account`() {
        runBlocking { storage.repository.saveAccount(Account("bank", "Bank", AccountType.Bank, 1_000_00)) }
        start()
        compose.onNodeWithContentDescription("Add expense").performClick()
        button("Transfer").performClick()
        field("Amount").performTextInput("200")

        button("Save").performClick()
        compose.onNodeWithText("Choose an account").performScrollTo().assertIsDisplayed()

        // Cash is the account money comes from, so Bank is the only choice under "To".
        val banks = compose.onAllNodes(hasText("Bank") and hasClickAction())
        banks[banks.fetchSemanticsNodes().lastIndex].performScrollTo().performClick()
        button("Save").performClick()

        val transfer = entries().single()
        assertEquals("cash" to "bank", transfer.accountId to transfer.toAccountId)
    }

    @Test
    fun `an entry can be edited`() {
        addEntry()
        start()
        button("Entries").performClick()
        button("Lunch").performClick()

        field("Amount").performTextReplacement("250")
        button("Save").performClick()

        assertEquals(250_00L, entries().single().amountPaise)
    }

    @Test
    fun `deleting offers Undo`() {
        addEntry()
        start()
        button("Entries").performClick()
        button("Lunch").performClick()

        compose.onNodeWithContentDescription("Delete entry").performClick()
        compose.waitForIdle()
        assertTrue(entries().isEmpty())

        button("Undo").performClick()
        compose.waitForIdle()
        assertEquals("Lunch", entries().single().description)
    }

    @Test
    fun `money owed on a new credit card starts as a negative balance`() {
        start()
        button("Add account").performScrollTo().performClick()
        button("Credit card").performClick()
        field("Name").performTextInput("My card")
        field("Amount you already owed (optional)").performTextInput("1500")

        button("Save").performClick()

        button("My card").performScrollTo().assertTextContains("−₹1,500")
    }

    @Test
    fun `a UPI account can be chosen to pay from`() {
        start()
        button("Add account").performScrollTo().performClick()
        button("UPI").performClick()
        field("Name").performTextInput("PhonePe")
        button("Save").performClick()

        compose.onNodeWithContentDescription("Add expense").performClick()
        field("Amount").performTextInput("120")
        button("PhonePe").performScrollTo().performClick()
        button("Save").performClick()

        val accounts = runBlocking { storage.repository.accounts.first() }
        val upi = accounts.single { it.name == "PhonePe" }
        assertEquals(AccountType.Upi, upi.type)
        assertEquals(upi.id, entries().single().accountId)
    }

    @Test
    fun `tags are saved, even one that was typed but not added`() {
        start()
        compose.onNodeWithContentDescription("Add expense").performClick()
        field("Amount").performTextInput("10")
        field("New tag (optional)").performScrollTo().performTextInput("#Goa, work,")
        button("#Goa").performScrollTo().assertIsSelected()
        field("New tag (optional)").performTextInput("late")

        button("Save").performClick()

        assertEquals(listOf("Goa", "work", "late"), entries().single().tags)
    }

    @Test
    fun `a new category made while adding an entry is chosen straight away`() {
        start()
        compose.onNodeWithContentDescription("Add expense").performClick()
        field("Amount").performTextInput("10")
        button("New category").performScrollTo().performClick()
        field("Name").performTextInput("Coffee")
        compose.onNodeWithContentDescription("Icon 2 of 30").performScrollTo().performClick().assertIsSelected()
        button("Save").performClick()

        field("Amount").assertTextContains("10")
        button("Coffee").performScrollTo().assertIsSelected()
        button("Save").performClick()

        val coffee = storage.repository.categories.value.last()
        assertEquals("Coffee" to "coffee", coffee.name to coffee.icon)
        assertEquals(coffee.id, entries().single().categoryId)
    }

    @Test
    fun `search and filters narrow the list and can be cleared`() {
        runBlocking { storage.repository.addExamples() }
        start()
        button("Entries").performClick()

        field("Search").performTextInput("shopping")
        compose.onNodeWithText("2 entries").assertIsDisplayed()
        compose.onNodeWithText("₹949").assertIsDisplayed()
        compose.onNodeWithText("Chai and samosa").assertDoesNotExist()

        button("Filters").performClick()
        button("Refund").performClick()
        button("Show results").performClick()
        compose.onNodeWithText("1 entry").assertIsDisplayed()
        button("Filters (1)").assertIsDisplayed()

        field("Search").performTextReplacement("nonsense")
        compose.onNodeWithText("Nothing matches").assertIsDisplayed()

        button("Clear all").performClick()
        compose.onNodeWithText("Chai and samosa").assertIsDisplayed()
    }

    @Test
    fun `settings lead to categories`() {
        start()
        compose.onNodeWithContentDescription("Settings").performClick()
        button("Categories").performClick()

        compose.onNodeWithText("Groceries").assertIsDisplayed()
        compose.onNode(hasText("Groceries") and hasClickAction()).assertDoesNotExist()
        pressBack()
        button("Categories").assertIsDisplayed()
    }

    @Test
    fun `a lost key is explained instead of showing an empty app`() {
        storage.repository.status = StorageStatus.KeyLost
        start()

        compose.onNodeWithText("Your data cannot be opened").assertIsDisplayed()
    }

    private fun start() = compose.setContent { ExpenseTheme { ExpenseApp(openLock(), null) } }

    private fun pressBack() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun addEntry() = runBlocking {
        val today = LocalDate.now()
        storage.repository.saveEntry(
            Entry("e", EntryType.Expense, "cash", null, 120_00, "system:food", "Lunch", today),
        )
    }

    private fun entries() = runBlocking { storage.repository.entries.first() }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction() and !hasSetTextAction())

    private fun field(label: String) = compose.onNode(hasText(label) and hasSetTextAction())

    private fun assertOn(title: String) {
        val heading: SemanticsMatcher = hasText(title) and isHeading()
        compose.onNode(heading).assertIsDisplayed()
    }
}
