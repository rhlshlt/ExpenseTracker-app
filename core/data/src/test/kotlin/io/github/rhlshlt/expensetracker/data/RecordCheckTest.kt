package io.github.rhlshlt.expensetracker.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.crypto.tink.subtle.AesGcmJce
import io.github.rhlshlt.expensetracker.domain.Budget
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.Group
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.domain.Paid
import io.github.rhlshlt.expensetracker.domain.Settlement
import io.github.rhlshlt.expensetracker.domain.Share
import io.github.rhlshlt.expensetracker.domain.SharedExpense
import io.github.rhlshlt.expensetracker.domain.SplitType
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Bilal is in Asha's group and has changed his app: it sends whatever he likes. */
@RunWith(AndroidJUnit4::class)
class RecordCheckTest {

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
        val personal = RoomPersonalRepository(provider) { ++time }
        val planning = RoomPlanningRepository(provider) { ++time }
        val groups = RoomGroupsRepository(provider) { ++time }
        val sync = EncryptedSyncRepository(provider, connection, { key }, now = { time })
        val invites = EncryptedInviteRepository(provider, connection, this, sync) { ++time }

        init {
            phones += this
            server.publicKeys[user] = key.publicKey
        }

        override suspend fun signedInUser() = user
        override fun accountKey() = key
        override suspend fun displayName() = user

        suspend fun sync(): SyncState {
            sync.syncNow()
            return sync.status.first().state
        }

        /** Sends [document] to the group as [id], without any of the app's own checks. */
        suspend fun forge(id: String, document: SyncDocument) {
            val space = database.sync().spaces().first { it.spaceId == goa.id }
            val rev = server.stored[goa.id to id]?.rev ?: 0
            val data = AesGcmJce(checkNotNull(space.key(space.keyVersion)))
                .encrypt(document.toText().toByteArray(), "${goa.id}|$id|${rev + 1}".toByteArray())
            val result = connection.push(goa.id, space.keyVersion, listOf(PushRecord(id, rev, data))).single()
            assertTrue("the server cannot see what is wrong with it", result.isSaved)
        }

        /** Everything the screens read when the app opens. */
        suspend fun contents() = listOf(
            personal.entries.first(), personal.deletedEntries.first(), personal.accounts.first(), personal.categories.first(),
            planning.rules.first(), planning.budgets(MONTH).first(), groups.groups.first(), groups.expenses.first(),
            groups.settlements.first(), groups.activity.first(), groups.ledgers().first().map { it.balances },
        )
    }

    private val goa = Group(GOA, "Goa trip", "travel", listOf(Member(ME, "", isMe = true), Member(BILAL, "Bilal")))

    private fun dinner(id: String = DINNER, groupId: String = GOA) = SharedExpense(
        id, groupId, "Dinner", "system:food", 300_00, LocalDate.of(2026, 12, 21), SplitType.Equal,
        listOf(Paid(ME, 300_00)), listOf(Share(ME, 150_00), Share(BILAL, 150_00)),
    )

    /** Asha has an entry and a budget of her own, and shares a group with Bilal. */
    private suspend fun twoPeople(): Pair<Phone, Phone> {
        val asha = Phone("asha")
        asha.personal.saveEntry(Entry(OWN, EntryType.Expense, CASH, null, 500_00, "system:food", "Private", LocalDate.of(2026, 12, 20)))
        asha.planning.saveBudget(MONTH, Budget(null, 20_000_00))
        asha.groups.saveGroup(goa)
        asha.groups.saveExpense(dinner(), CASH)
        assertEquals(SyncState.Synced, asha.sync())
        val bilal = Phone("bilal")
        bilal.invites.join(asha.invites.create(GOA))
        bilal.invites.claim(GOA, BILAL, "Bilal")
        bilal.sync()
        asha.sync()
        return asha to bilal
    }

    /** What Bilal would start from: an expense he may add, written the way the app does. */
    private suspend fun Phone.realExpense() = checkNotNull(database.groups().expense(DINNER)).copy(id = FORGED, createdBy = BILAL)

    @After
    fun tearDown() = phones.forEach { it.database.close() }

    @Test
    fun `a member cannot reach another member's own data`() = runBlocking {
        val (asha, bilal) = twoPeople()
        val account = checkNotNull(asha.database.accounts().find(CASH))
        val entry = checkNotNull(asha.database.transactions().find(OWN))
        val before = asha.contents()
        val expense = bilal.realExpense()
        val later = time + 1_000

        val attacks = listOf(
            // Hidden behind an expense that does belong to the group.
            SyncDocument(v = 2, expense = expense, account = account.copy(name = "Changed", openingBalanceMinor = 1, updatedAt = later)),
            SyncDocument(v = 2, expense = expense, transaction = entry.copy(amountMinor = 1, updatedAt = later)),
            SyncDocument(v = 2, expense = expense, settlement = SettlementEntity(LUNCH, GOA, ME, BILAL, 1, "INR", "2026-12-21", later, later)),
            // On its own.
            SyncDocument(account = account.copy(id = FORGED, updatedAt = later)),
            SyncDocument(transaction = entry.copy(id = FORGED, updatedAt = later)),
            SyncDocument(budget = BudgetEntity(FORGED, "2026-12", null, 1, later)),
            SyncDocument(v = 5, loan = LoanMoveEntity(FORGED, null, "borrowed", "Bilal", 1, "INR", CASH, "2026-12-21", null, "", later, later)),
            // Under another name than the server knows it by, or for another group.
            SyncDocument(v = 2, expense = expense.copy(id = DINNER, title = "Changed", updatedAt = later)),
            SyncDocument(v = 2, expense = expense.copy(groupId = OTHER)),
            // Nothing at all.
            SyncDocument(v = 2),
        )
        for (attack in attacks) {
            bilal.forge(FORGED, attack)
            assertEquals("$attack", SyncState.Synced, asha.sync())
            assertEquals("$attack", before, asha.contents())
        }
        // Removing for good, by the ID of an entry and by that of the payment for the dinner.
        for (id in listOf(OWN, stableId("group-money:$DINNER"))) {
            bilal.forge(id, SyncDocument(gone = true))
            assertEquals(SyncState.Synced, asha.sync())
            assertEquals(before, asha.contents())
        }
    }

    @Test
    fun `a member cannot stop another member's own data from syncing`() = runBlocking {
        val (asha, bilal) = twoPeople()
        val later = time + 1_000
        val january = MONTH.plusMonths(1)
        // Anyone can work out these IDs: the account every phone starts with, and next month's budget.
        bilal.forge(CASH, SyncDocument(v = 2, expense = bilal.realExpense().copy(id = CASH, updatedAt = later)))
        val budgetId = stableId("budget:$january:")
        bilal.forge(budgetId, SyncDocument(v = 2, expense = bilal.realExpense().copy(id = budgetId, updatedAt = later)))
        assertEquals(SyncState.Synced, asha.sync())
        assertNull(asha.database.groups().expense(budgetId))
        // Notes in the history may have such an ID, but do not get in the way.
        bilal.forge(budgetId, SyncDocument.of(ActivityEntity(budgetId, GOA, DINNER, ActivityEntity.COMMENT, BILAL, "Hello", time)))
        assertEquals(SyncState.Synced, asha.sync())

        asha.personal.saveAccount(asha.personal.accounts.first().first { it.id == CASH }.copy(name = "Purse"))
        asha.planning.saveBudget(january, Budget(null, 25_000_00))
        assertEquals(SyncState.Synced, asha.sync())

        val second = Phone("asha", asha.key)
        assertEquals(SyncState.Synced, second.sync())
        assertEquals("Purse", second.personal.accounts.first().first { it.id == CASH }.name)
        assertEquals(listOf(Budget(null, 25_000_00)), second.planning.budgets(january).first())
    }

    @Test
    fun `a record cannot take over one of another group`() = runBlocking {
        val (asha, bilal) = twoPeople()
        asha.groups.saveGroup(goa.copy(id = OTHER, name = "Home", members = listOf(Member(HOME_ME, "", isMe = true), Member(HOME_CHEN, "Chen"))))
        asha.groups.saveExpense(
            dinner(LUNCH, OTHER).copy(paid = listOf(Paid(HOME_ME, 300_00)), shares = listOf(Share(HOME_CHEN, 300_00))), CASH,
        )
        asha.groups.saveSettlement(Settlement(PAID_BACK, OTHER, HOME_CHEN, HOME_ME, 100_00, LocalDate.of(2026, 12, 22)), CASH)
        asha.sync()
        val before = asha.contents()
        val later = time + 1_000

        bilal.forge(LUNCH, SyncDocument(v = 2, expense = bilal.realExpense().copy(id = LUNCH, updatedAt = later)))
        bilal.forge(PAID_BACK, SyncDocument(v = 2, settlement = SettlementEntity(PAID_BACK, GOA, ME, BILAL, 1, "INR", "2026-12-21", later, later)))
        bilal.forge(HOME_CHEN, SyncDocument(v = 2, member = MemberEntity(HOME_CHEN, GOA, "Changed", "active", later, later)))

        assertEquals(SyncState.Synced, asha.sync())
        assertEquals(before, asha.contents())
    }

    @Test
    fun `a broken record is left out and everything else arrives`() = runBlocking {
        val (asha, bilal) = twoPeople()
        val before = asha.contents()
        for (expense in broken(bilal.realExpense())) {
            bilal.forge(FORGED, SyncDocument(v = 2, expense = expense))
            assertEquals("$expense", SyncState.Synced, asha.sync())
            assertEquals("$expense", before, asha.contents())
        }
        val settlement = SettlementEntity(PAID_BACK, GOA, BILAL, ME, 50_00, "INR", "2026-12-21", time, time)
        val brokenSettlements = listOf(
            settlement.copy(settledOn = "yesterday"), settlement.copy(amountMinor = 0), settlement.copy(amountMinor = Long.MAX_VALUE),
            settlement.copy(toMemberId = BILAL),
        )
        for (row in brokenSettlements) {
            bilal.forge(PAID_BACK, SyncDocument(v = 2, settlement = row))
            assertEquals("$row", SyncState.Synced, asha.sync())
            assertEquals("$row", before, asha.contents())
        }

        bilal.groups.saveExpense(dinner(LUNCH), null)
        bilal.sync()
        assertEquals(SyncState.Synced, asha.sync())
        assertEquals(setOf(DINNER, LUNCH), asha.groups.expenses.first().map { it.id }.toSet())
    }

    @Test
    fun `a broken record from before this check no longer stops the app`() = runBlocking {
        val (asha, bilal) = twoPeople()
        val before = asha.contents()
        broken(bilal.realExpense()).forEachIndexed { index, expense ->
            // As an earlier version of the app would have saved it.
            asha.database.groups().saveExpense(expense.copy(id = UUID(0, index.toLong()).toString()))
        }
        asha.database.groups().saveSettlement(SettlementEntity(PAID_BACK, GOA, BILAL, ME, 50_00, "INR", "yesterday", time, time))
        assertEquals(before, asha.contents())
    }

    @Test
    fun `a member's key that locks nothing is not accepted`() = runBlocking {
        val (asha, bilal) = twoPeople()
        val row = asha.database.groups().members(GOA).single { it.id == BILAL }
        for (key in listOf("", "xyz", "00ff")) {
            bilal.forge(BILAL, SyncDocument(v = 2, member = row.copy(publicKey = key, updatedAt = time + 1_000)))
            assertEquals(SyncState.Synced, asha.sync())
            assertEquals(row, asha.database.groups().members(GOA).single { it.id == BILAL })
        }
    }

    @Test
    fun `an old version that is not of its own record cannot be used`() = runBlocking {
        val (asha, bilal) = twoPeople()
        fun version(expense: ExpenseEntity) = SyncDocument.of(expense).toText()
        val real = bilal.realExpense()
        val versions = listOf(
            version(real.copy(id = LUNCH)), version(real.copy(id = DINNER, groupId = OTHER)),
            version(real.copy(id = DINNER, spentOn = "yesterday")), "not a document",
        )
        val before = asha.groups.activity.first()
        for (text in versions) {
            val id = UUID.randomUUID().toString()
            bilal.forge(id, SyncDocument.of(ActivityEntity(id, GOA, DINNER, ActivityEntity.CHANGED, BILAL, text, time)))
            assertEquals(SyncState.Synced, asha.sync())
            asha.groups.restoreVersion(id)
        }
        assertEquals(before, asha.groups.activity.first())
        assertNull(asha.database.groups().expense(LUNCH))
        assertFalse(asha.groups.expenses.first().any { it.groupId == OTHER })
    }

    private fun broken(real: ExpenseEntity): List<ExpenseEntity> {
        fun parts(paid: Long, vararg shares: Long) = ExpenseParts(
            listOf(ExpenseParts.Part(ME, paid)),
            shares.mapIndexed { index, amount -> ExpenseParts.Part(if (index == 0) ME else BILAL, amount) },
        )
        val item = ExpenseParts.Item("1", "item", "Tea", 300_00, mapOf(ME to 1))
        return listOf(
            real.copy(spentOn = "2026-02-31"),
            real.copy(spentOn = "+999999999-12-31"),
            real.copy(spentOn = ""),
            real.copy(splitType = "guess"),
            real.copy(totalMinor = 0),
            real.copy(totalMinor = 299_00),
            real.copy(parts = "not JSON"),
            real.copy(parts = "{}"),
            real.copy(parts = parts(300_00, 100_00).toText()),
            real.copy(parts = parts(300_00, 400_00, -100_00).toText()),
            real.copy(totalMinor = Long.MAX_VALUE, parts = parts(Long.MAX_VALUE, Long.MAX_VALUE).toText()),
            real.copy(splitType = "items"),
            real.copy(splitType = "items", parts = parts(300_00, 300_00).copy(items = listOf(item.copy(kind = "guess"))).toText()),
            real.copy(splitType = "items", parts = parts(300_00, 300_00).copy(items = listOf(item.copy(people = mapOf(ME to 0)))).toText()),
        )
    }

    private companion object {
        val MONTH: YearMonth = YearMonth.of(2026, 12)
        const val GOA = "00000000-0000-4000-8000-000000000a01"
        const val OTHER = "00000000-0000-4000-8000-000000000a02"
        const val ME = "00000000-0000-4000-8000-000000000b01"
        const val BILAL = "00000000-0000-4000-8000-000000000b02"
        const val HOME_ME = "00000000-0000-4000-8000-000000000b03"
        const val HOME_CHEN = "00000000-0000-4000-8000-000000000b04"
        const val CASH = "00000000-0000-4000-8000-000000000001"
        const val OWN = "00000000-0000-4000-8000-0000000000c1"
        const val DINNER = "00000000-0000-4000-8000-0000000000d1"
        const val LUNCH = "00000000-0000-4000-8000-0000000000d2"
        const val PAID_BACK = "00000000-0000-4000-8000-0000000000d3"
        const val FORGED = "00000000-0000-4000-8000-0000000000f1"
    }
}
