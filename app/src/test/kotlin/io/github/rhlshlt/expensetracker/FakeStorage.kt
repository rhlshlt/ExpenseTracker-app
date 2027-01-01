package io.github.rhlshlt.expensetracker

import android.app.PendingIntent
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.rhlshlt.expensetracker.data.AccountRepository
import io.github.rhlshlt.expensetracker.data.AccountStatus
import io.github.rhlshlt.expensetracker.data.BackupException
import io.github.rhlshlt.expensetracker.data.BackupInfo
import io.github.rhlshlt.expensetracker.data.BackupProblem
import io.github.rhlshlt.expensetracker.data.BackupRepository
import io.github.rhlshlt.expensetracker.data.DriveBackup
import io.github.rhlshlt.expensetracker.data.DriveBackupRepository
import io.github.rhlshlt.expensetracker.data.DriveException
import io.github.rhlshlt.expensetracker.data.DriveProblem
import io.github.rhlshlt.expensetracker.data.DriveState
import io.github.rhlshlt.expensetracker.data.DriveStatus
import io.github.rhlshlt.expensetracker.data.GroupsRepository
import io.github.rhlshlt.expensetracker.data.InviteException
import io.github.rhlshlt.expensetracker.data.InvitePreview
import io.github.rhlshlt.expensetracker.data.InviteProblem
import io.github.rhlshlt.expensetracker.data.InviteRepository
import io.github.rhlshlt.expensetracker.data.KeyStatus
import io.github.rhlshlt.expensetracker.data.LoansRepository
import io.github.rhlshlt.expensetracker.data.MembersRepository
import io.github.rhlshlt.expensetracker.data.OpenInvite
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.PlanningRepository
import io.github.rhlshlt.expensetracker.data.StorageStatus
import io.github.rhlshlt.expensetracker.data.SyncRepository
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.AccountType
import io.github.rhlshlt.expensetracker.domain.Activity
import io.github.rhlshlt.expensetracker.domain.ActivityAction
import io.github.rhlshlt.expensetracker.domain.BillItem
import io.github.rhlshlt.expensetracker.domain.Budget
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.CategoryKind
import io.github.rhlshlt.expensetracker.domain.Comment
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.Frequency
import io.github.rhlshlt.expensetracker.domain.Group
import io.github.rhlshlt.expensetracker.domain.ItemKind
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.domain.Paid
import io.github.rhlshlt.expensetracker.domain.RecoveryCode
import io.github.rhlshlt.expensetracker.domain.RecurringRule
import io.github.rhlshlt.expensetracker.domain.ReplacedEntry
import io.github.rhlshlt.expensetracker.domain.Settlement
import io.github.rhlshlt.expensetracker.domain.Share
import io.github.rhlshlt.expensetracker.domain.SharedExpense
import io.github.rhlshlt.expensetracker.domain.SplitType
import io.github.rhlshlt.expensetracker.groups.groupsModule
import io.github.rhlshlt.expensetracker.personal.EntryMemory
import io.github.rhlshlt.expensetracker.personal.EntryStart
import io.github.rhlshlt.expensetracker.personal.UsedMessages
import io.github.rhlshlt.expensetracker.personal.personalModule
import io.github.rhlshlt.expensetracker.settings.AppLock
import io.github.rhlshlt.expensetracker.settings.ThemeSettings
import io.github.rhlshlt.expensetracker.domain.entries
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import org.junit.rules.ExternalResource
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Keeps everything in memory, because the encrypted database cannot run outside Android. */
class FakeRepository(var status: StorageStatus = StorageStatus.Ready) : PersonalRepository {

    private val savedAccounts = MutableStateFlow(listOf(Account("cash", "Cash", AccountType.Cash, 0)))
    private val savedEntries = MutableStateFlow(emptyList<Entry>())
    private val deletedIds = MutableStateFlow(emptySet<String>())
    val loans = FakeLoans()

    override val entries = combine(savedEntries, deletedIds, loans.loans) { entries, deleted, loans ->
        (entries.filter { it.id !in deleted } + loans.flatMap { it.entries() }).sortedByDescending { it.date }
    }
    override val accounts = combine(savedAccounts, entries) { accounts, entries ->
        accounts.map { account ->
            val change = entries.sumOf { entry ->
                val isIncoming = entry.type == EntryType.Income || entry.type == EntryType.Refund
                val own = if (isIncoming) entry.amountPaise else -entry.amountPaise
                (if (entry.accountId == account.id) own else 0L) +
                    (if (entry.toAccountId == account.id) entry.amountPaise else 0L)
            }
            account.copy(balancePaise = account.openingBalancePaise + change)
        }
    }
    override val categories = MutableStateFlow(
        listOf(
            Category("system:food", CategoryKind.Expense, "Food", "#B3541E", "food"),
            Category("system:groceries", CategoryKind.Expense, "Groceries", "#3D7A37", "groceries"),
            Category("system:transport", CategoryKind.Expense, "Transport", "#2B6CB0", "transport"),
            Category("system:shopping", CategoryKind.Expense, "Shopping", "#8A4FBF", "shopping"),
            Category("system:rent", CategoryKind.Expense, "Rent", "#7A5C3E", "rent"),
            Category("system:bills", CategoryKind.Expense, "Bills", "#A66A00", "bills"),
            Category("system:health", CategoryKind.Expense, "Health", "#C0392B", "health"),
            Category("system:travel", CategoryKind.Expense, "Travel", "#0F7C8A", "travel"),
            Category("system:education", CategoryKind.Expense, "Education", "#4C5FD5", "education"),
            Category("system:other", CategoryKind.Expense, "Other", "#5F6B6D", "other"),
            Category("system:salary", CategoryKind.Income, "Salary", "#2F7D4F", "salary"),
            Category("system:other_income", CategoryKind.Income, "Other income", "#5F6B6D", "other_income"),
        ),
    )
    override val tags = entries.map { all -> all.flatMap { it.tags }.distinct() }

    override val deletedEntries = combine(savedEntries, deletedIds) { entries, deleted ->
        entries.filter { it.id in deleted }
    }

    override val replacedEntries = MutableStateFlow(emptyList<ReplacedEntry>())
    override suspend fun useReplaced(id: String) = Unit

    override suspend fun checkStorage() = status

    override suspend fun purgeDeletedEntries() = Unit

    override suspend fun saveEntry(entry: Entry) {
        savedEntries.value = listOf(entry) + savedEntries.value.filter { it.id != entry.id }
    }

    override suspend fun deleteEntry(id: String) {
        deletedIds.value += id
    }

    override suspend fun restoreEntry(id: String) {
        deletedIds.value -= id
    }

    override suspend fun saveAccount(account: Account) {
        savedAccounts.value = savedAccounts.value.filter { it.id != account.id } + account
    }

    override suspend fun removeAccount(id: String) {
        savedAccounts.value = savedAccounts.value.map { if (it.id == id) it.copy(isArchived = true) else it }
    }

    override suspend fun saveCategory(category: Category) {
        categories.value = categories.value.filter { it.id != category.id } + category
    }

    override suspend fun removeCategory(id: String) {
        categories.value = categories.value.map { if (it.id == id) it.copy(isArchived = true) else it }
    }

    /** A few realistic entries for pictures and tests that need some history. */
    suspend fun addExamples(today: LocalDate = LocalDate.now()) {
        saveAccount(Account("bank", "Beta Bank", AccountType.Bank, openingBalancePaise = 42_500_00))
        saveAccount(Account("card", "Credit card", AccountType.Credit, openingBalancePaise = -3_200_00))
        fun entry(id: String, type: EntryType, account: String, paise: Long, category: String?, text: String, days: Long) =
            Entry(id, type, account, null, paise, category, text, today.minusDays(days))
        saveEntry(entry("1", EntryType.Income, "bank", 85_000_00, "system:salary", "", 1))
        saveEntry(entry("2", EntryType.Expense, "card", 1_249_00, "system:shopping", "Running shoes", 1))
        saveEntry(Entry("3", EntryType.Transfer, "bank", "cash", 2_000_00, date = today))
        saveEntry(entry("4", EntryType.Expense, "cash", 45_50, "system:food", "Chai and samosa", 0).copy(tags = listOf("Office")))
        saveEntry(entry("6", EntryType.Expense, "bank", 2_400_00, "system:bills", "Electricity", 40))
        saveEntry(entry("7", EntryType.Income, "bank", 80_000_00, "system:salary", "", 31))
        saveEntry(entry("5", EntryType.Refund, "card", 300_00, "system:shopping", "", 0))
    }
}

class FakePlanning(private val repository: PersonalRepository) : PlanningRepository {

    override val rules = MutableStateFlow(emptyList<RecurringRule>())
    private val savedBudgets = MutableStateFlow(emptyList<Budget>())

    override suspend fun saveRule(rule: RecurringRule) {
        rules.value = rules.value.filter { it.id != rule.id } + rule
    }

    override suspend fun removeRule(id: String) {
        rules.value = rules.value.filter { it.id != id }
    }

    override suspend fun addDueEntry(ruleId: String) {
        val rule = rules.value.first { it.id == ruleId }
        repository.saveEntry(rule.entryOn(rule.nextDue, "${rule.id}-${rule.nextDue}"))
        skipDueEntry(ruleId)
    }

    override suspend fun skipDueEntry(ruleId: String) {
        val rule = rules.value.first { it.id == ruleId }
        saveRule(rule.copy(nextDue = rule.dateAfter(rule.nextDue)))
    }

    override suspend fun addAutomaticEntries(today: LocalDate) = Unit

    override fun budgets(month: YearMonth) = savedBudgets

    override suspend fun saveBudget(month: YearMonth, budget: Budget) {
        val others = savedBudgets.value.filter { it.categoryId != budget.categoryId }
        savedBudgets.value = if (budget.amountPaise > 0) others + budget else others
    }

    suspend fun addExamples(today: LocalDate = LocalDate.now()) {
        val rent = RecurringRule(
            id = "rent",
            title = "Rent",
            type = EntryType.Expense,
            accountId = "bank",
            categoryId = "system:rent",
            amountPaise = 12_000_00,
            frequency = Frequency.Monthly,
            startsOn = today,
        )
        saveRule(rent)
        saveRule(rent.copy(id = "gym", title = "Gym", amountPaise = 999_00, categoryId = "system:other", nextDue = today.plusDays(1)))
        saveBudget(YearMonth.from(today), Budget(null, 5_000_00))
        saveBudget(YearMonth.from(today), Budget("system:shopping", 1_000_00))
    }
}

/** The lock as most people start: turned off. */
fun openLock() = AppLock(
    InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("no-lock", Context.MODE_PRIVATE),
)

class FakeBackups : BackupRepository {
    override var lastSaved: LocalDate? = null

    override suspend fun save(output: OutputStream, password: String): BackupInfo {
        lastSaved = LocalDate.now()
        return BackupInfo(3, null)
    }

    override suspend fun prepareRestore(input: InputStream, password: String): BackupInfo =
        if (password == "right password") BackupInfo(3, null) else throw BackupException(BackupProblem.WrongPasswordOrFile)

    override suspend fun confirmRestore() = Unit
    override suspend fun cancelRestore() = Unit
}

class FakeGroups : GroupsRepository {
    override val groups = MutableStateFlow(emptyList<Group>())
    override val expenses = MutableStateFlow(emptyList<SharedExpense>())
    override val settlements = MutableStateFlow(emptyList<Settlement>())
    override val activity = MutableStateFlow(emptyList<Activity>())
    val accounts = mutableMapOf<String, String?>()
    var restoredVersion: String? = null
    private val deleted = mutableListOf<SharedExpense>()

    /** How the group was when the user started editing it. */
    var editedFrom: Group? = null

    override suspend fun saveGroup(group: Group, before: Group?) {
        editedFrom = before
        // Like a group that is only on this phone: whoever made it is its admin.
        groups.value = groups.value.filter { it.id != group.id } + group.copy(isAdmin = !group.isLeft)
    }

    override suspend fun removeGuest(groupId: String, memberId: String) {
        groups.value = groups.value.map { group ->
            if (group.id == groupId) group.copy(members = group.members.map { if (it.id == memberId) it.copy(isActive = false) else it }) else group
        }
    }

    override suspend fun deleteGroup(id: String) {
        groups.value = groups.value.filter { it.id != id }
    }

    override suspend fun saveExpense(expense: SharedExpense, accountId: String?) {
        expenses.value = expenses.value.filter { it.id != expense.id } + expense
        accounts[expense.id] = accountId
    }

    override suspend fun saveSettlement(settlement: Settlement, accountId: String?) {
        settlements.value = settlements.value.filter { it.id != settlement.id } + settlement
        accounts[settlement.id] = accountId
    }

    override suspend fun accountOf(recordId: String) = accounts[recordId]

    override suspend fun deleteRecord(id: String) {
        deleted += expenses.value.filter { it.id == id }
        expenses.value = expenses.value.filter { it.id != id }
        settlements.value = settlements.value.filter { it.id != id }
    }

    override suspend fun restoreRecord(id: String) {
        expenses.value += deleted.filter { it.id == id }
    }

    override suspend fun restoreVersion(activityId: String) {
        restoredVersion = activityId
    }

    val comments = MutableStateFlow(emptyList<Comment>())

    override fun comments(recordId: String) = comments.map { all -> all.filter { it.recordId == recordId } }

    override suspend fun addComment(groupId: String, recordId: String, text: String) {
        comments.value += Comment("c${comments.value.size}", recordId, "me", text.trim(), System.currentTimeMillis())
    }

    override suspend fun removeComment(commentId: String) {
        comments.value = comments.value.filter { it.id != commentId }
    }

    suspend fun addExamples(today: LocalDate = LocalDate.now()) {
        val me = Member("me", "", isMe = true)
        saveGroup(Group("goa", "Goa trip", "travel", listOf(me, Member("b", "Bilal"), Member("c", "Chen"))))
        saveGroup(Group("flat", "Flat", "rent", listOf(me, Member("d", "Dev"))))
        fun expense(id: String, group: String, title: String, category: String, payer: String, ago: Long, vararg shares: Pair<String, Long>) =
            SharedExpense(
                id, group, title, category, shares.sumOf { it.second }, today.minusDays(ago), SplitType.Exact,
                listOf(Paid(payer, shares.sumOf { it.second })), shares.map { Share(it.first, it.second) },
            )
        saveExpense(expense("dinner", "goa", "Dinner", "system:food", "me", 0, "me" to 367_50L, "b" to 262_50L, "c" to 210_00L), "cash")
        saveExpense(
            SharedExpense(
                "bill", "goa", "Lunch", "system:food", 840_00, today.minusDays(2), SplitType.Items,
                listOf(Paid("me", 840_00)), listOf(Share("me", 367_50), Share("b", 262_50), Share("c", 210_00)),
                listOf(
                    BillItem("1", ItemKind.Item, "Pizza", 500_00, mapOf("me" to 1, "b" to 1)),
                    BillItem("2", ItemKind.Item, "Coke", 100_00, mapOf("me" to 1)),
                    BillItem("3", ItemKind.Item, "Fries", 200_00, mapOf("c" to 1)),
                    BillItem("tax", ItemKind.Tax, paise = 40_00),
                ),
            ),
            "cash",
        )
        saveExpense(expense("cab", "goa", "Cab to the beach", "system:transport", "b", 1, "me" to 200_00L, "b" to 200_00L, "c" to 200_00L), null)
        saveExpense(expense("wifi", "flat", "", "system:bills", "d", 3, "me" to 399_50L, "d" to 399_50L), null)
        saveSettlement(Settlement("paid", "goa", "c", "me", 100_00, today), "cash")
        val dinner = expenses.value.first { it.id == "dinner" }
        val old = dinner.copy(
            totalPaise = 900_00,
            paid = listOf(Paid("me", 900_00)),
            shares = listOf(Share("me", 300_00), Share("b", 300_00), Share("c", 300_00)),
        )
        val now = System.currentTimeMillis()
        activity.value = listOf(
            Activity("h4", "goa", "paid", ActivityAction.Added, "c", now - 60_000, settlement = settlements.value.single()),
            Activity("h3", "goa", "dinner", ActivityAction.Conflict, "me", now - 3_600_000, expense = old),
            Activity("h2", "goa", "dinner", ActivityAction.Changed, "b", now - 4_000_000, expense = dinner),
            Activity("h1", "goa", "dinner", ActivityAction.Added, "me", now - 90_000_000, expense = old),
        )
    }
}

class FakeInvites(private val groups: FakeGroups) : InviteRepository {
    var created = 0
    var createdFor: String? = null
    var claimed: Pair<String?, String>? = null
    val open = mutableListOf<OpenInvite>()

    override suspend fun create(groupId: String, forMemberId: String?): String {
        created++
        createdFor = forMemberId
        open += OpenInvite("i$created", forMemberId, if (forMemberId == null) 10 else 1, System.currentTimeMillis())
        return "https://rhlshlt.github.io/join/#0123456789abcdef0123456789abcdef.AAAAAAAAAAAAAAAAAAAAAA"
    }

    override suspend fun stopAll(groupId: String) = open.clear()

    override suspend fun stop(groupId: String, inviteId: String) {
        open.removeAll { it.id == inviteId }
    }

    override suspend fun open(groupId: String) = open.toList()

    override suspend fun preview(link: String) = when {
        link.endsWith("good") -> InvitePreview("goa", "Goa trip", "Asha Rao", isMember = false)
        link.endsWith("forbilal") -> InvitePreview("goa", "Goa trip", "Asha Rao", isMember = false, forMemberId = "b", forName = "Bilal")
        else -> throw InviteException(InviteProblem.NotValid)
    }

    override suspend fun join(link: String): String {
        groups.saveGroup(Group("goa", "Goa trip", "travel", listOf(Member("a", "Asha Rao", hasAccount = true), Member("b", "Bilal"), Member("c", "Chen"))))
        return "goa"
    }

    override suspend fun claim(groupId: String, memberId: String?, name: String) {
        claimed = memberId to name
    }

    override suspend fun myName() = "Bilal Khan"
}

class FakeMembers(private val groups: FakeGroups) : MembersRepository {
    val removed = mutableListOf<String>()
    var problem: InviteProblem? = null
    val admins = mutableSetOf("me")

    override suspend fun admins(groupId: String) = admins.toSet()

    override suspend fun setAdmin(groupId: String, memberId: String, isAdmin: Boolean) {
        problem?.let { throw InviteException(it) }
        if (isAdmin) admins += memberId else admins -= memberId
    }

    override suspend fun remove(groupId: String, memberId: String) {
        problem?.let { throw InviteException(it) }
        removed += memberId
    }

    override suspend fun leave(groupId: String) {
        problem?.let { throw InviteException(it) }
        groups.groups.value = groups.groups.value.map { if (it.id == groupId) it.copy(isLeft = true) else it }
    }
}

class FakeDriveBackups : DriveBackupRepository {
    override val status = MutableStateFlow(DriveStatus(DriveState.Off, lastSavedAt = null))
    var question: PendingIntent? = null
    var problem: DriveProblem? = null
    var code: RecoveryCode? = null
    var saved = listOf(DriveBackup("drive-1", Instant.ofEpochSecond(1_797_000_000)))

    private fun check() {
        problem?.let { throw DriveException(it) }
    }

    override suspend fun permission() = question

    override suspend fun turnOn() {
        check()
        status.value = DriveStatus(DriveState.On, lastSavedAt = 1_797_000_000_000)
    }

    override suspend fun turnOff() {
        status.value = status.value.copy(state = DriveState.Off)
    }

    override suspend fun backUpIfDue() = Unit
    override suspend fun shouldTellAboutPermission() = false

    override suspend fun backups(): List<DriveBackup> {
        check()
        return saved
    }

    override suspend fun prepareRestore(id: String, code: RecoveryCode?): BackupInfo {
        val needed = this.code
        if (needed != null && code == null) throw DriveException(DriveProblem.NeedsCode)
        if (needed != null && code != needed) throw DriveException(DriveProblem.WrongCode)
        return BackupInfo(3, null)
    }
}

/** Like appModule, without the widget. */
private val testAppModule = module { viewModel { AppViewModel(get(), get(), get(), get(), get(), get(), onEntriesChanged = {}) } }

class FakeRepositoryRule(val repository: FakeRepository = FakeRepository()) : ExternalResource() {

    /** What the website says is the newest version. The tests run as 0.9.1. */
    var latestVersion: String? = null
    val planning = FakePlanning(repository)
    val groups = FakeGroups()
    val invites = FakeInvites(groups)
    val members = FakeMembers(groups)
    val accounts = FakeAccounts().apply { status.value = AccountStatus.SignedIn("asha@example.com", KeyStatus.Ready) }

    override fun before() {
        val fakes = module {
            single<PersonalRepository> { repository }
            single<PlanningRepository> { planning }
            single<LoansRepository> { repository.loans }
            single<GroupsRepository> { groups }
            single<InviteRepository> { invites }
            single<MembersRepository> { members }
            single<AccountRepository> { accounts }
            single<BackupRepository> { FakeBackups() }
            single<SyncRepository> { FakeSync() }
            single<DriveBackupRepository> { FakeDriveBackups() }
            single {
                val context = ApplicationProvider.getApplicationContext<Context>()
                EntryStart(context.getSharedPreferences("entry-start", Context.MODE_PRIVATE))
            }
            single {
                val context = ApplicationProvider.getApplicationContext<Context>()
                UsedMessages(context.getSharedPreferences("used-messages", Context.MODE_PRIVATE))
            }
            single {
                val context = ApplicationProvider.getApplicationContext<Context>()
                ThemeSettings(context.getSharedPreferences("theme", Context.MODE_PRIVATE))
            }
            // On the test's own thread, so that waiting for the screen also waits for this.
            single { EntryMemory(get(), get(), Dispatchers.Unconfined) }
            single {
                val context = ApplicationProvider.getApplicationContext<Context>()
                AppUpdates(context.getSharedPreferences("updates", Context.MODE_PRIVATE), "0.9.1", fetch = { latestVersion })
            }
        }
        startKoin { modules(fakes, personalModule, groupsModule, testAppModule) }
    }

    override fun after() = stopKoin()
}
