package io.github.rhlshlt.expensetracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.rhlshlt.expensetracker.domain.ActivityAction
import io.github.rhlshlt.expensetracker.domain.Group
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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Version 2, phase 2: personal invitations, open links, admins, and history about people. */
@RunWith(AndroidJUnit4::class)
class PeopleTest {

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
        val members = EncryptedMembersRepository(provider, connection, sync) { ++time }

        init {
            phones += this
            server.publicKeys[user] = key.publicKey
        }

        override suspend fun signedInUser() = user
        override fun accountKey() = key
        override suspend fun displayName() = user

        suspend fun group() = groups.groups.first().single()

        /** As the join screen does: a personal link joins as that person straight away. */
        suspend fun joinWith(link: String) {
            val preview = invites.preview(link)
            invites.join(link)
            invites.claim(preview.groupId, preview.forMemberId, preview.forName ?: user)
        }
    }

    private val goa = Group(
        "00000000-0000-4000-8000-000000000a01", "Goa trip", "travel",
        listOf(Member(ME, "", isMe = true), Member(PRIYA, "Priya"), Member(CHEN, "Chen")),
    )

    @After
    fun tearDown() = phones.forEach { it.database.close() }

    private suspend fun problem(block: suspend () -> Unit): InviteProblem = try {
        block()
        throw AssertionError("This should have failed")
    } catch (e: InviteException) {
        e.problem
    }

    @Test
    fun `a personal invitation joins as that person, once`() = runBlocking {
        val asha = Phone("asha")
        asha.groups.saveGroup(goa)
        val link = asha.invites.create(goa.id, PRIYA)

        val priya = Phone("priya")
        val preview = priya.invites.preview(link)
        assertEquals(PRIYA, preview.forMemberId)
        assertEquals("Priya", preview.forName)
        priya.joinWith(link)

        assertEquals(PRIYA, priya.group().me?.id)
        asha.sync.syncNow()
        assertTrue(asha.group().members.first { it.id == PRIYA }.hasAccount)
        val joined = asha.groups.activity.first().single { it.action == ActivityAction.Joined }
        assertEquals(PRIYA, joined.recordId)
        assertEquals("a personal link works once", InviteProblem.NotValid, problem { Phone("dev").invites.preview(link) })
        assertTrue("nothing is open any more", asha.invites.open(goa.id).isEmpty())
    }

    @Test
    fun `a new personal invitation stops the older one, and one link can be stopped alone`() = runBlocking {
        val asha = Phone("asha")
        asha.groups.saveGroup(goa)
        val first = asha.invites.create(goa.id, PRIYA)
        val second = asha.invites.create(goa.id, PRIYA)
        val anyone = asha.invites.create(goa.id)
        val forChen = asha.invites.create(goa.id, CHEN)

        val open = asha.invites.open(goa.id)
        assertEquals(setOf(PRIYA, null, CHEN), open.map { it.forMemberId }.toSet())
        val dev = Phone("dev")
        assertEquals(InviteProblem.NotValid, problem { dev.invites.preview(first) })
        assertEquals(PRIYA, dev.invites.preview(second).forMemberId)

        asha.invites.stop(goa.id, open.first { it.forMemberId == null }.id)
        assertEquals(InviteProblem.NotValid, problem { dev.invites.preview(anyone) })
        assertEquals(CHEN, dev.invites.preview(forChen).forMemberId)
        assertEquals("only admins see them", InviteProblem.NotAdmin, problem { dev.invites.open(goa.id) })
    }

    @Test
    fun `a name taken off the group stays in its history only if it was used`() = runBlocking {
        val asha = Phone("asha")
        asha.groups.saveGroup(goa)
        val tea = SharedExpense(
            TAXI, goa.id, "Tea", "system:food", 100_00, LocalDate.of(2026, 12, 18), SplitType.Equal,
            listOf(Paid(ME, 100_00)), listOf(Share(ME, 50_00), Share(CHEN, 50_00)),
        )
        asha.groups.saveExpense(tea, null)
        for (id in listOf(PRIYA, CHEN, ME)) asha.groups.removeGuest(goa.id, id)

        val members = asha.group().members
        assertTrue("never used, so gone", members.none { it.id == PRIYA })
        assertFalse("used, so shown as someone who left", members.first { it.id == CHEN }.isActive)
        assertTrue("the user stays", members.first { it.id == ME }.isActive)
        assertEquals(1, asha.groups.expenses.first().size)
    }

    @Test
    fun `someone who joined with the app is not taken off like a name`() = runBlocking {
        val asha = Phone("asha")
        asha.groups.saveGroup(goa)
        Phone("priya").joinWith(asha.invites.create(goa.id, PRIYA))
        asha.sync.syncNow()
        asha.groups.removeGuest(goa.id, PRIYA)
        assertTrue(asha.group().members.first { it.id == PRIYA }.isActive)
    }

    @Test
    fun `admins can make others admins, and a group always keeps one`() = runBlocking {
        val asha = Phone("asha")
        asha.groups.saveGroup(goa)
        val chen = Phone("chen").apply { joinWith(asha.invites.create(goa.id, CHEN)) }
        asha.sync.syncNow()
        assertEquals(setOf(ME), asha.members.admins(goa.id))
        assertEquals(InviteProblem.NotAdmin, problem { chen.members.setAdmin(goa.id, CHEN, true) })

        asha.members.setAdmin(goa.id, CHEN, true)
        assertEquals(setOf(ME, CHEN), asha.members.admins(goa.id))
        chen.sync.syncNow()
        assertTrue("a new admin may invite", chen.invites.create(goa.id).isNotEmpty())
        assertTrue(chen.groups.activity.first().any { it.action == ActivityAction.MadeAdmin && it.recordId == CHEN })

        chen.members.setAdmin(goa.id, ME, false)
        assertEquals(InviteProblem.LastAdmin, problem { chen.members.setAdmin(goa.id, CHEN, false) })
    }

    @Test
    fun `someone who joins owns what they paid for before they had the app`() = runBlocking {
        val asha = Phone("asha")
        asha.groups.saveGroup(goa)
        val taxi = SharedExpense(
            TAXI, goa.id, "Taxi", "system:transport", 600_00, LocalDate.of(2026, 12, 21), SplitType.Equal,
            listOf(Paid(CHEN, 600_00)), listOf(Share(ME, 200_00), Share(PRIYA, 200_00), Share(CHEN, 200_00)),
        )
        asha.groups.saveExpense(taxi, null)
        asha.sync.syncNow()
        assertEquals(setOf("asha"), server.owners[goa.id to TAXI])

        val chen = Phone("chen").apply { joinWith(asha.invites.create(goa.id, CHEN)) }
        asha.sync.syncNow()
        assertEquals(setOf("asha", "chen"), server.owners[goa.id to TAXI])

        chen.sync.syncNow()
        assertTrue(chen.groups.expenses.first().single().mayBeChangedIn(chen.group()))
        chen.groups.saveExpense(taxi.copy(title = "Taxi to the airport"), null)
        chen.sync.syncNow()
        asha.sync.syncNow()
        assertEquals("Taxi to the airport", asha.groups.expenses.first().single().title)
    }

    private companion object {
        const val ME = "00000000-0000-4000-8000-000000000b01"
        const val PRIYA = "00000000-0000-4000-8000-000000000b04"
        const val CHEN = "00000000-0000-4000-8000-000000000b03"
        const val TAXI = "00000000-0000-4000-8000-0000000000d3"
    }
}
