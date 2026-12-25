package io.github.rhlshlt.expensetracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.AccountType
import io.github.rhlshlt.expensetracker.domain.ActivityAction
import io.github.rhlshlt.expensetracker.domain.Budget
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.CategoryKind
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.Frequency
import io.github.rhlshlt.expensetracker.domain.Group
import io.github.rhlshlt.expensetracker.domain.GroupLedger
import io.github.rhlshlt.expensetracker.domain.GroupMode
import io.github.rhlshlt.expensetracker.domain.Loan
import io.github.rhlshlt.expensetracker.domain.LoanReturn
import io.github.rhlshlt.expensetracker.domain.LoanSide
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.domain.Paid
import io.github.rhlshlt.expensetracker.domain.RecurringRule
import io.github.rhlshlt.expensetracker.domain.Settlement
import io.github.rhlshlt.expensetracker.domain.Share
import io.github.rhlshlt.expensetracker.domain.SharedExpense
import io.github.rhlshlt.expensetracker.domain.SplitType
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Simulated phones with real databases and real encryption, and a server kept in memory. */
@RunWith(AndroidJUnit4::class)
class SyncTest {

    private val server = FakeServer()
    private val key = AccountKey.create()
    private var time = TimeUnit.DAYS.toMillis(20_000)
    private val phones = mutableListOf<Phone>()

    private inner class Phone(user: String = "asha", accountKey: AccountKey? = key) {
        val connection = server.Connection(user)
        val database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            ExpenseDatabase::class.java,
        ).build()
        private val provider = DatabaseProvider("Cash") { database }
        val personal = RoomPersonalRepository(provider) { ++time }
        val planning = RoomPlanningRepository(provider) { ++time }
        val groups = RoomGroupsRepository(provider) { ++time }
        val loans = RoomLoansRepository(provider) { ++time }
        var learned: Long? = null
        private val repository = EncryptedSyncRepository(provider, connection, { accountKey }, { learned = it }) { time }

        init {
            phones += this
        }

        suspend fun sync(): SyncState {
            repository.syncNow()
            return repository.status.first().state
        }

        suspend fun save(id: String, text: String, paise: Long = 100, tags: List<String> = emptyList()) =
            personal.saveEntry(
                Entry(id, EntryType.Expense, CASH, null, paise, "system:food", text, LocalDate.of(2026, 12, 14), tags),
            )

        suspend fun texts() = personal.entries.first().associate { it.id to it.description }

        /** Everything the user can see, for comparing two phones. */
        suspend fun contents() = listOf(
            personal.entries.first().toSet(),
            personal.deletedEntries.first().toSet(),
            personal.accounts.first().toSet(),
            personal.categories.first().toSet(),
            planning.rules.first().toSet(),
            planning.budgets(YearMonth.of(2026, 12)).first().toSet(),
            groups.groups.first().toSet(),
            groups.expenses.first().toSet(),
            groups.settlements.first().toSet(),
            groups.activity.first().toSet(),
            personal.replacedEntries.first().toSet(),
            loans.loans.first().toSet(),
        )
    }

    private val goa = Group("00000000-0000-4000-8000-000000000a01", "Goa trip", "travel", listOf(Member(ME, "", isMe = true), Member(BILAL, "Bilal")))

    private fun dinner(title: String = "Dinner", total: Long = 840_00, id: String = ID_A, payer: String = ME) = SharedExpense(
        id, goa.id, title, "system:food", total, LocalDate.of(2026, 12, 14), SplitType.Equal,
        listOf(Paid(payer, total)), listOf(Share(ME, total / 2), Share(BILAL, total - total / 2)),
    )

    @After
    fun tearDown() = phones.forEach { it.database.close() }

    @Test
    fun `a new phone gets everything`() = runBlocking {
        val old = Phone()
        old.personal.saveAccount(Account(ID_A, "Bank", AccountType.Bank, openingBalancePaise = 5_000_00))
        old.personal.saveCategory(Category(ID_B, CategoryKind.Expense, "Coffee", "#7A5C3E", "coffee"))
        old.save(ID_C, "Dinner", 840_50, listOf("Goa", "Work"))
        old.save(ID_D, "Deleted")
        old.personal.deleteEntry(ID_D)
        old.planning.saveBudget(YearMonth.of(2026, 12), Budget(null, 20_000_00))
        old.planning.saveRule(
            RecurringRule(ID_E, "Rent", EntryType.Expense, ID_A, null, "system:rent", 12_000_00, Frequency.Monthly, startsOn = LocalDate.of(2026, 12, 1)),
        )
        assertEquals(SyncState.Synced, old.sync())

        val new = Phone()
        assertEquals(SyncState.Synced, new.sync())

        assertEquals(old.contents(), new.contents())
        assertEquals("Cash and UPI are not doubled", 3, new.personal.accounts.first().size)
    }

    @Test
    fun `returns recorded on two phones are both kept`() = runBlocking {
        val one = Phone()
        val two = Phone()
        one.loans.saveLoan(Loan(ID_A, LoanSide.Borrowed, "Sam", 3_000_00, LocalDate.of(2026, 12, 14), CASH, note = "Bike"))
        one.sync()
        two.sync()
        one.loans.saveReturn(ID_A, LoanReturn(ID_B, 1_000_00, LocalDate.of(2026, 12, 15), CASH))
        two.loans.saveReturn(ID_A, LoanReturn(ID_C, 500_00, LocalDate.of(2026, 12, 16), CASH))
        repeat(2) {
            assertEquals(SyncState.Synced, one.sync())
            assertEquals(SyncState.Synced, two.sync())
        }

        assertEquals(one.contents(), two.contents())
        assertEquals(1_500_00L, two.loans.loans.first().single().leftPaise)
        assertEquals(1_500_00L, two.personal.accounts.first().first { it.id == CASH }.balancePaise)

        two.loans.delete(ID_A)
        two.sync()
        one.sync()
        assertTrue(one.loans.loans.first().isEmpty())
        assertEquals(one.contents(), two.contents())
        val saved = checkNotNull(one.database.loans().find(ID_A))
        assertEquals("older apps ask for an update instead of leaving it out", 5, SyncDocument.of(saved).v)
    }

    @Test
    fun `the server sees nothing readable and unchanged data is not sent again`() = runBlocking {
        val phone = Phone()
        phone.save(ID_A, "Secret dinner", tags = listOf("Goa"))
        phone.sync()

        val stored = server.stored.values.joinToString { it.data.toString(Charsets.ISO_8859_1) }
        for (word in listOf("Secret", "Goa", "Cash", "transaction", "system:food")) assertFalse(word, stored.contains(word))

        val before = server.pushed
        phone.sync()
        assertEquals(before, server.pushed)
    }

    @Test
    fun `edits made offline on two phones meet, and the later one wins`() = runBlocking {
        val one = Phone()
        val two = Phone()
        one.save(ID_A, "Original")
        one.sync()
        two.sync()

        one.save(ID_A, "Earlier edit")
        two.save(ID_A, "Later edit")
        one.save(ID_B, "Only on one")
        two.save(ID_C, "Only on two")
        // The earlier edit arrives last, as after a long flight.
        two.sync()
        one.sync()
        two.sync()

        assertEquals(mapOf(ID_A to "Later edit", ID_B to "Only on one", ID_C to "Only on two"), one.texts())
        assertEquals(one.contents(), two.contents())
    }

    @Test
    fun `a later edit also wins when it arrives last`() = runBlocking {
        val one = Phone()
        val two = Phone()
        one.save(ID_A, "Original")
        one.sync()
        two.sync()
        two.save(ID_A, "Earlier edit")
        one.save(ID_A, "Later edit")

        two.sync()
        one.sync()
        two.sync()

        assertEquals("Later edit", two.texts()[ID_A])
        assertEquals(one.contents(), two.contents())
    }

    @Test
    fun `a full server is named, loses nothing and goes on once there is space`() = runBlocking {
        val one = Phone()
        val two = Phone()
        one.save(ID_A, "Before")
        assertEquals(SyncState.Synced, one.sync())

        server.fullKind = "personal"
        one.save(ID_A, "While full")
        assertEquals(SyncState.Full, one.sync())
        assertEquals("While full", one.texts()[ID_A])

        server.fullKind = null
        assertEquals(SyncState.Synced, one.sync())
        assertEquals(SyncState.Synced, two.sync())
        assertEquals("While full", two.texts()[ID_A])
    }

    @Test
    fun `losing the connection at any point loses nothing`() = runBlocking {
        val one = Phone()
        val two = Phone()
        repeat(250) { one.save(UUID.randomUUID().toString(), "Entry $it") }

        // Also fails after the server saved something but could not answer any more.
        one.connection.isOffline = true
        assertEquals(SyncState.Waiting, one.sync())
        one.connection.isOffline = false
        for (calls in 1..7) {
            one.connection.callsUntilFault = calls
            one.sync()
        }
        one.connection.callsUntilFault = null
        assertEquals(SyncState.Synced, one.sync())

        two.connection.callsUntilFault = 3
        two.sync()
        assertEquals(SyncState.Synced, two.sync())
        assertEquals(250, two.texts().size)
        assertEquals(one.contents(), two.contents())
    }

    @Test
    fun `random edits on three phones always end up the same`() = runBlocking {
        val random = Random(42)
        val ids = List(8) { UUID.randomUUID().toString() }
        val three = List(3) { Phone() }
        repeat(120) { step ->
            val phone = three[random.nextInt(3)]
            val id = ids[random.nextInt(ids.size)]
            when (random.nextInt(6)) {
                0 -> phone.personal.deleteEntry(id)
                1 -> phone.personal.restoreEntry(id)
                2 -> {
                    phone.connection.callsUntilFault = random.nextInt(1, 5)
                    phone.sync()
                    phone.connection.callsUntilFault = null
                }
                else -> phone.save(id, "Step $step", tags = listOf("t${random.nextInt(3)}"))
            }
        }
        repeat(2) { three.forEach { assertEquals(SyncState.Synced, it.sync()) } }

        assertEquals(three[0].contents(), three[1].contents())
        assertEquals(three[0].contents(), three[2].contents())
    }

    @Test
    fun `an entry removed for good also disappears from the server and other phones`() = runBlocking {
        val one = Phone()
        val two = Phone()
        one.save(ID_A, "x".repeat(90))
        one.personal.deleteEntry(ID_A)
        one.sync()
        two.sync()
        val sizeBefore = server.record(ID_A).data.size

        time += TimeUnit.DAYS.toMillis(31)
        one.personal.purgeDeletedEntries()
        one.sync()
        two.sync()

        assertTrue(server.record(ID_A).data.size < sizeBefore / 2)
        assertTrue(two.personal.deletedEntries.first().isEmpty())
        assertNull(two.database.transactions().find(ID_A))
        val pushed = server.pushed
        two.sync()
        one.sync()
        assertEquals("nothing is sent back and forth", pushed, server.pushed)
    }

    @Test
    fun `an entry restored in time survives its removal elsewhere`() = runBlocking {
        val one = Phone()
        val two = Phone()
        one.save(ID_A, "Wanted after all")
        one.personal.deleteEntry(ID_A)
        one.sync()
        two.sync()
        two.personal.restoreEntry(ID_A)
        time += TimeUnit.DAYS.toMillis(31)
        one.personal.purgeDeletedEntries()

        one.sync()
        two.sync()
        one.sync()

        assertEquals(mapOf(ID_A to "Wanted after all"), one.texts())
        assertEquals(one.contents(), two.contents())
    }

    @Test
    fun `a record moved, replayed or damaged by the server is ignored`() = runBlocking {
        val one = Phone()
        one.save(ID_A, "First")
        one.save(ID_B, "Second")
        one.sync()
        val a = server.record(ID_A)
        server.replace(ServerRecord(ID_B, 1, a.seq + 100, a.data))

        val two = Phone()
        assertEquals(SyncState.Synced, two.sync())

        assertEquals(mapOf(ID_A to "First"), two.texts())
    }

    @Test
    fun `another account never mixes with this phone's data`() = runBlocking {
        val phone = Phone("asha")
        phone.save(ID_A, "Private")
        phone.sync()
        val before = server.pushed

        phone.connection.user = "bilal"
        assertEquals(SyncState.OtherAccount, phone.sync())
        assertEquals(before, server.pushed)
        phone.connection.user = null
        assertEquals(SyncState.Off, phone.sync())
    }

    @Test
    fun `groups come back on a new phone, with my part in them`() = runBlocking {
        val old = Phone()
        old.groups.saveGroup(goa)
        old.groups.saveExpense(dinner(), CASH)
        old.groups.saveSettlement(Settlement(ID_B, goa.id, BILAL, ME, 100_00, LocalDate.of(2026, 12, 14)), CASH)
        assertEquals(SyncState.Synced, old.sync())

        val new = Phone()
        assertEquals(SyncState.Synced, new.sync())

        assertEquals(old.contents(), new.contents())
        assertEquals(ME, new.groups.groups.first().single().me?.id)
        assertEquals("840 paid and 100 received", -740_00L, new.personal.accounts.first().cash().balancePaise)
        assertEquals(420_00L, new.personal.entries.first().sumOf { it.spendingPaise })
        val stored = server.stored.values.joinToString { it.data.toString(Charsets.ISO_8859_1) }
        for (word in listOf("Goa", "Dinner", "Bilal")) assertFalse(word, stored.contains(word))

        val before = server.pushed
        old.sync()
        new.sync()
        old.sync()
        assertEquals("nothing is sent back and forth", before, server.pushed)
    }

    @Test
    fun `when two phones change the same expense, the other version stays in the history`() = runBlocking {
        val one = Phone()
        val two = Phone()
        one.groups.saveGroup(goa)
        one.groups.saveExpense(dinner(), CASH)
        one.sync()
        two.sync()

        one.groups.saveExpense(dinner("Earlier", 900_00), CASH)
        two.groups.saveExpense(dinner("Later", 1_000_00), CASH)
        two.sync()
        one.sync()
        two.sync()

        assertEquals(one.contents(), two.contents())
        assertEquals("Later", one.groups.expenses.first().single().title)
        val lost = one.groups.activity.first().single { it.action == ActivityAction.Conflict }
        assertEquals("Earlier", lost.expense?.title)

        // And it can still be used after all.
        two.groups.restoreVersion(lost.id)
        two.sync()
        one.sync()
        assertEquals("Earlier", one.groups.expenses.first().single().title)
        assertEquals(-900_00L, one.personal.accounts.first().cash().balancePaise)
        assertTrue(one.groups.activity.first().any { it.expense?.title == "Later" })
    }

    @Test
    fun `the account follows the group when another phone changes who paid`() = runBlocking {
        val one = Phone()
        val two = Phone()
        one.groups.saveGroup(goa)
        one.sync()
        two.sync()
        // Neither knows about the other's version yet.
        one.groups.saveExpense(dinner(), CASH)
        two.groups.saveExpense(dinner(payer = BILAL), null)
        repeat(2) {
            one.sync()
            two.sync()
        }
        assertEquals(0L, one.personal.accounts.first().cash().balancePaise)
        assertEquals(one.contents(), two.contents())

        one.groups.saveExpense(dinner(total = 500_00), CASH)
        repeat(2) {
            one.sync()
            two.sync()
        }
        assertEquals(-500_00L, two.personal.accounts.first().cash().balancePaise)
        assertEquals(one.contents(), two.contents())
    }

    @Test
    fun `a personal change that was not kept can be used after all`() = runBlocking {
        val one = Phone()
        val two = Phone()
        one.save(ID_A, "Original")
        one.sync()
        two.sync()
        one.save(ID_A, "Earlier", 100)
        two.save(ID_A, "Later", 200)
        two.sync()
        one.sync()
        two.sync()
        assertEquals(listOf("Earlier"), two.personal.replacedEntries.first().map { it.entry.description })

        two.personal.useReplaced(two.personal.replacedEntries.first().single().id)
        two.sync()
        one.sync()
        two.sync()

        assertEquals("Earlier", one.texts()[ID_A])
        assertEquals("the other one takes its place", listOf("Later"), one.personal.replacedEntries.first().map { it.entry.description })
        assertEquals(one.contents(), two.contents())

        time += TimeUnit.DAYS.toMillis(31)
        one.personal.purgeDeletedEntries()
        one.sync()
        two.sync()
        assertTrue(two.personal.replacedEntries.first().isEmpty())
    }

    @Test
    fun `the same change on two phones is not a conflict`() = runBlocking {
        val one = Phone()
        val two = Phone()
        one.save(ID_A, "Original")
        one.sync()
        two.sync()
        one.save(ID_A, "Same")
        two.save(ID_A, "Same")
        one.sync()
        two.sync()
        one.sync()

        assertTrue(one.personal.replacedEntries.first().isEmpty())
        assertEquals(one.contents(), two.contents())
    }

    @Test
    fun `one group in trouble does not stop the rest`() = runBlocking {
        val one = Phone()
        val flat = goa.copy(id = "00000000-0000-4000-8000-000000000a02", name = "Flat", members = listOf(Member(ID_C, "", isMe = true), Member(ID_D, "Dev")))
        one.groups.saveGroup(goa)
        one.groups.saveGroup(flat)
        one.save(ID_B, "Personal")
        server.brokenSpace = goa.id
        assertEquals(SyncState.Waiting, one.sync())

        val two = Phone()
        two.sync()
        assertEquals(listOf("Flat"), two.groups.groups.first().map { it.name })
        assertEquals("Personal", two.texts()[ID_B])

        server.brokenSpace = null
        assertEquals(SyncState.Synced, one.sync())
        assertEquals(SyncState.Synced, two.sync())
        assertEquals(one.contents(), two.contents())
    }

    @Test
    fun `after restoring a backup nothing is doubled and newer changes win`() = runBlocking {
        val one = Phone()
        val two = Phone()
        one.groups.saveGroup(goa)
        one.groups.saveExpense(dinner(), CASH)
        one.save(ID_B, "Old")
        one.sync()
        two.sync()
        // As BackupRepository does: the data is from before, and everything about syncing is forgotten.
        one.database.sync().clear()
        two.groups.saveExpense(dinner("Newer"), CASH)
        two.save(ID_B, "New")
        two.sync()

        assertEquals(SyncState.Synced, one.sync())
        assertEquals(SyncState.Synced, two.sync())

        assertEquals("Newer", one.groups.expenses.first().single().title)
        assertEquals("New", one.texts()[ID_B])
        assertTrue("restoring is not a conflict", one.groups.activity.first().none { it.action == ActivityAction.Conflict })
        assertEquals(one.contents(), two.contents())
    }

    @Test
    fun `random changes in a group always end up the same on three phones`() = runBlocking {
        val random = Random(5)
        val three = List(3) { Phone() }
        three[0].groups.saveGroup(goa)
        three[0].sync()
        three.forEach { it.sync() }
        val ids = List(5) { UUID.randomUUID().toString() }
        repeat(120) { step ->
            val phone = three[random.nextInt(3)]
            val id = ids[random.nextInt(ids.size)]
            when (random.nextInt(7)) {
                0 -> phone.groups.deleteRecord(id)
                1 -> phone.groups.restoreRecord(id)
                2 -> phone.groups.activity.first().randomOrNull(random)?.let { phone.groups.restoreVersion(it.id) }
                3 -> {
                    phone.connection.callsUntilFault = random.nextInt(1, 8)
                    phone.sync()
                    phone.connection.callsUntilFault = null
                }
                else -> phone.groups.saveExpense(dinner("Step $step", random.nextLong(2, 9_000), id, if (random.nextBoolean()) ME else BILAL), CASH)
            }
        }
        repeat(3) { three.forEach { assertEquals(SyncState.Synced, it.sync()) } }

        assertEquals(three[0].contents(), three[1].contents())
        assertEquals(three[0].contents(), three[2].contents())
        val ledger = GroupLedger(goa, three[0].groups.expenses.first(), three[0].groups.settlements.first())
        assertEquals(0L, ledger.balances.values.sum())
        // Whatever happened, the account reflects exactly what I paid.
        assertEquals(-three[0].groups.expenses.first().sumOf { it.paidBy(ME) }, three[0].personal.accounts.first().cash().balancePaise)
    }

    @Test
    fun `a group that only records spending stays so on another phone`() = runBlocking {
        val one = Phone()
        one.groups.saveGroup(goa.copy(mode = GroupMode.Tracking))
        assertEquals(SyncState.Synced, one.sync())
        assertEquals("older apps must not save over it", 3, server.stored.values.maxOf { decodeVersion(it) })

        val two = Phone()
        assertEquals(SyncState.Synced, two.sync())
        assertEquals(GroupMode.Tracking, two.groups.groups.first().single().mode)
    }

    /** The format number of a stored record, read with the key a phone of this account has. */
    private fun decodeVersion(record: ServerRecord): Int {
        val phone = phones.first()
        val space = kotlinx.coroutines.runBlocking { phone.database.sync().spaces() }.first { it.spaceId == goa.id }
        val key = space.key(record.keyVersion) ?: return 0
        return try {
            val text = com.google.crypto.tink.subtle.AesGcmJce(key).decrypt(record.data, "${space.spaceId}|${record.id}|${record.rev}".toByteArray())
            documentJson.decodeFromString(SyncDocument.serializer(), text.decodeToString()).v
        } catch (_: java.security.GeneralSecurityException) {
            0
        }
    }

    @Test
    fun `a group from a newer app does not hold up the user's own entries`() = runBlocking {
        val one = Phone()
        one.groups.saveGroup(goa)
        one.save(ID_A, "Before")
        one.sync()
        val two = Phone()
        two.sync()

        // A newer version of the app changed the group in a way this one cannot read.
        val space = one.database.sync().spaces().first { it.spaceId == goa.id }
        val rev = server.stored.getValue(goa.id to goa.id).rev
        val newer = SyncDocument(v = SyncDocument.FORMAT + 1, group = one.database.groups().group(goa.id))
        val data = com.google.crypto.tink.subtle.AesGcmJce(checkNotNull(space.key(space.keyVersion)))
            .encrypt(newer.toText().toByteArray(), "${goa.id}|${goa.id}|${rev + 1}".toByteArray())
        one.connection.push(goa.id, space.keyVersion, listOf(PushRecord(goa.id, rev, data)))

        one.save(ID_B, "After")
        assertEquals(SyncState.NeedsUpdate, one.sync())
        assertEquals(SyncState.NeedsUpdate, two.sync())
        assertEquals("After", two.texts()[ID_B])
    }

    @Test
    fun `phones learn the server's time`() = runBlocking {
        val phone = Phone()
        server.time = 123_456
        phone.sync()
        assertEquals(123_456L, phone.learned)
    }

    @Test
    fun `nothing is sent before the recovery code is set up`() = runBlocking {
        val phone = Phone(accountKey = null)
        phone.save(ID_A, "Dinner")

        assertEquals(SyncState.Off, phone.sync())
        assertEquals(0, server.pushed)
    }

    private companion object {
        const val ME = "00000000-0000-4000-8000-000000000b01"
        const val BILAL = "00000000-0000-4000-8000-000000000b02"
        const val CASH = "00000000-0000-4000-8000-000000000001"
        const val ID_A = "00000000-0000-4000-8000-0000000000aa"
        const val ID_B = "00000000-0000-4000-8000-0000000000bb"
        const val ID_C = "00000000-0000-4000-8000-0000000000cc"
        const val ID_D = "00000000-0000-4000-8000-0000000000dd"
        const val ID_E = "00000000-0000-4000-8000-0000000000ee"
    }
}

/** Follows the same rules as the functions in backend/supabase/migrations. */
internal class FakeServer {
    private class Space(val kind: String, var owner: String?) {
        val members = mutableSetOf<String?>()

        /** Admins besides [owner], who is always one. */
        val admins = mutableSetOf<String?>()
        var keys = mutableMapOf<String?, ByteArray>()
        var keyVersion = 1
        var needsNewKey = false
    }

    class Invite(val spaceId: String, val tokenHash: ByteArray, val lockedKeyring: ByteArray, val forMember: String? = null) {
        val maxUses = if (forMember == null) 10 else 1
        var uses = 0
        var isStopped = false
    }

    /** By space and ID: like the real server, each space has its own records, and two may use the same ID. */
    val stored = linkedMapOf<Pair<String, String>, ServerRecord>()

    /** The record with this ID, in whichever space it is. */
    fun record(id: String) = stored.entries.first { it.key.second == id }.value

    fun replace(record: ServerRecord) {
        stored[stored.keys.first { it.second == record.id }] = record
    }
    val invites = linkedMapOf<String, Invite>()

    /** Who may change each group record, by space and ID. Records without an entry are open to all. */
    val owners = mutableMapOf<Pair<String, String>, Set<String>>()

    /** Groups that phones asked to announce, in order. */
    val announced = mutableListOf<String>()

    /** As if every group had been announced moments ago. */
    var isPausing = false

    /** Of every account, by user. */
    val publicKeys = mutableMapOf<String, ByteArray>()
    private val spaces = linkedMapOf<String, Space>()
    var pushed = 0

    /** A space the server refuses to change. */
    var brokenSpace: String? = null

    /** The space limit of this kind of space is reached: "personal" or "group". */
    var fullKind: String? = null

    /** A dishonest server, which hands out the right key but says it is for another group. */
    var swapKeyrings = false
    var time = 0L
    private var seq = 0L

    inner class Connection(var user: String?) : SyncServer, InviteServer {
        var isOffline = false

        /** Loses the connection once, after this many calls reached the server. */
        var callsUntilFault: Int? = null

        private fun <T> call(block: () -> T): T {
            if (isOffline) throw AccountException(AccountProblem.Offline)
            val result = block()
            callsUntilFault?.let {
                callsUntilFault = it - 1
                if (it - 1 == 0) {
                    callsUntilFault = null
                    throw AccountException(AccountProblem.Offline)
                }
            }
            return result
        }

        override suspend fun userId() = user

        override suspend fun spaces() = call {
            spaces.filterValues { user in it.members }.map { (id, space) ->
                val lastSeq = stored.filterKeys { it.first == id }.values.maxOfOrNull { it.seq } ?: 0
                ServerSpace(id, space.kind, lastSeq, time, space.keyVersion, space.needsNewKey, if (space.owner == user) "admin" else "member")
            }
        }

        override suspend fun lockedKey(spaceId: String) = call {
            spaces[spaceId]?.keys?.get(user) ?: throw AccountException(AccountProblem.Rejected)
        }

        override suspend fun createSpace(id: String, kind: String, lockedKey: ByteArray) = call {
            val isSecondPersonal = kind == "personal" && spaces.values.any { it.kind == kind && it.owner == user }
            if (id in spaces || isSecondPersonal) throw AccountException(AccountProblem.Rejected)
            spaces[id] = Space(kind, user).apply {
                members += user
                keys[user] = lockedKey
            }
        }

        override suspend fun changes(spaceId: String, seq: Long, limit: Int) = call {
            if (user !in spaces[spaceId]?.members.orEmpty()) throw AccountException(AccountProblem.Rejected)
            stored.filterKeys { it.first == spaceId }.values.filter { it.seq > seq }.sortedBy { it.seq }.take(limit)
        }

        override suspend fun push(spaceId: String, keyVersion: Int, records: List<PushRecord>) = call {
            if (spaceId == brokenSpace || user !in spaces[spaceId]?.members.orEmpty()) throw AccountException(AccountProblem.Rejected)
            if (keyVersion != spaces.getValue(spaceId).keyVersion) throw AccountException(AccountProblem.Rejected)
            val space = spaces.getValue(spaceId)
            if (space.kind == fullKind) throw AccountException(AccountProblem.SpaceFull)
            records.map { new ->
                val key = spaceId to new.id
                val exists = key in stored
                val current = stored[key]?.rev ?: 0
                if (current != new.baseRev) return@map PushResult(new.id, false)
                if (space.kind == "group") {
                    val refused = if (exists) !mayChange(spaceId, new.id) else new.id == spaceId && user != space.owner
                    if (refused) return@map PushResult(new.id, isSaved = false, isRefused = true)
                    val given = new.owners
                    when {
                        !exists && given != null -> owners[key] = given.toSet() + listOfNotNull(user)
                        exists && key in owners && new.id != spaceId && !given.isNullOrEmpty() -> owners[key] = given.toSet()
                    }
                }
                pushed++
                stored[key] = ServerRecord(new.id, current + 1, ++this@FakeServer.seq, new.data, keyVersion)
                PushResult(new.id, true)
            }
        }

        private fun mayChange(spaceId: String, id: String): Boolean {
            val space = spaces.getValue(spaceId)
            if (id == spaceId) return user == space.owner
            val owned = owners[spaceId to id] ?: return true
            if (user in owned && user in space.members) return true
            return owned.none { it in space.members } && user == space.owner
        }

        override suspend fun record(spaceId: String, id: String) = call {
            if (user !in spaces[spaceId]?.members.orEmpty()) throw AccountException(AccountProblem.Rejected)
            stored[spaceId to id]
        }

        override suspend fun recordsWithoutOwners(spaceId: String) = call {
            if (spaces[spaceId]?.owner != user) throw AccountException(AccountProblem.Rejected)
            stored.keys.filter { it.first == spaceId && it.second != spaceId && it !in owners }.map { it.second }
        }

        override suspend fun setOwners(spaceId: String, owners: Map<String, List<String>>) = call {
            val space = spaces[spaceId]
            if (space == null || user !in space.members) throw AccountException(AccountProblem.Rejected)
            for ((id, users) in owners) {
                val key = spaceId to id
                if (key !in stored || id == spaceId) continue
                if (key !in this@FakeServer.owners && user != space.owner) continue
                if (key in this@FakeServer.owners && !mayChange(spaceId, id)) continue
                this@FakeServer.owners[key] = users.toSet()
            }
        }

        override suspend fun announce(spaceId: String): Boolean = call {
            if (user !in spaces[spaceId]?.members.orEmpty()) throw AccountException(AccountProblem.Rejected)
            if (!isPausing) announced += spaceId
            !isPausing
        }

        override suspend fun publicKeys(spaceId: String) = call {
            val space = spaces[spaceId]
            if (space == null || user !in space.members) throw AccountException(AccountProblem.Rejected)
            space.members.filterNotNull().associateWith { publicKeys.getValue(it) }
        }

        override suspend fun replaceKey(spaceId: String, keyVersion: Int, lockedKeys: Map<String, ByteArray>) = call {
            val space = spaces[spaceId]
            if (space == null || user !in space.members) throw AccountException(AccountProblem.Rejected)
            if (!space.needsNewKey || keyVersion != space.keyVersion + 1 || lockedKeys.keys != space.members.filterNotNull().toSet()) {
                throw AccountException(AccountProblem.Rejected)
            }
            space.keys = mutableMapOf<String?, ByteArray>().apply { putAll(lockedKeys) }
            space.keyVersion = keyVersion
            space.needsNewKey = false
            invites.values.filter { it.spaceId == spaceId }.forEach { it.isStopped = true }
        }

        override suspend fun removeMember(spaceId: String, userId: String) = call {
            val space = spaces[spaceId]
            if (space == null || space.owner != user || user !in space.members) throw InviteException(InviteProblem.NotAdmin)
            if (userId == user) throw InviteException(InviteProblem.Rejected)
            if (space.members.remove(userId)) lockOut(spaceId, space, userId)
        }

        override suspend fun leaveSpace(spaceId: String) = call {
            val space = spaces[spaceId] ?: return@call
            if (!space.members.remove(user)) return@call
            if (space.members.isEmpty()) {
                spaces.remove(spaceId)
                stored.keys.removeAll { it.first == spaceId }
                return@call
            }
            if (space.owner == user) space.owner = space.members.first()
            lockOut(spaceId, space, user)
        }

        private fun lockOut(spaceId: String, space: Space, gone: String?) {
            space.keys.remove(gone)
            invites.values.filter { it.spaceId == spaceId }.forEach { it.isStopped = true }
            space.needsNewKey = true
        }

        override suspend fun createInvite(id: String, spaceId: String, tokenHash: ByteArray, lockedKeyring: ByteArray, forMember: String?) = call {
            if (!isAdmin(spaceId)) throw InviteException(InviteProblem.NotAdmin)
            if (forMember != null) invites.values.filter { it.spaceId == spaceId && it.forMember == forMember }.forEach { it.isStopped = true }
            invites[id] = Invite(spaceId, tokenHash, lockedKeyring, forMember)
        }

        override suspend fun revokeInvite(spaceId: String, id: String) = call {
            if (!isAdmin(spaceId)) throw InviteException(InviteProblem.NotAdmin)
            invites[id]?.takeIf { it.spaceId == spaceId }?.isStopped = true
        }

        override suspend fun openInvites(spaceId: String) = call {
            if (!isAdmin(spaceId)) throw InviteException(InviteProblem.NotAdmin)
            invites.filter { (_, invite) -> invite.spaceId == spaceId && !invite.isStopped && invite.uses < invite.maxUses }
                .map { (id, invite) -> OpenInvite(id, invite.forMember, invite.maxUses - invite.uses, 0) }
        }

        override suspend fun admins(spaceId: String) = call {
            val space = spaces[spaceId]
            if (space == null || user !in space.members) throw InviteException(InviteProblem.Rejected)
            (space.admins + space.owner).filter { it in space.members }.filterNotNull().toSet()
        }

        override suspend fun setRole(spaceId: String, userId: String, role: String) = call {
            val space = spaces[spaceId]
            if (space == null || !isAdmin(spaceId)) throw InviteException(InviteProblem.NotAdmin)
            if (userId !in space.members) throw InviteException(InviteProblem.Rejected)
            val admins = (space.admins + space.owner).filter { it in space.members }.toMutableSet()
            if (role == "admin") admins += userId else admins -= userId
            if (admins.isEmpty()) throw InviteException(InviteProblem.LastAdmin)
            space.admins.clear()
            space.admins += admins
            // The first admin stands for all of them in the simpler rules above.
            if (space.owner !in admins) space.owner = admins.first()
        }

        private fun isAdmin(spaceId: String): Boolean {
            val space = spaces[spaceId] ?: return false
            return user in space.members && (user == space.owner || user in space.admins)
        }

        override suspend fun revokeInvites(spaceId: String) = call {
            if (spaces[spaceId]?.owner != user) throw InviteException(InviteProblem.NotAdmin)
            invites.values.filter { it.spaceId == spaceId }.forEach { it.isStopped = true }
        }

        private fun valid(id: String, token: ByteArray): Invite {
            val invite = invites[id]
            val hash = java.security.MessageDigest.getInstance("SHA-256").digest(token)
            if (invite == null || !invite.tokenHash.contentEquals(hash) || invite.isStopped || invite.uses >= invite.maxUses) {
                throw InviteException(InviteProblem.NotValid)
            }
            return invite
        }

        private fun answer(invite: Invite): Pair<String, ByteArray> {
            val spaceId = if (swapKeyrings) spaces.keys.first { it != invite.spaceId && spaces.getValue(it).kind == "group" } else invite.spaceId
            return spaceId to invite.lockedKeyring
        }

        override suspend fun peekInvite(id: String, token: ByteArray) = call { answer(valid(id, token)) }

        override suspend fun acceptInvite(id: String, token: ByteArray) = call {
            val invite = valid(id, token)
            val space = spaces.getValue(invite.spaceId)
            if (space.members.add(user)) invite.uses++
            answer(invite)
        }

        override suspend fun saveSpaceKey(spaceId: String, lockedKey: ByteArray) = call {
            val space = spaces[spaceId]
            if (space == null || user !in space.members) throw AccountException(AccountProblem.Rejected)
            space.keys[user] = lockedKey
        }
    }
}
