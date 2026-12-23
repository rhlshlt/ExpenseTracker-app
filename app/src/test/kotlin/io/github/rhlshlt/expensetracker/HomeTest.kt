package io.github.rhlshlt.expensetracker

import androidx.activity.ComponentActivity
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
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.rhlshlt.expensetracker.data.AccountStatus
import io.github.rhlshlt.expensetracker.data.KeyStatus
import io.github.rhlshlt.expensetracker.domain.Budget
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.ui.ExpenseTheme
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeTest {

    @get:Rule(order = 0)
    val storage = FakeRepositoryRule()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.now()

    @Test
    fun `a new user is shown how to start`() {
        storage.accounts.status.value = AccountStatus.SignedOut
        start()

        compose.onNodeWithText("Welcome").assertIsDisplayed()
        compose.onNodeWithText("Spent this month").assertDoesNotExist()
        button("Set a monthly budget").assertExists()
        button("Share costs with friends").assertExists()
        button("Keep your entries safe").assertExists()

        button("Add your first expense").performClick()
        compose.onNode(hasText("Amount") and hasSetTextAction()).assertExists()
    }

    @Test
    fun `steps that are done are not suggested`() {
        runBlocking { storage.planning.saveBudget(YearMonth.from(today), Budget(null, 5_000_00)) }
        start() // signed in

        button("Share costs with friends").assertExists()
        button("Set a monthly budget").assertDoesNotExist()
        button("Keep your entries safe").assertDoesNotExist()
    }

    @Test
    fun `the user is greeted by first name`() {
        addLunch()
        storage.accounts.status.value = AccountStatus.SignedIn("asha@example.com", KeyStatus.Ready, name = "Asha Rao")
        start()

        compose.onNode(hasText(", Asha", substring = true) and isHeading()).assertIsDisplayed()
    }

    @Test
    fun `without a budget the month offers to set one`() {
        addLunch()
        start()

        compose.onNodeWithText("Share costs with friends").assertDoesNotExist()
        button("Set a monthly budget").performScrollTo().performClick()
        button("Whole month").assertIsDisplayed()
    }

    @Test
    fun `the last days lead to Analytics`() {
        addLunch()
        start()

        button("Last 7 days").performScrollTo().assertTextContains("₹200").performClick()

        button("Analytics").assertIsSelected()
    }

    @Test
    fun `what is open in groups is shown and leads to the group`() {
        runBlocking { storage.groups.addExamples() }
        start()

        // Goa trip: 472.50 for dinner and 472.50 for lunch, less 200 for the cab and 100 settled.
        button("You get back").performScrollTo().assertTextContains("₹645")
        button("You owe").assertTextContains("₹399.50").performClick()

        compose.onNodeWithContentDescription("Edit group").assertExists()
        compose.onNodeWithText("Flat").assertExists()
    }

    @Test
    fun `borrowed and lent money is shown while something is open`() {
        addLunch()
        runBlocking { storage.repository.loans.addExamples(today) }
        start()

        val card = button("Borrow & Lend").performScrollTo()
        card.assertTextContains("You owe ₹2,000")
        card.assertTextContains("You’ll get ₹2,750")
        card.assertTextContains("Tara: was due on", substring = true)
        card.performClick()
        compose.onNodeWithText("Settled").assertExists()
    }

    private fun addLunch() = runBlocking {
        storage.repository.saveEntry(
            Entry("1", EntryType.Expense, "cash", null, 200_00, "system:food", "Lunch", today),
        )
    }

    private fun start() = compose.setContent { ExpenseTheme { ExpenseApp(openLock(), null) } }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())
}
