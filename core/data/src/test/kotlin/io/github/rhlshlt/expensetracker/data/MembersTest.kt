package io.github.rhlshlt.expensetracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.crypto.tink.subtle.AesGcmJce
import io.github.rhlshlt.expensetracker.domain.Group
import io.github.rhlshlt.expensetracker.domain.GroupLedger
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.domain.Paid
import io.github.rhlshlt.expensetracker.domain.Share
import io.github.rhlshlt.expensetracker.domain.SharedExpense
import io.github.rhlshlt.expensetracker.domain.SplitType
import java.security.GeneralSecurityException
import java.time.LocalDate
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** Three people in one group: someone is removed, someone leaves, and the group key changes. */
@RunWith(AndroidJUnit4::class)
class MembersTest {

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
        val personal = RoomPersonalRepository(provider) { ++time }
        val news = mutableListOf<GroupNews>()

        /** What was left for later: groups to announce, and "sync". */
        val later = Channel<String>(Channel.UNLIMITED)
        val sync = EncryptedSyncRepository(
            provider, connection, { key },
            now = { time },
            later = object : SyncLater {
                override fun announce(groupId: String) {
                    later.trySend(groupId)
                }

                override fun sync() {
                    later.trySend("sync")
                }
            },
            onNews = { news += it },
        )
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
        suspend fun ledger() = GroupLedger(group(), groups.expenses.first(), groups.settlements.first())
        suspend fun space() = database.sync().spaces().first { it.spaceId == goa.id }
        suspend fun serverSpace() = connection.spaces().first { it.id == goa.id }

        /** Joins with a fresh link and says which member they are. */
        suspend fun join(from: Phone, memberId: String?) {
            invites.join(from.invites.create(goa.id))
            invites.claim(goa.id, memberId, user)
        }
    }

    private val goa = Group(
        "00000000-0000-4000-8000-000000000a01", "Goa trip", "travel",
        listOf(Member(ME, "", isMe = true), Member(BILAL, "Bilal"), Member(CHEN, "Chen")),
    )

    private fun expense(id: String, payer: String) = SharedExpense(
        id, goa.id, "Paid by $payer", "system:food", 300_00, LocalDate.of(2026, 12, 18), SplitType.Equal,
        listOf(Paid(payer, 300_00)), listOf(Share(ME, 100_00), Share(BILAL, 100_00), Share(CHEN, 100_00)),
    )

    /** Asha created the group, and Bilal and Chen joined it. */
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

    private suspend fun problem(block: suspend () -> Unit): InviteProblem = try {
        block()
        throw AssertionError("This should have failed")
    } catch (e: InviteException) {
        e.problem
    }

    @Test
    fun `someone who is removed keeps what they had, and cannot open anything added later`() = runBlocking {
        val (asha, bilal, chen) = threePeople()
        val chenBefore = chen.ledger()
        val oldKey = checkNotNull(chen.space().key(1))

        asha.members.remove(goa.id, CHEN)
        assertEquals(2, asha.space().keyVersion)
        assertEquals(2, asha.serverSpace().keyVersion)
        assertFalse(asha.serverSpace().needsNewKey)
        val removed = asha.group().members.first { it.id == CHEN }
        assertFalse("Chen stays in the history as someone who left", removed.hasAccount || removed.isActive)

        // Bilal's phone was not there when it happened, and catches up.
        bilal.sync.syncNow()
        assertEquals(2, bilal.space().keyVersion)
        bilal.groups.saveExpense(expense(LUNCH, BILAL), CASH)
        bilal.sync.syncNow()
        asha.sync.syncNow()
        assertEquals(asha.ledger().balances, bilal.ledger().balances)
        assertEquals(2, asha.groups.expenses.first().size)

        // Chen's phone keeps the group as it was, and stops sharing.
        chen.sync.syncNow()
        assertTrue(chen.group().isLeft)
        assertEquals(chenBefore.balances, chen.ledger().balances)
        assertEquals(1, chen.groups.expenses.first().size)
        assertEquals(SyncState.Synced, chen.sync.status.first().state)

        // Even with the old key and the locked record in hand, the new expense stays closed.
        val lunch = server.record(LUNCH)
        assertEquals(2, lunch.keyVersion)
        try {
            AesGcmJce(oldKey).decrypt(lunch.data, "${goa.id}|$LUNCH|${lunch.rev}".toByteArray())
            fail("The old key opened a record saved after the change")
        } catch (_: GeneralSecurityException) {
        }
    }

    @Test
    fun `a server that hands out a false public key does not get the new key`() = runBlocking {
        val (asha, bilal, _) = threePeople()
        // The server answers with a key of its own for Bilal.
        server.publicKeys["bilal"] = AccountKey.create().publicKey
        asha.members.remove(goa.id, CHEN)
        bilal.sync.syncNow()
        assertEquals("Bilal opened the new key with his own account", 2, bilal.space().keyVersion)
        assertEquals(SyncState.Synced, bilal.sync.status.first().state)
    }

    @Test
    fun `someone who joins after a new key reads everything from before`() = runBlocking {
        val (asha, _, _) = threePeople()
        asha.members.remove(goa.id, CHEN)
        asha.groups.saveExpense(expense(LUNCH, ME), CASH)
        asha.sync.syncNow()

        val dev = Phone("dev").apply { join(asha, null) }
        assertEquals(2, dev.space().keyVersion)
        assertEquals(setOf(DINNER, LUNCH), dev.groups.expenses.first().map { it.id }.toSet())
    }

    @Test
    fun `leaving keeps the group on the phone, and the others make a new key`() = runBlocking {
        val (asha, bilal, _) = threePeople()
        val entries = bilal.personal.entries.first()

        bilal.members.leave(goa.id)
        assertTrue(bilal.group().isLeft)
        assertEquals("what Bilal's accounts and spending show stays the same", entries, bilal.personal.entries.first())
        bilal.sync.syncNow()
        assertEquals(SyncState.Synced, bilal.sync.status.first().state)
        assertTrue("the group is not shared again as if it were new", bilal.connection.spaces().none { it.id == goa.id })

        asha.sync.syncNow()
        assertEquals(2, asha.space().keyVersion)
        assertFalse(asha.group().members.first { it.id == BILAL }.hasAccount)

        // Invited again, Bilal comes back as the same person.
        val link = asha.invites.create(goa.id)
        assertFalse(bilal.invites.preview(link).isMember)
        bilal.invites.join(link)
        assertFalse(bilal.group().isLeft)
        assertEquals(BILAL, bilal.group().me?.id)
        asha.sync.syncNow()
        val back = asha.group().members.first { it.id == BILAL }
        assertTrue(back.hasAccount && back.isActive)
    }

    @Test
    fun `the admin who leaves hands the group over`() = runBlocking {
        val (asha, bilal, _) = threePeople()
        asha.members.leave(goa.id)
        bilal.sync.syncNow()
        // Bilal joined first, so Bilal may now invite.
        Phone("dev").join(bilal, null)
        assertEquals(3, server.Connection("dev").publicKeys(goa.id).size)
    }

    @Test
    fun `comments reach everyone, and only their author can take them back`() = runBlocking {
        val (asha, bilal, chen) = threePeople()
        bilal.groups.addComment(goa.id, DINNER, "  I had two slices  ")
        bilal.groups.addComment(goa.id, DINNER, "   ")
        bilal.sync.syncNow()
        asha.sync.syncNow()
        val comment = asha.groups.comments(DINNER).first().single()
        assertEquals("I had two slices", comment.text)
        assertEquals(BILAL, comment.memberId)

        // Asha cannot take back what Bilal wrote.
        asha.groups.removeComment(comment.id)
        asha.sync.syncNow()
        assertEquals(1, asha.groups.comments(DINNER).first().size)

        bilal.groups.removeComment(comment.id)
        bilal.sync.syncNow()
        chen.sync.syncNow()
        assertTrue(chen.groups.comments(DINNER).first().isEmpty())
        // Comments are not versions of the expense.
        assertTrue(chen.groups.activity.first().none { it.recordId == DINNER && it.memberId == BILAL })
    }

    @Test
    fun `the others are told what changed, in words made on their own phones`() = runBlocking {
        val (asha, bilal, chen) = threePeople()
        phones.forEach { it.news.clear() }
        server.announced.clear()

        bilal.groups.saveExpense(expense(LUNCH, BILAL), CASH)
        bilal.groups.addComment(goa.id, DINNER, "Thanks!")
        bilal.sync.syncNow()
        assertEquals("the server is asked once to tell the others", listOf(goa.id), server.announced)
        assertTrue("nobody is told about their own changes", bilal.news.isEmpty())

        asha.sync.syncNow()
        val added = asha.news.single { it.kind == GroupNews.Kind.Added }
        assertEquals(GroupNews(goa.id, "Goa trip", "bilal", GroupNews.Kind.Added, "Paid by $BILAL", 300_00), added)
        val comment = asha.news.single { it.kind == GroupNews.Kind.Commented }
        assertEquals("Paid by $ME" to "Thanks!", comment.title to comment.comment)

        // Syncing again finds nothing new, and a phone that only fetched has nothing to announce.
        asha.news.clear()
        server.announced.clear()
        asha.sync.syncNow()
        assertTrue(asha.news.isEmpty())
        assertTrue(server.announced.isEmpty())

        // Someone who just joined is not told about the whole history.
        val dev = Phone("dev").apply { join(asha, null) }
        assertTrue(dev.news.isEmpty())
        chen.sync.syncNow()
        assertEquals(2, chen.news.count { it.who == "bilal" })
    }

    @Test
    fun `a comment right after another change is announced later`() = runBlocking {
        val (_, bilal, _) = threePeople()
        while (bilal.later.tryReceive().isSuccess) Unit
        server.announced.clear()

        bilal.groups.saveExpense(expense(LUNCH, BILAL), CASH)
        bilal.sync.syncNow()
        assertEquals(listOf(goa.id), server.announced)
        assertTrue("told at once, so nothing is left for later", bilal.later.tryReceive().isFailure)

        server.isPausing = true
        bilal.groups.addComment(goa.id, DINNER, "Thanks!")
        bilal.sync.syncNow()
        assertEquals(1, server.announced.size)
        assertEquals(goa.id, bilal.later.tryReceive().getOrNull())

        server.isPausing = false
        bilal.sync.announce(goa.id)
        assertEquals(listOf(goa.id, goa.id), server.announced)

        // Trying again asks only once, and does not fail without a connection.
        server.isPausing = true
        bilal.sync.announce(goa.id)
        bilal.connection.isOffline = true
        bilal.sync.announce(goa.id)
        assertTrue(bilal.later.tryReceive().isFailure)
    }

    @Test
    fun `a comment written without a connection is sent when there is one`() = runBlocking {
        val (asha, bilal, _) = threePeople()
        while (bilal.later.tryReceive().isSuccess) Unit
        bilal.connection.isOffline = true
        bilal.groups.addComment(goa.id, DINNER, "Thanks!")
        val keepSynced = launch { bilal.sync.keepSynced() }
        assertEquals("sync", withTimeout(20_000) { bilal.later.receive() })
        keepSynced.cancelAndJoin()

        bilal.connection.isOffline = false
        bilal.sync.syncNow()
        asha.sync.syncNow()
        assertEquals("Thanks!", asha.groups.comments(DINNER).first().single().text)
    }

    @Test
    fun `only the admin removes people, and only shared groups can be left`() = runBlocking {
        val (_, bilal, _) = threePeople()
        assertEquals(InviteProblem.NotAdmin, problem { bilal.members.remove(goa.id, CHEN) })

        val solo = Phone("solo")
        solo.groups.saveGroup(goa.copy(id = "00000000-0000-4000-8000-000000000a02"))
        solo.connection.isOffline = true
        assertEquals(InviteProblem.NotSynced, problem { solo.members.leave("00000000-0000-4000-8000-000000000a02") })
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
