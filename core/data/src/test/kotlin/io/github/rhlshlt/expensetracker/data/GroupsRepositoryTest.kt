package io.github.rhlshlt.expensetracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.AccountType
import io.github.rhlshlt.expensetracker.domain.ActivityAction
import io.github.rhlshlt.expensetracker.domain.BillItem
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.Group
import io.github.rhlshlt.expensetracker.domain.GroupLedger
import io.github.rhlshlt.expensetracker.domain.GroupMode
import io.github.rhlshlt.expensetracker.domain.GroupPartKind
import io.github.rhlshlt.expensetracker.domain.ItemKind
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.domain.Paid
import io.github.rhlshlt.expensetracker.domain.Settlement
import io.github.rhlshlt.expensetracker.domain.Share
import io.github.rhlshlt.expensetracker.domain.SharedExpense
import io.github.rhlshlt.expensetracker.domain.SplitType
import io.github.rhlshlt.expensetracker.domain.asOwnShares
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GroupsRepositoryTest {

    private var time = 1_000L
    private val date = LocalDate.of(2026, 12, 14)
    private lateinit var database: ExpenseDatabase
    private lateinit var groups: GroupsRepository
    private lateinit var personal: PersonalRepository

    private val goa = Group("goa", "Goa trip", "travel", listOf(Member("me", "", isMe = true), Member("b", "Bilal"), Member("c", "Chen")))

    private val dinner = SharedExpense(
        "dinner", "goa", "Dinner", "system:food", 840_00, date, SplitType.Exact,
        paid = listOf(Paid("me", 840_00)),
        shares = listOf(Share("me", 367_50), Share("b", 262_50), Share("c", 210_00)),
    )

    @Before
    fun setUp() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, ExpenseDatabase::class.java).build()
        val provider = DatabaseProvider("Cash") { database }
        groups = RoomGroupsRepository(provider) { time++ }
        personal = RoomPersonalRepository(provider) { time++ }
        personal.saveAccount(Account("bank", "Bank", AccountType.Bank, 10_000_00))
        groups.saveGroup(goa)
    }

    @After
    fun tearDown() = database.close()

    private suspend fun bank() = personal.accounts.first().first { it.id == "bank" }.balancePaise
    private suspend fun spent() = personal.entries.first().sumOf { it.spendingPaise }
    private suspend fun income() = personal.entries.first().sumOf { it.incomePaise }
    private suspend fun owed() =
        GroupLedger(groups.groups.first().single(), groups.expenses.first(), groups.settlements.first()).myBalance

    @Test
    fun `groups, expenses and settlements come back as they were saved`() = runBlocking {
        val percent = dinner.copy(
            id = "cab", splitType = SplitType.Percent, totalPaise = 100,
            paid = listOf(Paid("b", 60), Paid("c", 40)), shares = listOf(Share("me", 50, 50_00), Share("c", 50, 50_00)),
        )
        val settlement = Settlement("s", "goa", "b", "c", 10, date)
        groups.saveExpense(dinner, "bank")
        groups.saveExpense(percent, null)
        groups.saveSettlement(settlement, null)

        // Made on this phone, so the user is its admin; and the user added everything.
        assertEquals(listOf(goa.copy(isAdmin = true)), groups.groups.first())
        assertEquals(setOf(dinner.copy(createdBy = "me"), percent.copy(createdBy = "me")), groups.expenses.first().toSet())
        assertEquals(listOf(settlement.copy(createdBy = "me")), groups.settlements.first())
        assertEquals("bank", groups.accountOf("dinner"))
        assertNull(groups.accountOf("cab"))
    }

    @Test
    fun `the items of a bill are kept`() = runBlocking {
        val bill = dinner.copy(
            splitType = SplitType.Items,
            items = listOf(
                BillItem("1", ItemKind.Item, "Pizza", 500_00, mapOf("me" to 1, "b" to 1)),
                BillItem("2", ItemKind.Item, "Coke", 100_00, mapOf("me" to 2)),
                BillItem("3", ItemKind.Item, "Fries", 200_00, mapOf("c" to 1)),
                BillItem("4", ItemKind.Tax, paise = 40_00),
            ),
        )
        groups.saveExpense(bill, "bank")

        assertEquals(bill.copy(createdBy = "me"), groups.expenses.first().single())
    }

    @Test
    fun `paying for everyone costs the account the whole bill but counts only my share`() = runBlocking {
        groups.saveExpense(dinner, "bank")

        assertEquals(9_160_00L, bank())
        assertEquals(367_50L, spent())
        assertEquals(472_50L, owed())
        val entry = personal.entries.first().single()
        assertEquals("Goa trip", entry.group?.groupName)
        assertEquals(840_00L, entry.group?.paidPaise)
        assertEquals("bank", entry.accountId)
    }

    @Test
    fun `being paid back fills the account and is not income`() = runBlocking {
        groups.saveExpense(dinner, "bank")
        groups.saveSettlement(Settlement("s", "goa", "b", "me", 262_50, date), "bank")

        assertEquals(9_422_50L, bank())
        assertEquals(367_50L, spent())
        assertEquals(0L, income())
        assertEquals(210_00L, owed())
        val entry = personal.entries.first().first { it.id == "s" }
        assertEquals(GroupPartKind.Received, entry.group?.kind)
        assertEquals("Bilal", entry.description)
    }

    @Test
    fun `someone else paying adds my share without touching my accounts`() = runBlocking {
        groups.saveExpense(dinner.copy(paid = listOf(Paid("b", 840_00))), null)
        assertEquals(10_000_00L, bank())
        assertEquals(367_50L, spent())
        assertEquals(-367_50L, owed())

        groups.saveSettlement(Settlement("s", "goa", "me", "b", 367_50, date), "bank")
        assertEquals(9_632_50L, bank())
        assertEquals("settling is not spending again", 367_50L, spent())
        assertEquals(0L, owed())
    }

    @Test
    fun `changing who paid, or the account, never counts anything twice`() = runBlocking {
        groups.saveExpense(dinner, "bank")
        groups.saveExpense(dinner, "bank")
        assertEquals(9_160_00L, bank())

        personal.saveAccount(Account("card", "Card", AccountType.Credit, 0))
        groups.saveExpense(dinner, "card")
        assertEquals(10_000_00L, bank())

        groups.saveExpense(dinner.copy(paid = listOf(Paid("b", 840_00))), null)
        assertEquals(0L, personal.accounts.first().first { it.id == "card" }.balancePaise)

        groups.saveExpense(dinner.copy(paid = listOf(Paid("b", 440_00), Paid("me", 400_00))), "bank")
        assertEquals(9_600_00L, bank())
    }

    @Test
    fun `deleting a record undoes all its effects and restoring brings them back`() = runBlocking {
        groups.saveExpense(dinner, "bank")
        groups.deleteRecord("dinner")
        assertEquals(10_000_00L, bank())
        assertEquals(0L, spent())
        assertEquals(0L, owed())

        groups.restoreRecord("dinner")
        assertEquals(9_160_00L, bank())
        assertEquals(367_50L, spent())
    }

    @Test
    fun `restoring does not bring back a payment that was dropped earlier`() = runBlocking {
        groups.saveExpense(dinner, "bank")
        groups.saveExpense(dinner.copy(paid = listOf(Paid("b", 840_00))), null)
        groups.deleteRecord("dinner")
        groups.restoreRecord("dinner")

        assertEquals(10_000_00L, bank())
        assertEquals(-367_50L, owed())
    }

    @Test
    fun `deleting a group leaves personal money as if it never existed`() = runBlocking {
        personal.saveEntry(Entry("tea", EntryType.Expense, "bank", null, 20_00, "system:food", "Tea", date))
        groups.saveExpense(dinner, "bank")
        groups.saveSettlement(Settlement("s", "goa", "b", "me", 262_50, date), "bank")

        groups.deleteGroup("goa")

        assertTrue(groups.groups.first().isEmpty())
        assertTrue(groups.expenses.first().isEmpty())
        assertEquals(9_980_00L, bank())
        assertEquals(listOf("tea"), personal.entries.first().map { it.id })
    }

    @Test
    fun `an expense that does not involve me stays out of my entries`() = runBlocking {
        groups.saveExpense(dinner.copy(paid = listOf(Paid("b", 840_00)), shares = listOf(Share("b", 400_00), Share("c", 440_00))), null)
        groups.saveSettlement(Settlement("s", "goa", "c", "b", 440_00, date), null)

        assertTrue(personal.entries.first().isEmpty())
    }

    @Test
    fun `paying only for others costs money but is not spending`() = runBlocking {
        groups.saveExpense(dinner.copy(shares = listOf(Share("b", 840_00))), "bank")

        assertEquals(9_160_00L, bank())
        assertEquals(0L, spent())
        assertEquals(1, personal.entries.first().size)
    }

    @Test
    fun `an account used only by a group is archived and not deleted`() = runBlocking {
        groups.saveExpense(dinner, "bank")
        personal.removeAccount("bank")

        assertTrue(personal.accounts.first().first { it.id == "bank" }.isArchived)
    }

    @Test
    fun `every change is in the history and an older version can be used again`() = runBlocking {
        groups.saveExpense(dinner, "bank")
        groups.saveExpense(dinner, "bank") // nothing changed, so nothing to note
        groups.saveExpense(dinner.copy(title = "Big dinner", totalPaise = 900_00, paid = listOf(Paid("me", 900_00)), shares = listOf(Share("b", 900_00))), "bank")
        groups.deleteRecord("dinner")

        val history = groups.activity.first()
        assertEquals(listOf(ActivityAction.Deleted, ActivityAction.Changed, ActivityAction.Added), history.map { it.action })
        assertEquals("me", history.first().memberId)

        groups.restoreVersion(history.last().id)
        assertEquals(dinner.copy(createdBy = "me"), groups.expenses.first().single())
        assertEquals(9_160_00L, bank())
        assertEquals(ActivityAction.Restored, groups.activity.first().first().action)
    }

    @Test
    fun `an expense from before there was a history starts with how it was`() = runBlocking {
        groups.saveExpense(dinner, "bank")
        groups.activity.first().forEach { database.activities().remove(it.id) }

        groups.saveExpense(dinner.copy(title = "Lunch"), "bank")

        assertEquals(listOf("Lunch", "Dinner"), groups.activity.first().map { it.expense?.title })
    }

    @Test
    fun `in a group that only records spending, what I paid is what I spent, and changing it is in the history`() = runBlocking {
        groups.saveGroup(goa.copy(mode = GroupMode.Tracking))
        val paid = listOf(Paid("me", 900_00))
        groups.saveExpense(SharedExpense("shop", "goa", "Groceries", "system:food", 900_00, date, SplitType.Exact, paid, paid.asOwnShares()), "bank")

        assertEquals(GroupMode.Tracking, groups.groups.first().single().mode)
        assertEquals(900_00L, spent())
        assertEquals(0L, owed())

        groups.saveGroup(groups.groups.first().single().copy(mode = GroupMode.Split))
        assertEquals(ActivityAction.SwitchedToSplit, groups.activity.first().first().action)
        assertEquals("what was recorded stays", 900_00L, spent())
    }

    @Test
    fun `an expense from before Version 2 is owned by whoever its history says added it`() = runBlocking {
        groups.saveExpense(dinner, "bank")
        database.openHelper.writableDatabase.execSQL("UPDATE expenses SET created_by = NULL")

        assertEquals("me", groups.expenses.first().single().createdBy)
        groups.activity.first().forEach { database.activities().remove(it.id) }
        assertNull("nobody knows, so it stays open to everyone", groups.expenses.first().single().createdBy)
    }

    @Test
    fun `members can be renamed, retired and removed`() = runBlocking {
        val changed = goa.copy(name = "Goa 2026", members = listOf(goa.members[0], Member("b", "Bilal K", isActive = false), Member("d", "Dev")))
        groups.saveGroup(changed)

        assertEquals(changed.copy(isAdmin = true), groups.groups.first().single())
    }

    @Test
    fun `what changed while the user was editing the group stays`() = runBlocking {
        val before = groups.groups.first().single()
        // Meanwhile Dev joins with the app, Bilal's name is corrected, and another admin picks a new icon.
        val bilal = database.groups().members("goa").first { it.id == "b" }
        database.groups().saveMembers(
            listOf(bilal.copy(name = "Bilal K"), MemberEntity("d", "goa", "Dev", "active", 5_000, 5_000, userId = "dev")),
        )
        database.groups().saveGroup(checkNotNull(database.groups().group("goa")).copy(icon = "food"))

        groups.saveGroup(before.copy(name = "Goa 2026", members = before.members.filter { it.id != "c" } + Member("e", "Esha")), before)

        val after = groups.groups.first().single()
        assertEquals("Goa 2026", after.name)
        assertEquals("food", after.icon)
        assertEquals(setOf("", "Bilal K", "Dev", "Esha"), after.members.filter { it.isActive }.map { it.name }.toSet())
        assertTrue("Dev still has the app", after.members.first { it.id == "d" }.hasAccount)
        assertEquals("nothing to send for Dev", 5_000L, database.groups().members("goa").first { it.id == "d" }.updatedAt)
    }

    @Test
    fun `someone taken out just after they joined with the app stays, because they still have access`() = runBlocking {
        val before = groups.groups.first().single()
        val joined = database.groups().members("goa").filter { it.id != "me" }.map { it.copy(userId = "user-${it.id}") }
        database.groups().saveMembers(joined)

        // One is gone from the list, and the other only marked as removed.
        val members = before.members.filter { it.id != "b" }.map { if (it.id == "c") it.copy(isActive = false) else it }
        groups.saveGroup(before.copy(members = members), before)

        val after = groups.groups.first().single().members
        assertEquals(setOf("me", "b", "c"), after.filter { it.isActive }.map { it.id }.toSet())
    }

    @Test
    fun `someone taken out just after an expense was added for them stays in the history`() = runBlocking {
        val before = groups.groups.first().single()
        groups.saveExpense(dinner, "bank")

        groups.saveGroup(before.copy(members = before.members.filter { it.id != "c" }), before)

        assertEquals(false, groups.groups.first().single().members.first { it.id == "c" }.isActive)
    }
}
