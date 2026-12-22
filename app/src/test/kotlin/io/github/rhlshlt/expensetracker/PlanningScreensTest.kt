package io.github.rhlshlt.expensetracker

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.rhlshlt.expensetracker.domain.Budget
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.Frequency
import io.github.rhlshlt.expensetracker.domain.RecurringRule
import io.github.rhlshlt.expensetracker.ui.ExpenseTheme
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlanningScreensTest {

    @get:Rule(order = 0)
    val storage = FakeRepositoryRule()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.now()

    @Test
    fun `a known description chooses its category until the user chooses another`() {
        saveEntry("1", "system:transport", "Auto")
        start()
        compose.onNodeWithContentDescription("Add expense").performClick()

        field("Description (optional)").performScrollTo().performTextInput("auto")
        button("Transport").performScrollTo().assertIsSelected()

        field("Description (optional)").performScrollTo().performTextReplacement("autumn jacket")
        button("Transport").performScrollTo().assertIsNotSelected()

        button("Shopping").performClick()
        field("Description (optional)").performScrollTo().performTextReplacement("auto")
        button("Shopping").performScrollTo().assertIsSelected()
    }

    @Test
    fun `a due entry can be added from Home`() {
        saveRule()
        start()

        compose.onNodeWithText("Rent is due").performScrollTo().assertIsDisplayed()
        button("Add").performScrollTo().performClick()

        compose.onNodeWithText("Rent is due").assertDoesNotExist()
        assertEquals("Rent", entries().single().description)
    }

    @Test
    fun `skipping a due entry adds nothing`() {
        saveRule()
        start()

        button("Skip").performScrollTo().performClick()

        compose.onNodeWithText("Rent is due").assertDoesNotExist()
        assertTrue(entries().isEmpty())
    }

    @Test
    fun `a recurring entry can be created`() {
        openSetting("Recurring entries")
        button("New recurring entry").performClick()
        button("Save").performClick()
        compose.onNodeWithText("Enter a name").assertExists()

        field("Name").performScrollTo().performTextInput("Phone plan")
        field("Amount").performScrollTo().performTextInput("299")
        button("Every 3 months").performScrollTo().performClick()
        button("Add automatically").performScrollTo().performClick()
        button("Save").performClick()
        compose.waitForIdle()

        val rule = runBlocking { storage.planning.rules.first() }.single()
        assertEquals("Phone plan", rule.title)
        assertEquals(Frequency.Monthly to 3, rule.frequency to rule.every)
        assertTrue(rule.addAutomatically)
    }

    @Test
    fun `a budget can be set and shows on Home`() {
        saveEntry("1", "system:food", "Dinner", paise = 850_00)
        openSetting("Budgets")
        button("Whole month").performClick()
        field("Amount each month").performTextInput("1000")
        button("Save").performClick()

        compose.onNodeWithText("Almost used up: ₹150 left").assertIsDisplayed()
        repeat(2) { compose.onNodeWithContentDescription("Close").performClick() }
        compose.onNodeWithText("Almost used up: ₹150 left").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `a category over its budget is pointed out on Home`() {
        saveEntry("1", "system:food", "Dinner", paise = 850_00)
        runBlocking { storage.planning.saveBudget(YearMonth.now(), Budget("system:food", 500_00)) }
        start()

        compose.onNodeWithText("Over budget by ₹350").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `a deleted entry can be restored later`() {
        saveEntry("1", "system:food", "Lunch")
        runBlocking { storage.repository.deleteEntry("1") }
        openSetting("Recently deleted")

        button("Restore").performClick()
        compose.waitForIdle()

        assertEquals("Lunch", entries().single().description)
        compose.onNodeWithText("Nothing here").assertIsDisplayed()
    }

    @Test
    fun `a category on the analytics screen leads to its entries`() {
        saveEntry("1", "system:food", "Lunch", paise = 200_00)
        saveEntry("2", "system:transport", "Taxi", paise = 300_00)
        start()
        button("Analytics").performClick()
        button("Food").performScrollTo().performClick()

        compose.onNodeWithText("Lunch").assertIsDisplayed()
        compose.onNodeWithText("Taxi").assertDoesNotExist()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithText("Where it went").assertExists()
    }

    @Test
    fun `only the largest categories are listed until the user asks for all`() {
        val names = listOf("food", "groceries", "transport", "shopping", "rent", "bills", "health")
        names.forEachIndexed { index, name -> saveEntry(name, "system:$name", "", paise = (900L - index * 100) * 100) }
        start()
        button("Analytics").performClick()
        button("Rent").assertExists()
        button("Bills").assertDoesNotExist()

        button("Show all categories").performScrollTo().performClick()
        button("Bills").assertExists()
        button("Health").assertExists()
        button("Show fewer").performScrollTo().performClick()
        button("Health").assertDoesNotExist()
    }

    @Test
    fun `months can be browsed but not past the current one`() {
        saveEntry("1", "system:food", "Lunch")
        start()
        button("Analytics").performClick()
        compose.onNodeWithContentDescription("Next month").assertIsNotEnabled()

        compose.onNodeWithContentDescription("Previous month").performClick()
        compose.onNodeWithText("No spending this month.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Next month").performClick()
        compose.onNodeWithText("Where it went").assertExists()
    }

    @Test
    fun `another month can be chosen from a list`() {
        saveEntry("1", "system:food", "Lunch")
        start()
        button("Analytics").performClick()
        compose.onNode(clickLabel("Choose a month")).performClick()
        compose.onNodeWithContentDescription("Next year").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Previous year").performClick()
        button("Jan").performClick()

        button("January ${today.year - 1}").assertExists()
        compose.onNodeWithText("No spending this month.").assertExists()
        compose.onNodeWithContentDescription("Next month").assertIsEnabled()
    }

    @Test
    fun `the budget is shown with the total, and a refund is not a minus amount`() {
        runBlocking {
            storage.planning.saveBudget(YearMonth.from(today), Budget(null, 5_000_00))
            storage.repository.saveEntry(
                Entry("back", EntryType.Refund, "cash", null, 250_00, "system:food", "", today),
            )
        }
        saveEntry("1", "system:shopping", "Shoes", paise = 100_00)
        start()
        button("Analytics").performClick()

        compose.onNodeWithText("Budget: ₹5,000").assertExists()
        // Today and this week.
        compose.onAllNodesWithText("₹150 came back").onFirst().assertExists()
        compose.onNodeWithText("Refunds of ₹250 are not taken off here", substring = true).assertExists()
    }

    @Test
    fun `the pace can be shown for each day`() {
        saveEntry("1", "system:food", "Lunch", paise = 200_00)
        start()
        button("Analytics").performClick()
        compose.onNodeWithText("Show entries").assertDoesNotExist()
        button("Each day").performScrollTo().performClick()
        button("Show entries").performScrollTo().performClick()

        compose.onNodeWithText("Lunch").assertIsDisplayed()
    }

    private fun clickLabel(label: String) =
        SemanticsMatcher("click label is $label") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }

    private fun start() = compose.setContent { ExpenseTheme { ExpenseApp(openLock(), null) } }

    private fun openSetting(name: String) {
        start()
        compose.onNodeWithContentDescription("Settings").performClick()
        button(name).performScrollTo().performClick()
    }

    private fun saveEntry(id: String, category: String, text: String, paise: Long = 100) = runBlocking {
        storage.repository.saveEntry(Entry(id, EntryType.Expense, "cash", null, paise, category, text, today))
    }

    private fun saveRule() = runBlocking {
        storage.planning.saveRule(
            RecurringRule(
                id = "rent",
                title = "Rent",
                type = EntryType.Expense,
                accountId = "cash",
                amountPaise = 12_000_00,
                frequency = Frequency.Monthly,
                startsOn = today,
            ),
        )
    }

    private fun entries() = runBlocking { storage.repository.entries.first() }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction() and !hasSetTextAction())

    private fun field(label: String) = compose.onNode(hasText(label) and hasSetTextAction())
}
