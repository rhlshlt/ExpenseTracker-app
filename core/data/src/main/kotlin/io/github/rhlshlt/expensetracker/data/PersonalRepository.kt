package io.github.rhlshlt.expensetracker.data

import androidx.room.withTransaction
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.AccountType
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.CategoryKind
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.ReplacedEntry
import io.github.rhlshlt.expensetracker.domain.entries
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** How long a deleted entry can be brought back. */
const val RESTORE_DAYS = 30

/** The user's own accounts and entries. Every flow updates by itself when something changes. */
interface PersonalRepository {
    /** Includes archived accounts, because older entries still show their names. */
    val accounts: Flow<List<Account>>
    /** Includes archived categories, for the same reason. */
    val categories: Flow<List<Category>>

    /** Tags in use, most used first. */
    val tags: Flow<List<String>>

    /**
     * Newest first. Includes the user's part of group expenses, and money borrowed or lent. Those are
     * changed in their group or loan.
     */
    val entries: Flow<List<Entry>>

    /** Entries deleted in the last [RESTORE_DAYS] days, latest first. */
    val deletedEntries: Flow<List<Entry>>

    suspend fun checkStorage(): StorageStatus

    /** Removes for good what was deleted more than [RESTORE_DAYS] days ago. */
    suspend fun purgeDeletedEntries()

    suspend fun saveEntry(entry: Entry)

    /** The entry can be brought back with [restoreEntry]. */
    suspend fun deleteEntry(id: String)
    suspend fun restoreEntry(id: String)

    /** Changes that were not kept because another phone changed the same entry later. Latest first. */
    val replacedEntries: Flow<List<ReplacedEntry>>

    /** Uses that version after all. The one it replaces takes its place, so nothing is lost. */
    suspend fun useReplaced(id: String)

    /** [Account.balancePaise] is ignored: balances always come from entries. */
    suspend fun saveAccount(account: Account)

    /** Archives the account if any entry uses it, so history keeps making sense. Otherwise deletes it. */
    suspend fun removeAccount(id: String)

    /** Adds or changes one of the user's own categories. */
    suspend fun saveCategory(category: Category)

    /** Stops offering the category. Entries that use it keep it. Built-in categories stay. */
    suspend fun removeCategory(id: String)
}

internal class RoomPersonalRepository(
    private val provider: DatabaseProvider,
    private val now: () -> Long = System::currentTimeMillis,
) : PersonalRepository {

    override val accounts: Flow<List<Account>> = observe { database ->
        database.accounts().observeWithBalances().map { rows -> rows.map { it.toAccount() } }
    }

    override val categories: Flow<List<Category>> = observe { database ->
        database.categories().observeAll().map { rows -> rows.map { it.toCategory() } }
    }

    override val tags: Flow<List<String>> = observe { it.tags().observeNames() }

    override val entries: Flow<List<Entry>> = observe { database ->
        val loans = database.loans().observe().map { rows ->
            rows.toLoans().flatMap { timed -> timed.loan.entries().map { TimedEntry(it, timed.createdAt[it.id] ?: 0) } }
        }
        combine(database.transactions().observePersonal(), database.groups().observeEntries(), loans) { own, fromGroups, fromLoans ->
            (own.map { TimedEntry(it.toEntry(), it.transaction.createdAt) } + fromGroups + fromLoans)
                .sortedWith(compareByDescending<TimedEntry> { it.entry.date }.thenByDescending { it.createdAt })
                .map { it.entry }
        }
    }

    override val deletedEntries: Flow<List<Entry>> = observe { database ->
        database.transactions().observeDeleted().map { rows -> rows.map { it.toEntry() } }
    }

    override suspend fun checkStorage() = provider.check()

    override suspend fun purgeDeletedEntries() {
        val before = now() - TimeUnit.DAYS.toMillis(RESTORE_DAYS.toLong())
        provider.get().transactions().purgeDeleted(before)
        provider.get().activities().purgePersonal(before)
    }

    override val replacedEntries: Flow<List<ReplacedEntry>> = observe { database ->
        database.activities().observePersonal().map { rows ->
            rows.mapNotNull { row ->
                val document = row.document()
                document?.transaction?.takeIf { it.isOwnEntry }?.let { ReplacedEntry(row.id, it.toEntry(document.tags)) }
            }
        }
    }

    override suspend fun useReplaced(id: String) {
        val database = provider.get()
        database.withTransaction {
            val wanted = database.activities().find(id)?.document()
            val entry = wanted?.transaction ?: return@withTransaction
            val time = now()
            val current = database.sync().transaction(entry.id)
            if (current != null) {
                database.activities().save(
                    ActivityEntity(
                        UUID.randomUUID().toString(), "", entry.id, ActivityEntity.CONFLICT, "", SyncDocument.of(current).toText(), time,
                    ),
                )
            }
            database.saveTransaction(entry.copy(updatedAt = time, deletedAt = null), wanted.tags)
            database.activities().remove(id)
        }
    }

    override suspend fun saveEntry(entry: Entry) {
        val database = provider.get()
        database.withTransaction {
            val existing = database.transactions().find(entry.id)
            val time = now()
            database.saveTransaction(
                TransactionEntity(
                    id = entry.id,
                    type = entry.type.key,
                    accountId = entry.accountId,
                    toAccountId = entry.toAccountId,
                    amountMinor = entry.amountPaise,
                    currency = existing?.currency ?: "INR",
                    categoryId = entry.categoryId,
                    merchant = entry.description.trim().ifEmpty { null },
                    note = existing?.note,
                    occurredOn = entry.date.toString(),
                    source = existing?.source ?: "manual",
                    sourceHash = existing?.sourceHash,
                    recurringRuleId = existing?.recurringRuleId,
                    createdAt = existing?.createdAt ?: time,
                    updatedAt = time,
                ),
                entry.tags,
            )
        }
    }

    override suspend fun deleteEntry(id: String) {
        val time = now()
        provider.get().transactions().setDeleted(id, deletedAt = time, now = time)
    }

    override suspend fun restoreEntry(id: String) {
        provider.get().transactions().setDeleted(id, deletedAt = null, now = now())
    }

    override suspend fun saveAccount(account: Account) {
        val database = provider.get()
        database.withTransaction {
            val existing = database.accounts().find(account.id)
            database.accounts().save(
                AccountEntity(
                    id = account.id,
                    name = account.name.trim(),
                    type = account.type.key,
                    currency = existing?.currency ?: "INR",
                    openingBalanceMinor = account.openingBalancePaise,
                    creditLimitMinor = existing?.creditLimitMinor,
                    lastDigits = account.lastDigits,
                    sortOrder = existing?.sortOrder ?: database.accounts().nextSortOrder(),
                    updatedAt = now(),
                    archivedAt = existing?.archivedAt,
                ),
            )
        }
    }

    override suspend fun removeAccount(id: String) {
        val database = provider.get()
        database.withTransaction {
            val account = database.accounts().find(id) ?: return@withTransaction
            val time = now()
            database.accounts().save(
                if (database.transactions().existsForAccount(id) || database.loans().existsForAccount(id)) {
                    account.copy(archivedAt = time, updatedAt = time)
                } else {
                    account.copy(deletedAt = time, updatedAt = time)
                },
            )
        }
    }

    override suspend fun saveCategory(category: Category) {
        require(!category.isBuiltIn) { "Built-in categories cannot be changed" }
        val database = provider.get()
        database.withTransaction {
            val existing = database.categories().find(category.id)
            database.categories().save(
                CategoryEntity(
                    id = category.id,
                    name = category.name.trim(),
                    kind = if (category.kind == CategoryKind.Income) "income" else "expense",
                    icon = category.icon,
                    color = category.color,
                    isSystem = false,
                    sortOrder = existing?.sortOrder ?: database.categories().nextSortOrder(),
                    updatedAt = now(),
                    archivedAt = existing?.archivedAt,
                ),
            )
        }
    }

    override suspend fun removeCategory(id: String) = provider.get().categories().archive(id, now())

    private fun <T> observe(query: (ExpenseDatabase) -> Flow<T>): Flow<T> =
        flow { emitAll(query(provider.get())) }.flowOn(Dispatchers.Default)
}

// The words stored in the database are fixed separately from the Kotlin names, so renaming
// something in code can never make saved data unreadable.

private val AccountType.key: String
    get() = when (this) {
        AccountType.Cash -> "cash"
        AccountType.Bank -> "bank"
        AccountType.Upi -> "upi"
        AccountType.Wallet -> "wallet"
        AccountType.Credit -> "credit"
    }

internal val EntryType.key: String
    get() = when (this) {
        EntryType.Expense -> "expense"
        EntryType.Income -> "income"
        EntryType.Refund -> "refund"
        EntryType.Transfer -> "transfer"
    }

private fun AccountWithBalance.toAccount() = Account(
    id = account.id,
    name = account.name,
    // A kind added by a newer app shows as a bank account rather than stopping the app.
    type = AccountType.entries.firstOrNull { it.key == account.type } ?: AccountType.Bank,
    openingBalancePaise = account.openingBalanceMinor,
    balancePaise = balanceMinor,
    lastDigits = account.lastDigits,
    isArchived = account.archivedAt != null,
)

private fun CategoryEntity.toCategory() = Category(
    id = id,
    kind = if (kind == "income") CategoryKind.Income else CategoryKind.Expense,
    name = name,
    color = color,
    icon = icon,
    isArchived = archivedAt != null,
)

private fun TransactionWithTags.toEntry() = transaction.toEntry(tags.map { it.name }.sorted())

internal fun TransactionEntity.toEntry(tags: List<String>) = Entry(
    id = id,
    type = EntryType.entries.first { it.key == type },
    accountId = accountId,
    toAccountId = toAccountId,
    amountPaise = amountMinor,
    categoryId = categoryId,
    description = merchant.orEmpty(),
    date = LocalDate.parse(occurredOn),
    tags = tags,
)
