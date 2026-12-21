package io.github.rhlshlt.expensetracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.rhlshlt.expensetracker.domain.ActivityAction
import io.github.rhlshlt.expensetracker.domain.Group
import io.github.rhlshlt.expensetracker.domain.GroupLedger
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.domain.Paid
import io.github.rhlshlt.expensetracker.domain.Share
import io.github.rhlshlt.expensetracker.domain.SharedExpense
import io.github.rhlshlt.expensetracker.domain.SplitType
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Version 2: only whoever added an expense, or paid for it, may change it. The server decides. */
@RunWith(AndroidJUnit4::class)
class OwnersTest {

    private val server = FakeServer()
    private var time = 1_000_000L
    private val phones = mutableListOf<Phone>()

    private inner class Phone(val user: String, val key: AccountKey = AccountKey.create()) : InviteAccount {
        val connection = server.Connection(user)
        val database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            ExpenseDatabase::class.java,
        ).build()
        private val provider = DatabaseProvider("Cash") { database }
        val groups = RoomGroupsRepository(provider) { ++time }
        val sync = EncryptedSyncRepository(provider, connection, { key }, now = { time })
        val invites = EncryptedInviteRepository(provider, connection, this, sync) { ++time }
        val members = EncryptedMembersRepository(provider, connection, sync)

        init {
            phones += this
            server.publicKeys[user] = key.publicKey
        }

        override suspend fun signedInUser() = user
        override fun accountKey() = key
        override suspend fun displayName() = user

        suspend fun group() = groups.groups.first().single()
        suspend fun expense(id: String) = groups.expenses.first().single { it.id == id }
        suspend fun ledger() = GroupLedger(group(), groups.expenses.first(), groups.settlements.first())

        suspend fun join(from: Phone, memberId: String?) {
            invites.join(from.invites.create(goa.id))
            invites.claim(goa.id, memberId, user)
        }
    }

    private val goa = Group(
        "00000000-0000-4000-8000-000000000a01", "Goa trip", "travel",
        listOf(Member(ME, "", isMe = true), Member(BILAL, "Bilal"), Member(CHEN, "Chen")),
    )

    private fun expense(id: String, payer: String, title: String = "Paid by $payer") = SharedExpense(
        id, goa.id, title, "system:food", 300_00, LocalDate.of(2026, 12, 21), SplitType.Equal,
        listOf(Paid(payer, 300_00)), listOf(Share(ME, 100_00), Share(BILAL, 100_00), Share(CHEN, 100_00)),
    )

    /** Asha created the group and added a dinner she paid for; Bilal and Chen joined. */
    private suspend fun threePeople(): Triple<Phone, Phone, Phone> {
        val asha = Phone("asha")
        asha.groups.saveGroup(goa)
        asha.groups.saveExpense(expense(DINNER, ME), CASH)
        val bilal = Phone("bilal").apply { join(asha, BILAL) }
        val chen = Phone("chen").apply { join(asha, CHEN) }
        phones.forEach { it.sync.syncNow() }
        return Triple(asha, bilal, chen)
    }

    @After
    fun tearDown() = phones.forEach { it.database.close() }

    @Test
    fun `someone else's expense cannot be changed, and the attempt is kept in the history`() = runBlocking {
        val (asha, bilal, _) = threePeople()
        assertEquals(ME, bilal.expense(DINNER).createdBy)
        assertFalse(bilal.expense(DINNER).mayBeChangedIn(bilal.group()))
        assertTrue(asha.expense(DINNER).mayBeChangedIn(asha.group()))

        // As if Bilal's app let him.
        bilal.groups.saveExpense(expense(DINNER, ME, "Changed by Bilal"), null)
        bilal.sync.syncNow()

        assertEquals(SyncState.Synced, bilal.sync.status.first().state)
        assertEquals("Paid by $ME", bilal.expense(DINNER).title)
        val refused = bilal.groups.activity.first().single { it.action == ActivityAction.Refused }
        assertEquals("Changed by Bilal", refused.expense?.title)
        assertEquals(1, server.record(DINNER).rev)
        asha.sync.syncNow()
        assertEquals("Paid by $ME", asha.expense(DINNER).title)
        assertEquals(asha.ledger().balances, bilal.ledger().balances)
    }

    @Test
    fun `whoever paid may change an expense someone else added`() = runBlocking {
        val (asha, bilal, chen) = threePeople()
        bilal.groups.saveExpense(expense(LUNCH, CHEN), null)
        bilal.sync.syncNow()
        chen.sync.syncNow()
        assertEquals(setOf("bilal", "chen"), server.owners[goa.id to LUNCH])

        chen.groups.saveExpense(expense(LUNCH, CHEN, "Lunch, corrected"), CASH)
        chen.sync.syncNow()
        asha.groups.saveExpense(expense(LUNCH, CHEN, "Lunch, by the admin"), null)
        asha.sync.syncNow()

        bilal.sync.syncNow()
        assertEquals("Lunch, corrected", bilal.expense(LUNCH).title)
        assertEquals("Lunch, corrected", asha.expense(LUNCH).title)
        assertTrue(asha.groups.activity.first().any { it.action == ActivityAction.Refused })
    }

    @Test
    fun `when everyone who owns it has gone, the admin looks after it`() = runBlocking {
        val (asha, bilal, _) = threePeople()
        bilal.groups.saveExpense(expense(LUNCH, BILAL), null)
        bilal.sync.syncNow()
        asha.sync.syncNow()
        assertFalse(asha.expense(LUNCH).mayBeChangedIn(asha.group()))

        asha.members.remove(goa.id, BILAL)
        assertTrue(asha.expense(LUNCH).mayBeChangedIn(asha.group()))
        asha.groups.saveExpense(expense(LUNCH, BILAL, "Fixed by the admin"), null)
        asha.sync.syncNow()

        assertEquals(2, server.record(LUNCH).rev)
        assertTrue(asha.groups.activity.first().none { it.action == ActivityAction.Refused })
    }

    @Test
    fun `only admins change the group's name`() = runBlocking {
        val (asha, bilal, _) = threePeople()
        assertTrue(asha.group().isAdmin)
        assertFalse(bilal.group().isAdmin)

        bilal.groups.saveGroup(bilal.group().copy(name = "Bilal's trip"))
        bilal.sync.syncNow()
        assertEquals("Goa trip", bilal.group().name)

        asha.groups.saveGroup(asha.group().copy(name = "Goa 2026"))
        asha.sync.syncNow()
        bilal.sync.syncNow()
        assertEquals("Goa 2026", bilal.group().name)
    }

    @Test
    fun `records from before owners existed get them from their history`() = runBlocking {
        val (asha, bilal, _) = threePeople()
        bilal.groups.saveExpense(expense(LUNCH, BILAL), null)
        bilal.sync.syncNow()
        // As on a server from before Version 2: nobody owns anything.
        server.owners.clear()
        asha.database.openHelper.writableDatabase.execSQL("UPDATE sync_spaces SET owners_filled = 0")
        asha.database.openHelper.writableDatabase.execSQL("UPDATE expenses SET created_by = NULL")

        asha.sync.syncNow()

        assertEquals(setOf("asha"), server.owners[goa.id to DINNER])
        assertEquals(setOf("bilal"), server.owners[goa.id to LUNCH])
        assertNull("people stay open to everyone", server.owners[goa.id to BILAL])
        assertTrue(asha.database.sync().spaces().first { it.spaceId == goa.id }.ownersFilled)
    }

    private companion object {
        const val ME = "00000000-0000-4000-8000-000000000b01"
        const val BILAL = "00000000-0000-4000-8000-000000000b02"
        const val CHEN = "00000000-0000-4000-8000-000000000b03"
        const val CASH = "00000000-0000-4000-8000-000000000001"
        const val DINNER = "00000000-0000-4000-8000-0000000000d1"
        const val LUNCH = "00000000-0000-4000-8000-0000000000d2"
    }
}
