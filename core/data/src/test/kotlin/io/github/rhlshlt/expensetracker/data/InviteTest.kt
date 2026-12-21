package io.github.rhlshlt.expensetracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Two people with their own accounts, phones and keys, and one server in memory. */
@RunWith(AndroidJUnit4::class)
class InviteTest {

    private val server = FakeServer()
    private var time = 1_000_000L
    private val phones = mutableListOf<Phone>()

    private inner class Phone(user: String, val name: String, val key: AccountKey = AccountKey.create()) : InviteAccount {
        val connection = server.Connection(user)
        val database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            ExpenseDatabase::class.java,
        ).build()
        private val provider = DatabaseProvider("Cash") { database }
        val groups = RoomGroupsRepository(provider) { ++time }
        val personal = RoomPersonalRepository(provider) { ++time }
        val sync = EncryptedSyncRepository(provider, connection, { key }) { time }
        val invites = EncryptedInviteRepository(provider, connection, this, sync) { ++time }

        init {
            phones += this
        }

        override suspend fun signedInUser() = connection.user
        override fun accountKey() = key
        override suspend fun displayName() = name

        suspend fun group() = groups.groups.first().single()
        suspend fun contents() = listOf(groups.groups.first(), groups.expenses.first(), personal.entries.first())
        suspend fun ledger() = GroupLedger(group(), groups.expenses.first(), groups.settlements.first())
    }

    private val goa = Group(
        "00000000-0000-4000-8000-000000000a01", "Goa trip", "travel",
        listOf(Member(ME, "", isMe = true), Member(BILAL, "Bilal"), Member(CHEN, "Chen")),
    )

    private fun dinner(payer: String) = SharedExpense(
        "00000000-0000-4000-8000-00000000d${payer.takeLast(3)}", goa.id, "Dinner by $payer", "system:food", 300_00,
        LocalDate.of(2026, 12, 15), SplitType.Equal,
        listOf(Paid(payer, 300_00)), listOf(Share(ME, 100_00), Share(BILAL, 100_00), Share(CHEN, 100_00)),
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
    fun `a friend joins, says who they are, and both phones share the group`() = runBlocking {
        val asha = Phone("asha", "Asha Rao")
        asha.groups.saveGroup(goa)
        asha.groups.saveExpense(dinner(ME), CASH)
        val link = asha.invites.create(goa.id)
        assertTrue(link, link.startsWith("https://rhlshlt.github.io/join/#"))

        val bilal = Phone("bilal", "Bilal Khan")
        assertEquals(InvitePreview(goa.id, "Goa trip", "Asha Rao", isMember = false), bilal.invites.preview(link))
        assertTrue("looking does not join", bilal.groups.groups.first().isEmpty())

        assertEquals(goa.id, bilal.invites.join(link))
        assertNull("not known yet who Bilal is", bilal.group().me)
        bilal.invites.claim(goa.id, BILAL, "Bilal Khan")

        // Bilal sees what Asha added, from his own side.
        assertEquals(BILAL, bilal.group().me?.id)
        assertEquals(-100_00L, bilal.ledger().myBalance)
        assertEquals(100_00L, bilal.personal.entries.first().single().spendingPaise)

        bilal.groups.saveExpense(dinner(BILAL), CASH)
        bilal.sync.syncNow()
        asha.sync.syncNow()
        assertEquals(asha.ledger().balances, bilal.ledger().balances)
        assertEquals("Asha Rao", bilal.group().members.first { it.id == ME }.name)
        assertEquals(listOf(ME), asha.group().members.filter { it.isMe }.map { it.id })
        assertTrue(asha.group().members.first { it.id == BILAL }.hasAccount)

        // Asha's account pays Asha's part only, and the same for Bilal.
        assertEquals(-300_00L, asha.personal.accounts.first().single().balancePaise)
        assertEquals(-300_00L, bilal.personal.accounts.first().single().balancePaise)
    }

    @Test
    fun `someone who is not in the list is added as a new person`() = runBlocking {
        val asha = Phone("asha", "Asha")
        asha.groups.saveGroup(goa)
        val dev = Phone("dev", "Dev")
        dev.invites.join(asha.invites.create(goa.id))
        dev.invites.claim(goa.id, null, "Dev")
        asha.sync.syncNow()

        assertEquals(listOf("Asha", "Bilal", "Chen", "Dev"), asha.group().members.map { it.name })
        assertFalse(asha.group().members.first { it.name == "Bilal" }.hasAccount)
    }

    @Test
    fun `the server never gets what opens the group`() = runBlocking {
        val asha = Phone("asha", "Asha")
        asha.groups.saveGroup(goa)
        val link = asha.invites.create(goa.id)
        val code = checkNotNull(InviteCode.parse(link))

        val stored = server.invites.values.single()
        assertFalse(stored.lockedKeyring.toString(Charsets.ISO_8859_1).contains("Goa"))
        // The server only knows a fingerprint of the token, and the token does not open the key.
        assertFalse(stored.tokenHash.contentEquals(code.token))
        assertFalse(code.token.contentEquals(code.key))
        assertFalse(link.contains(code.token.toHex().removePrefix("\\x")))
    }

    @Test
    fun `wrong, damaged and stopped links do not work`() = runBlocking {
        val asha = Phone("asha", "Asha")
        asha.groups.saveGroup(goa)
        val link = asha.invites.create(goa.id)
        val bilal = Phone("bilal", "Bilal")

        val changed = link.dropLast(3) + if (link.endsWith("AAA")) "BBB" else "AAA"
        assertEquals(InviteProblem.NotValid, problem { bilal.invites.join(changed) })
        assertEquals(InviteProblem.NotValid, problem { bilal.invites.join(link.dropLast(5)) })
        assertEquals(InviteProblem.NotValid, problem { bilal.invites.join("https://example.com/join/#hello") })
        assertTrue(bilal.groups.groups.first().isEmpty())

        asha.invites.stopAll(goa.id)
        assertEquals(InviteProblem.NotValid, problem { bilal.invites.preview(link) })
        assertEquals(InviteProblem.NotValid, problem { bilal.invites.join(link) })
    }

    @Test
    fun `a server that hands out another group's key is caught`() = runBlocking {
        val asha = Phone("asha", "Asha")
        asha.groups.saveGroup(goa)
        val flat = goa.copy(id = "00000000-0000-4000-8000-000000000a02", name = "Flat")
        asha.groups.saveGroup(flat)
        val link = asha.invites.create(goa.id)
        asha.invites.create(flat.id)
        server.swapKeyrings = true

        assertEquals(InviteProblem.NotValid, problem { Phone("bilal", "Bilal").invites.join(link) })
    }

    @Test
    fun `only the group's creator invites, and only after signing in`() = runBlocking {
        val asha = Phone("asha", "Asha")
        asha.groups.saveGroup(goa)
        val bilal = Phone("bilal", "Bilal")
        bilal.invites.join(asha.invites.create(goa.id))

        assertEquals(InviteProblem.NotAdmin, problem { bilal.invites.create(goa.id) })
        val stranger = Phone("stranger", "Stranger")
        stranger.connection.user = null
        assertEquals(InviteProblem.NotSignedIn, problem { stranger.invites.preview(asha.invites.create(goa.id)) })
    }

    @Test
    fun `links in all forms are understood`() {
        val code = InviteCode.create()
        val link = code.toLink()
        val bare = link.substringAfter('#')
        for (text in listOf(link, "expensetracker://join/$bare", bare, "Join us: $link ")) {
            assertEquals(text, code.id, InviteCode.parse(text)?.id)
        }
        assertNotNull(InviteCode.parse(bare))
        assertNull(InviteCode.parse(bare.dropLast(1)))
    }

    @Test
    fun `my other phone gets the group with the account key alone`() = runBlocking {
        val asha = Phone("asha", "Asha")
        asha.groups.saveGroup(goa)
        val bilal = Phone("bilal", "Bilal")
        bilal.invites.join(asha.invites.create(goa.id))
        bilal.invites.claim(goa.id, BILAL, "Bilal")

        // The same account on a second phone, which has the account key from the recovery code.
        val tablet = Phone("bilal", "Bilal", bilal.key)
        tablet.sync.syncNow()

        assertEquals(BILAL, tablet.group().me?.id)
        assertEquals(bilal.contents(), tablet.contents())
    }

    private companion object {
        const val CASH = "00000000-0000-4000-8000-000000000001"
        const val ME = "00000000-0000-4000-8000-000000000b01"
        const val BILAL = "00000000-0000-4000-8000-000000000b02"
        const val CHEN = "00000000-0000-4000-8000-000000000b03"
    }
}
