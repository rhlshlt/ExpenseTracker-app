package io.github.rhlshlt.expensetracker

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
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.rhlshlt.expensetracker.domain.Loan
import io.github.rhlshlt.expensetracker.domain.LoanSide
import io.github.rhlshlt.expensetracker.ui.ExpenseTheme
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LoanScreensTest {

    @get:Rule(order = 0)
    val storage = FakeRepositoryRule()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.now()
    private val loans get() = storage.repository.loans

    @Test
    fun `borrowed money is added from the entry form and paid back in parts`() {
        start()
        openNewLoan()
        field("Amount").performTextInput("3000")
        field("From whom").performScrollTo().performTextInput("Sam")
        button("1 month").performScrollTo().performClick()
        button("Save").performClick()
        compose.waitForIdle()

        val loan = saved().single()
        assertEquals(LoanSide.Borrowed, loan.side)
        assertEquals(today.plusMonths(1), loan.dueOn)
        assertEquals(3_000_00L, balance())

        button("Borrow & Lend").performScrollTo().assertTextContains("You owe ₹3,000").performClick()
        button("Sam").performClick()
        button("Record a return").performClick()
        field("Amount").assertTextContains("3000").performTextReplacement("4000")
        button("Save").performClick()
        compose.onNodeWithText("At most ₹3,000 is open").assertIsDisplayed()
        field("Amount").performTextReplacement("1000")
        button("Save").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("You still owe").assertIsDisplayed()
        compose.onNodeWithText("₹1,000 returned of ₹3,000").assertExists()
        assertEquals(2_000_00L, balance())
        runBlocking { assertEquals(0L, storage.repository.entries.first().sumOf { it.spendingPaise + it.incomePaise }) }
    }

    @Test
    fun `lent money that never comes back counts as spending, until it is opened again`() {
        runBlocking { loans.saveLoan(Loan("ram", LoanSide.Lent, "Ram", 2_000_00, today, "cash")) }
        start()
        button("Entries").performClick()
        button("Lent to Ram").performClick()

        button("Close without paying").performScrollTo().performClick()
        compose.onNodeWithText("It counts as an expense today", substring = true).assertIsDisplayed()
        button("Close it").performClick()
        compose.waitForIdle()
        assertTrue(saved().single().isWrittenOff)
        assertEquals(2_000_00L, spent())
        assertEquals("the money left when it was lent", -2_000_00L, balance())

        button("Open again").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(0L, spent())
        assertTrue(saved().single().isOpen)
    }

    @Test
    fun `a person and an amount are needed, the balance and the date are not`() {
        start()
        openNewLoan()
        button("I lent").performScrollTo().performClick()
        button("No fixed time").performScrollTo().assertIsSelected()
        button("Don’t change my balance").performScrollTo().performClick()
        button("Save").performClick()
        compose.onNodeWithText("Enter a name").assertExists()
        assertTrue(saved().isEmpty())

        field("Amount").performScrollTo().performTextInput("2000")
        field("To whom").performScrollTo().performTextInput("Ram")
        button("Save").performClick()
        compose.waitForIdle()
        val loan = saved().single()
        assertNull(loan.accountId)
        assertNull(loan.dueOn)
        assertEquals(0L, balance())
    }

    @Test
    fun `a removed loan can be brought back`() {
        runBlocking { loans.addExamples() }
        start()
        button("Borrow & Lend").performScrollTo().performClick()
        button("Sam").performScrollTo().performClick()
        button("Edit details").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Remove").performClick()
        compose.onNodeWithText("Remove the loan with Sam?").assertIsDisplayed()
        button("Remove").performClick()
        compose.waitForIdle()
        assertTrue(saved().none { it.id == "sam" })
        // Back on the list, not on the page of something that is gone.
        button("Ram").assertExists()

        button("Undo").performClick()
        compose.waitForIdle()
        assertEquals(1_000_00L, saved().single { it.id == "sam" }.returnedPaise)
    }

    @Test
    fun `what was typed can move from personal to borrowed`() {
        start()
        compose.onNodeWithContentDescription("Add expense").performClick()
        field("Amount").performTextInput("250")
        button("For").performScrollTo().performClick()
        button("Borrow / Lend").performClick()
        button("Move").performClick()
        compose.waitForIdle()
        button("For").assertTextContains("Borrow / Lend")
        field("Amount").assertTextContains("250")
    }

    private fun openNewLoan() {
        compose.onNodeWithContentDescription("Add expense").performClick()
        button("For").performScrollTo().performClick()
        button("Borrow / Lend").performClick()
        compose.waitForIdle()
    }

    private fun saved() = runBlocking { loans.loans.first() }
    private fun balance() = runBlocking { storage.repository.accounts.first().first { it.id == "cash" }.balancePaise }
    private fun spent() = runBlocking { storage.repository.entries.first().sumOf { it.spendingPaise } }
    private fun start() = compose.setContent { ExpenseTheme { ExpenseApp(openLock(), null) } }
    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction() and !hasSetTextAction())
    private fun field(label: String) = compose.onNode(hasText(label) and hasSetTextAction())
}
