package io.github.rhlshlt.expensetracker

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.rhlshlt.expensetracker.data.AccountStatus
import io.github.rhlshlt.expensetracker.data.InviteProblem
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.Group
import io.github.rhlshlt.expensetracker.domain.GroupMode
import io.github.rhlshlt.expensetracker.domain.GroupPart
import io.github.rhlshlt.expensetracker.domain.GroupPartKind
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.domain.Paid
import io.github.rhlshlt.expensetracker.domain.SplitType
import io.github.rhlshlt.expensetracker.groups.GroupScreen
import io.github.rhlshlt.expensetracker.groups.JoinScreen
import io.github.rhlshlt.expensetracker.groups.WhoScreen
import io.github.rhlshlt.expensetracker.ui.ExpenseTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GroupScreensTest {

    @get:Rule(order = 0)
    val storage = FakeRepositoryRule()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val groups get() = storage.groups

    @Test
    fun `create a group, split a bill and settle up`() {
        start()
        button("Create group").performClick()
        field("Group name").performTextInput("Goa trip")
        button("Split expenses and settle up").performScrollTo().performClick()
        field("Add a person").performScrollTo().performTextInput("Bilal")
        compose.onNodeWithContentDescription("Add").performClick()
        // Typed but not added with the button, which must not lose the name.
        field("Add a person").performScrollTo().performTextInput("Chen")
        button("Save").performClick()
        compose.waitForIdle()
        assertEquals(listOf("", "Bilal", "Chen"), groups.groups.value.single().members.map { it.name })

        compose.onNodeWithContentDescription("Add expense").performClick()
        // Ready for the amount straight away.
        field("Total").assertIsFocused()
        field("Total").performTextInput("840")
        // Only the user takes part until others are ticked.
        inSplit("You").performScrollTo().assertIsOn()
        inSplit("Bilal").performScrollTo().assertIsOff().performClick().assertIsOn()
        inSplit("Chen").performScrollTo().assertIsOff().performClick()
        saveExpense().performClick()
        compose.waitForIdle()
        val expense = groups.expenses.value.single()
        assertEquals(listOf(280_00L, 280_00L, 280_00L), expense.shares.map { it.paise })
        assertEquals("cash", groups.accounts[expense.id])
        compose.onNodeWithText("You are owed ₹560").assertIsDisplayed()

        button("Settle up").performClick()
        compose.onNodeWithText("2 payments settle everyone").assertIsDisplayed()
        compose.onAllNodes(hasText("Record payment") and hasClickAction())[0].performClick()
        button("Save").performClick()
        compose.waitForIdle()

        assertEquals(280_00L, groups.settlements.value.single().paise)
        compose.onNodeWithText("1 payment settles everyone").assertIsDisplayed()
    }

    @Test
    fun `a group that only records spending shows what everyone paid, and no debts`() {
        start()
        button("Create group").performClick()
        field("Group name").performTextInput("Family")
        button("Save").performClick()
        compose.onNodeWithText("Choose what the group is for").performScrollTo().assertIsDisplayed()
        button("Track group spending").performScrollTo().performClick()
        compose.onNodeWithText("Fewest payments").assertDoesNotExist()
        field("Add a person").performScrollTo().performTextInput("Priya")
        button("Save").performClick()
        compose.waitForIdle()
        assertEquals(GroupMode.Tracking, groups.groups.value.single().mode)

        compose.onNodeWithContentDescription("Add expense").performClick()
        field("Total").performTextInput("750")
        compose.onNodeWithText("Equally").assertDoesNotExist()
        saveExpense().performClick()
        compose.waitForIdle()
        val expense = groups.expenses.value.single()
        assertEquals(expense.paid.map { it.memberId to it.paise }, expense.shares.map { it.memberId to it.paise })

        compose.onNodeWithText("Spent together: ₹750").assertIsDisplayed()
        button("Settle up").assertDoesNotExist()
        compose.onNodeWithText("You are owed", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a group stops splitting only when everyone is settled`() {
        runBlocking { groups.addExamples() }
        start()
        button("Goa trip").performClick()
        compose.onNodeWithContentDescription("Edit group").performClick()
        button("Track group spending").performScrollTo().performClick()

        compose.onNodeWithText("Settle up first", substring = true).performScrollTo().assertIsDisplayed()
        button("Save").performClick()
        compose.waitForIdle()
        assertEquals(GroupMode.Split, groups.groups.value.first { it.id == "goa" }.mode)
    }

    @Test
    fun `a new entry can go to a group, taking what was typed along`() {
        runBlocking { groups.addExamples() }
        start()
        compose.onNodeWithContentDescription("Add expense").performClick()
        button("For").assertTextContains("Personal")
        button("Save to Personal").assertExists()
        field("Amount").performTextInput("250")
        field("Description (optional)").performScrollTo().performTextInput("Snacks")
        button("For").performScrollTo().performClick()
        button("Personal", inSheet = true).assertIsSelected()
        button("Goa trip", inSheet = true).performClick()
        compose.onNodeWithText("Move what you typed to Goa trip?").assertIsDisplayed()
        button("Move").performClick()
        compose.waitForIdle()

        button("For").assertTextContains("Goa trip")
        field("Total").assertTextContains("250")
        button("Save to Goa trip").performClick()
        compose.waitForIdle()
        val added = groups.expenses.value.single { it.title == "Snacks" }
        assertEquals("goa", added.groupId)
        assertEquals(250_00L, added.totalPaise)

        // That was for this time only.
        compose.onNodeWithContentDescription("Add expense").performClick()
        button("For").assertTextContains("Personal")
    }

    @Test
    fun `new entries start with a group only if asked, and only while the user is in it`() {
        runBlocking { groups.addExamples() }
        start()
        chooseStart("Goa trip")
        button("Save to Goa trip").assertExists()
        compose.onNodeWithContentDescription("Close").performClick()

        compose.onNodeWithContentDescription("Add expense").performClick()
        button("Save to Goa trip").assertExists()
        button("For").performScrollTo().performClick()
        compose.onNodeWithText("New entries start here").assertExists()
        button("Flat", inSheet = true).performClick() // without the box: this time only
        button("Save to Flat").assertExists()
        compose.onNodeWithContentDescription("Close").performClick()

        compose.onNodeWithContentDescription("Add expense").performClick()
        button("Save to Goa trip").assertExists()
        compose.onNodeWithContentDescription("Close").performClick()

        val all = groups.groups.value
        groups.groups.value = all.map { if (it.id == "goa") it.copy(isLeft = true) else it }
        compose.onNodeWithContentDescription("Add expense").performClick()
        button("For").assertTextContains("Personal")
        compose.onNodeWithContentDescription("Close").performClick()
        groups.groups.value = all

        chooseStart("Personal")
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithContentDescription("Add expense").performClick()
        button("For").assertTextContains("Personal")
    }

    private fun chooseStart(name: String) {
        compose.onNodeWithContentDescription("Add expense").performClick()
        button("For").performScrollTo().performClick()
        button("Start with my choice next time").performClick()
        button(name, inSheet = true).performClick()
        compose.waitForIdle()
    }

    @Test
    fun `adding from a group starts there, and can go back to personal`() {
        runBlocking { groups.addExamples() }
        start()
        button("Flat").performClick()
        compose.onNodeWithContentDescription("Add expense").performClick()
        button("For").assertTextContains("Flat")
        button("Save to Flat").assertExists()

        button("For").performScrollTo().performClick()
        button("Personal", inSheet = true).performClick()
        compose.waitForIdle()
        button("For").assertTextContains("Personal")
        field("Description (optional)").assertExists()
    }

    @Test
    fun `a group's report shows full amounts, filtered by who paid, and can be saved`() {
        runBlocking { groups.addExamples() }
        start()
        button("Goa trip").performClick()
        button("Summary and report").performScrollTo().performClick()

        compose.onNodeWithText("Total: ₹2,280").assertExists()
        compose.onNodeWithText("Expenses: 3").assertExists()
        button("Save as CSV").assertExists()

        // "Paid by" comes before "Part of it", which also lists Bilal.
        compose.onAllNodes(hasText("Bilal") and hasClickAction())[0].performScrollTo().performClick()
        compose.onNodeWithText("Total: ₹600").assertExists()
        compose.onNodeWithText("Expenses: 1").assertExists()
    }

    @Test
    fun `tapping someone in a group's summary shows only what they paid`() {
        runBlocking { groups.addExamples() }
        start()
        button("Goa trip").performClick()
        button("Summary and report").performScrollTo().performClick()
        compose.onNodeWithText("Total: ₹2,280").assertExists()

        compose.onNode(clickLabel("show only what Bilal paid")).performScrollTo().performClick()
        compose.onNodeWithText("Total: ₹600").assertExists()
        compose.onNode(clickLabel("show only what Bilal paid")).performScrollTo().performClick()
        compose.onNodeWithText("Total: ₹2,280").assertExists()
    }

    @Test
    fun `analytics can count only personal entries, or only the user's part of groups`() {
        val today = java.time.LocalDate.now()
        runBlocking {
            storage.repository.saveEntry(Entry("own", EntryType.Expense, "cash", amountPaise = 100_00, categoryId = "system:food", date = today))
            storage.repository.saveEntry(
                Entry(
                    "goa-share", EntryType.Expense, "", amountPaise = 900_00, categoryId = "system:food", date = today,
                    group = GroupPart("goa", "Goa trip", GroupPartKind.Expense, sharePaise = 300_00),
                ),
            )
        }
        compose.setContent { ExpenseTheme { ExpenseApp(openLock(), null) } }
        button("Analytics").performClick()
        compose.onAllNodes(hasText("₹400", substring = true)).onFirst().assertExists()

        compose.onNode(chip("Personal")).performClick()
        compose.onAllNodes(hasText("₹100", substring = true)).onFirst().assertExists()
        compose.onAllNodes(hasText("₹400", substring = true)).assertCountEquals(0)

        compose.onNode(chip("Groups")).performClick()
        compose.onAllNodes(hasText("₹300", substring = true)).onFirst().assertExists()
        compose.onAllNodes(hasText("₹400", substring = true)).assertCountEquals(0)
    }

    @Test
    fun `analytics can count one chosen group, and its entries keep that choice`() {
        fun share(id: String, group: String, name: String, paise: Long) = Entry(
            id, EntryType.Expense, "", amountPaise = paise, categoryId = "system:food", description = "$name dinner",
            date = java.time.LocalDate.now(),
            group = GroupPart(group, name, GroupPartKind.Expense, sharePaise = paise),
        )
        runBlocking {
            storage.repository.saveEntry(share("a", "goa", "Goa trip", 300_00))
            storage.repository.saveEntry(share("b", "flat", "Flat", 70_00))
        }
        compose.setContent { ExpenseTheme { ExpenseApp(openLock(), null) } }
        button("Analytics").performClick()
        compose.onNode(chip("Groups")).performClick()
        button("All groups").performClick()
        compose.onAllNodes(hasText("₹370")).onFirst().assertExists()

        compose.onNode(chip("Groups")).performClick()
        button("Flat").performClick()
        compose.onNode(chip("Flat")).assertExists()
        compose.onAllNodes(hasText("₹70")).onFirst().assertExists()
        compose.onAllNodes(hasText("₹370")).assertCountEquals(0)

        button("Food").performScrollTo().performClick()
        compose.onNodeWithText("Flat dinner").assertExists()
        compose.onNodeWithText("Goa trip dinner").assertDoesNotExist()
    }

    @Test
    fun `amounts that do not add up are not saved`() {
        runBlocking { groups.addExamples() }
        start()
        button("Goa trip").performClick()
        compose.onNodeWithContentDescription("Add expense").performClick()
        field("Total").performTextInput("100")
        button("By amount").performScrollTo().performClick()
        number("Share of Bilal").performScrollTo().performTextReplacement("50")
        saveExpense().performClick()
        val before = groups.expenses.value.size
        compose.onNodeWithText("too much", substring = true).assertExists()

        number("Share of You").performScrollTo().performTextReplacement("10.50")
        number("Share of Chen").performScrollTo().performTextReplacement("39.50")
        compose.onNodeWithText("Adds up").assertExists()
        saveExpense().performClick()
        compose.waitForIdle()

        assertEquals(before + 1, groups.expenses.value.size)
        assertEquals(listOf(10_50L, 50_00L, 39_50L), groups.expenses.value.last().shares.map { it.paise })
    }

    @Test
    fun `split a bill by item`() {
        runBlocking { groups.addExamples() }
        start()
        button("Goa trip").performClick()
        compose.onNodeWithContentDescription("Add expense").performClick()
        button("By item").performScrollTo().performClick()

        field("Item 1").performScrollTo().performTextInput("Pizza")
        number("Price of Pizza").performScrollTo().performTextReplacement("500")
        button("Done").performClick()
        compose.onNodeWithText("Choose who had it").assertExists()
        button("You").performScrollTo().performClick()
        button("Bilal").performScrollTo().performClick()

        button("Add item").performScrollTo().performClick()
        field("Item 2").performScrollTo().performTextInput("Fries")
        number("Price of Fries").performScrollTo().performTextReplacement("300")
        compose.onAllNodes(hasText("Chen") and hasClickAction())[1].performScrollTo().performClick()
        number("Tax and service").performScrollTo().performTextReplacement("40")
        button("Done").performClick()
        // The total was never typed, so it comes from the bill, also after changing the bill again.
        field("Total").performScrollTo().assertTextContains("840")
        button("Edit items").performScrollTo().performClick()
        number("Tip").performScrollTo().performTextReplacement("80")
        button("Done").performClick()
        field("Total").performScrollTo().assertTextContains("920")
        button("Edit items").performScrollTo().performClick()
        number("Tip").performScrollTo().performTextReplacement("")
        button("Done").performClick()
        saveExpense().performClick()
        compose.waitForIdle()

        val saved = groups.expenses.value.last()
        assertEquals(840_00L, saved.totalPaise)
        assertEquals(mapOf("me" to 262_50L, "b" to 262_50L, "c" to 315_00L), saved.shares.associate { it.memberId to it.paise })
        assertEquals(listOf("Pizza", "Fries", ""), saved.items.map { it.name })
    }

    @Test
    fun `a bill that does not match the total is explained and can correct it`() {
        runBlocking { groups.addExamples() }
        start()
        button("Goa trip").performClick()
        compose.onNodeWithContentDescription("Add expense").performClick()
        field("Total").performTextInput("100")
        button("By item").performScrollTo().performClick()
        number("Price of Item 1").performScrollTo().performTextReplacement("90")
        button("Everyone").performScrollTo().performClick()
        button("Unequal portions").performScrollTo().performClick()
        compose.onNodeWithContentDescription("One portion more of Item 1 for Chen", useUnmergedTree = true).performScrollTo().performClick()
        button("Done").performClick()
        compose.onNodeWithText("₹10 left").assertExists()

        button("Make the total ₹90").performScrollTo().performClick()
        button("Done").performClick()
        saveExpense().performClick()
        compose.waitForIdle()

        assertEquals(mapOf("me" to 22_50L, "b" to 22_50L, "c" to 45_00L), groups.expenses.value.last().shares.associate { it.memberId to it.paise })
    }

    @Test
    fun `several people can pay, and someone can be left out`() {
        runBlocking { groups.addExamples() }
        start()
        button("Goa trip").performClick()
        compose.onNodeWithContentDescription("Add expense").performClick()
        field("Total").performTextInput("100")
        button("Several people").performScrollTo().performClick()
        number("Amount paid by You").performScrollTo().performTextReplacement("60")
        number("Amount paid by Bilal").performScrollTo().performTextReplacement("40")
        inSplit("Bilal").performScrollTo().performClick()
        saveExpense().performClick()
        compose.waitForIdle()

        val saved = groups.expenses.value.last()
        assertEquals(listOf("me" to 60_00L, "b" to 40_00L), saved.paid.map { it.memberId to it.paise })
        assertEquals(SplitType.Equal, saved.splitType)
        assertEquals(setOf("me", "b"), saved.shares.map { it.memberId }.toSet())
    }

    @Test
    fun `an expense can be opened, deleted and brought back`() {
        runBlocking { groups.addExamples() }
        start()
        button("Goa trip").performClick()
        button("Dinner").performClick()
        compose.onNodeWithContentDescription("Delete expense").performClick()
        compose.waitForIdle()
        assertTrue(groups.expenses.value.none { it.id == "dinner" })

        button("Undo").performClick()
        compose.waitForIdle()
        assertTrue(groups.expenses.value.any { it.id == "dinner" })
    }

    @Test
    fun `the history shows earlier versions and can bring them back`() {
        runBlocking { groups.addExamples() }
        start()
        button("Goa trip").performClick()
        compose.onNodeWithContentDescription("History").performClick()
        button("Changed by Bilal").performScrollTo().performClick()
        compose.onNodeWithText("This is the current version.").assertExists()

        button("Added by You").performScrollTo().performClick()
        button("Use this version").performScrollTo().performClick()
        compose.waitForIdle()

        assertEquals("h1", groups.restoredVersion)
    }

    @Test
    fun `an invitation is created and shown as a link and QR code`() {
        runBlocking { groups.addExamples() }
        start()
        button("Goa trip").performClick()
        compose.onNodeWithContentDescription("People").performClick()
        button("Invite someone new").performScrollTo().performClick()
        button("Create invitation link").performClick()
        compose.waitForIdle()

        assertEquals(1, storage.invites.created)
        compose.onNodeWithContentDescription("QR code of the invitation").assertExists()
        button("Send link").assertExists()
    }

    @Test
    fun `joining asks first, then who you are`() {
        var isJoined by mutableStateOf(false)
        compose.setContent {
            ExpenseTheme {
                if (isJoined) {
                    WhoScreen("goa", {}, {})
                } else {
                    JoinScreen("https://rhlshlt.github.io/join/#good", {}, {}, onJoined = { joined = it }, onOpenGroup = {})
                }
            }
        }
        compose.onNodeWithText("Invited by Asha Rao").assertExists()
        assertTrue("nothing happens before agreeing", groups.groups.value.isEmpty())
        button("Join group").performClick()
        compose.waitForIdle()
        assertEquals("goa", joined)

        isJoined = true
        compose.waitForIdle()
        button("Bilal").assertIsSelected()
        button("Continue").performClick()
        compose.waitForIdle()
        assertEquals("b" to "Bilal", storage.invites.claimed)
    }

    @Test
    fun `a personal invitation joins as that person without asking who they are`() {
        var opened: String? = null
        compose.setContent {
            ExpenseTheme { JoinScreen("https://rhlshlt.github.io/join/#forbilal", {}, {}, onJoined = { joined = it }, onOpenGroup = { opened = it }) }
        }
        compose.onNodeWithText("Join Goa trip as Bilal?").assertExists()
        button("This isn't me").assertExists()
        button("Join as Bilal").performClick()
        compose.waitForIdle()

        assertEquals("goa", opened)
        assertEquals(null, joined)
        assertEquals("b" to "Bilal", storage.invites.claimed)
    }

    @Test
    fun `people are listed with what they are, and a guest gets a link of their own`() {
        runBlocking { groups.addExamples() }
        start()
        button("Goa trip").performClick()
        compose.onNodeWithContentDescription("People").performClick()
        compose.waitForIdle()

        compose.onAllNodes(hasText("Added by name")).fetchSemanticsNodes().let { assertEquals(2, it.size) }
        compose.onAllNodes(hasText("Invite") and hasClickAction())[0].performClick()
        button("Create invitation link").performClick()
        compose.waitForIdle()

        assertEquals("b", storage.invites.createdFor)
        compose.onNodeWithText("Invite Bilal").assertExists()
        button("Send by email").assertExists()
        button("Stop all invitation links").assertDoesNotExist()
    }

    @Test
    fun `a group that is not on this phone says so instead of staying empty`() {
        compose.setContent {
            ExpenseTheme { GroupScreen("not-here", {}, {}, {}, {}, {}, {}, {}, {}, {}) }
        }
        compose.onNodeWithText("This group is not on this phone yet").assertIsDisplayed()
    }

    @Test
    fun `a name from another group is offered once, and not when it is typed already`() {
        runBlocking { groups.addExamples() }
        start()
        button("Goa trip").performClick()
        compose.onNodeWithContentDescription("Edit group").performClick()
        button("Dev").performScrollTo().assertIsDisplayed()

        field("Add a person").performScrollTo().performTextInput("Dev")
        button("Dev").assertDoesNotExist()
        button("Save").performClick()
        compose.waitForIdle()
        assertEquals(1, groups.groups.value.first { it.id == "goa" }.members.count { it.name == "Dev" })
    }

    @Test
    fun `"This isn't me" leaves a personal invitation without joining`() {
        var isClosed = false
        compose.setContent {
            ExpenseTheme { JoinScreen("https://rhlshlt.github.io/join/#forbilal", { isClosed = true }, {}, onJoined = { joined = it }, onOpenGroup = {}) }
        }
        button("This isn't me").performClick()
        compose.waitForIdle()

        assertTrue(isClosed)
        assertTrue("nothing was joined", groups.groups.value.isEmpty())
        assertEquals(null, storage.invites.claimed)
    }

    @Test
    fun `a link that does not work is explained`() {
        compose.setContent { ExpenseTheme { JoinScreen("https://rhlshlt.github.io/join/#bad", {}, {}, {}, {}) } }
        compose.onNodeWithText("does not work", substring = true).assertExists()
        button("Join group").assertDoesNotExist()
    }

    @Test
    fun `someone who is not signed in is sent to sign in first`() {
        storage.accounts.status.value = AccountStatus.SignedOut
        var signIn = false
        compose.setContent { ExpenseTheme { JoinScreen("https://rhlshlt.github.io/join/#good", {}, onSignIn = { signIn = true }, {}, {}) } }
        button("Sign in").performClick()
        assertTrue(signIn)
        assertEquals("a place is kept for them", "https://rhlshlt.github.io/join/#good", storage.accounts.invitation)
    }

    private var joined: String? = null

    @Test
    fun `someone who still owes money cannot be removed`() {
        runBlocking { groups.addExamples() }
        start()
        button("Goa trip").performClick()
        compose.onNodeWithContentDescription("Edit group").performClick()
        compose.onNodeWithContentDescription("Remove Bilal").performScrollTo().performClick()

        compose.onNodeWithText("Bilal has to settle up first.").assertExists()
    }

    @Test
    fun `a comment is written under an expense and can be taken back`() {
        runBlocking { groups.addExamples() }
        start()
        button("Goa trip").performClick()
        button("Dinner").performClick()
        compose.onNodeWithText("No comments yet.").performScrollTo().assertIsDisplayed()
        field("Write a comment").performScrollTo().performTextInput("I had two slices")
        compose.onNodeWithContentDescription("Send comment").performClick()
        compose.waitForIdle()

        assertEquals(listOf("I had two slices"), groups.comments.value.map { it.text })
        compose.onNodeWithText("I had two slices").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove your comment").performClick()
        compose.waitForIdle()
        assertTrue(groups.comments.value.isEmpty())
    }

    private fun sharedTrip() = runBlocking {
        groups.saveGroup(
            Group("trip", "Trip", "travel", listOf(Member("me", "", isMe = true, hasAccount = true), Member("r", "Ravi", hasAccount = true), Member("c", "Chen"))),
        )
    }

    @Test
    fun `someone with the app is asked about first, and loses access when the group is saved`() {
        sharedTrip()
        start()
        button("Trip").performClick()
        compose.onNodeWithContentDescription("Edit group").performClick()
        compose.onNodeWithContentDescription("Remove Ravi").performScrollTo().performClick()
        compose.onNodeWithText("Remove Ravi?").assertIsDisplayed()
        button("Remove").performClick()
        button("Save").performClick()
        compose.waitForIdle()

        assertEquals(listOf("r"), storage.members.removed)
        assertEquals(listOf("me", "c"), groups.groups.value.single().members.map { it.id })
    }

    @Test
    fun `a refused removal saves nothing and says why`() {
        sharedTrip()
        storage.members.problem = InviteProblem.NotAdmin
        start()
        button("Trip").performClick()
        compose.onNodeWithContentDescription("Edit group").performClick()
        compose.onNodeWithContentDescription("Remove Ravi").performScrollTo().performClick()
        button("Remove").performClick()
        button("Save").performClick()

        compose.onNodeWithText("Only an admin can remove people who use the app.").performScrollTo().assertIsDisplayed()
        assertEquals(3, groups.groups.value.single().members.size)
    }

    private fun openPeople(group: String) {
        start()
        button(group).performClick()
        compose.onNodeWithContentDescription("People").performClick()
        compose.waitForIdle()
    }

    @Test
    fun `an admin removes someone from the list of people, after being asked`() {
        sharedTrip()
        openPeople("Trip")
        compose.onNodeWithContentDescription("Remove Ravi").performScrollTo().performClick()
        compose.onNodeWithText("Remove Ravi?").assertIsDisplayed()
        assertTrue("nothing happens before agreeing", storage.members.removed.isEmpty())
        button("Remove").performClick()
        compose.waitForIdle()

        assertEquals(listOf("r"), storage.members.removed)
    }

    @Test
    fun `removing a name that was only added also stops the link made for them`() {
        sharedTrip()
        runBlocking { storage.invites.create("trip", "c") }
        openPeople("Trip")
        compose.onNodeWithContentDescription("Remove Chen").performScrollTo().performClick()
        button("Remove").performClick()
        compose.waitForIdle()

        assertTrue("Chen does not have the app, so nobody loses access", storage.members.removed.isEmpty())
        assertTrue(storage.invites.open.isEmpty())
        assertFalse(groups.groups.value.single().members.first { it.id == "c" }.isActive)
    }

    @Test
    fun `someone who still owes money cannot be removed from the list of people`() {
        runBlocking { groups.addExamples() }
        openPeople("Goa trip")
        compose.onNodeWithContentDescription("Remove Bilal").performScrollTo().performClick()

        compose.onNodeWithText("Bilal has to settle up first.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Remove Bilal?").assertDoesNotExist()
    }

    @Test
    fun `a member who is not an admin can leave, but not remove anyone`() {
        sharedTrip()
        groups.groups.value = groups.groups.value.map { it.copy(isAdmin = false) }
        openPeople("Trip")
        compose.onNodeWithContentDescription("Remove Ravi").assertDoesNotExist()
        button("Leave group").performScrollTo().performClick()
        compose.onNodeWithText("Leave Trip?").assertIsDisplayed()
        compose.onAllNodes(hasText("Leave group") and hasClickAction()).onLast().performClick()
        compose.waitForIdle()

        compose.onNodeWithText("You are no longer in this group", substring = true).assertIsDisplayed()
    }

    @Test
    fun `leaving keeps the group, which can then only be looked at`() {
        sharedTrip()
        start()
        button("Trip").performClick()
        compose.onNodeWithContentDescription("Edit group").performClick()
        button("Leave group").performScrollTo().performClick()
        compose.onNodeWithText("Leave Trip?").assertIsDisplayed()
        compose.onAllNodes(hasText("Leave group") and hasClickAction()).onLast().performClick()
        compose.waitForIdle()

        compose.onNodeWithText("You are no longer in this group", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Add expense").assertDoesNotExist()
        compose.onNodeWithContentDescription("Invite people").assertDoesNotExist()
    }

    @Test
    fun `someone who still owes money cannot leave`() {
        runBlocking {
            groups.addExamples()
            val goa = groups.groups.value.first { it.id == "goa" }
            groups.saveGroup(goa.copy(members = goa.members.map { it.copy(hasAccount = true) }))
        }
        start()
        button("Goa trip").performClick()
        compose.onNodeWithContentDescription("Edit group").performClick()
        button("Leave group").performScrollTo().performClick()

        compose.onNodeWithText("Settle up first", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Leave Goa trip?").assertDoesNotExist()
    }

    @Test
    fun `an expense someone else added can only be looked at and commented on`() {
        runBlocking {
            groups.addExamples()
            val goa = groups.groups.value.first { it.id == "goa" }
            val shared = goa.copy(members = goa.members.map { it.copy(hasAccount = true) })
            groups.saveGroup(shared)
            val dinner = groups.expenses.value.first { it.id == "dinner" }
            groups.saveExpense(dinner.copy(paid = listOf(Paid("b", dinner.totalPaise)), createdBy = "b"), null)
        }
        start()
        button("Goa trip").performClick()
        button("Dinner").performClick()

        compose.onNodeWithText("Only the person who added this, or who paid", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Added by Bilal").assertIsDisplayed()
        compose.onNodeWithContentDescription("Delete expense").assertDoesNotExist()
        button("Save").assertDoesNotExist()
        field("Write a comment").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `only an admin changes the group's name, but anyone may add people`() {
        runBlocking { groups.addExamples() }
        groups.groups.value = groups.groups.value.map { if (it.id == "goa") it.copy(isAdmin = false) else it }
        start()
        button("Goa trip").performClick()
        compose.onNodeWithContentDescription("Edit group").performClick()

        compose.onNodeWithText("Only an admin can change", substring = true).assertIsDisplayed()
        field("Group name").assertDoesNotExist()
        compose.onNodeWithContentDescription("Delete group").assertDoesNotExist()
        field("Add a person").performTextInput("Dev")
        button("Save").performClick()
        compose.waitForIdle()
        assertTrue(groups.groups.value.first { it.id == "goa" }.members.any { it.name == "Dev" })
    }

    @Test
    fun `saving a group says how it was when editing started`() {
        runBlocking { groups.addExamples() }
        val opened = groups.groups.value.first { it.id == "goa" }
        start()
        button("Goa trip").performClick()
        compose.onNodeWithContentDescription("Edit group").performClick()
        compose.waitForIdle()
        // Dev joins while the page is open.
        groups.groups.value = groups.groups.value.map {
            if (it.id == "goa") it.copy(members = it.members + Member("d", "Dev", hasAccount = true)) else it
        }
        button("Save").performClick()
        compose.waitForIdle()

        assertEquals(opened, groups.editedFrom)
    }

    private fun start() {
        compose.setContent { ExpenseTheme { ExpenseApp(openLock(), null) } }
        button("Groups").performClick()
    }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction() and !hasSetTextAction())

    /** One of the choices in the list behind "For", not the button that shows the current one. */
    private fun button(text: String, inSheet: Boolean) =
        compose.onNode(hasText(text) and SemanticsMatcher("is a choice: $inSheet") { it.config.contains(SemanticsProperties.Selected) == inSheet })

    /** A row that says what tapping it does, for screen readers. */
    private fun clickLabel(label: String) = SemanticsMatcher("click label is $label") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }

    /** A filter chip, not a tab with the same text. */
    private fun chip(text: String) = hasText(text) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)

    /** A new group expense's button names the group: "Save to Goa trip". */
    private fun saveExpense() = compose.onNode(hasText("Save to ", substring = true) and hasClickAction())

    /** Someone's row under "Split", not the choice of who paid. */
    private fun inSplit(name: String) = compose.onNode(hasText(name) and isToggleable())
    private fun field(label: String) = compose.onNode(hasText(label) and hasSetTextAction())
    private fun number(label: String) = compose.onNode(hasContentDescription(label) and hasSetTextAction())
}
