package io.github.rhlshlt.expensetracker.data

import androidx.room.withTransaction
import io.github.rhlshlt.expensetracker.domain.Budget
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.Frequency
import io.github.rhlshlt.expensetracker.domain.RecurringRule
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** Recurring entries and budgets. */
interface PlanningRepository {
    /** Next due first. Includes finished rules. */
    val rules: Flow<List<RecurringRule>>

    suspend fun saveRule(rule: RecurringRule)

    /** Entries the rule already added stay. */
    suspend fun removeRule(id: String)

    /** Adds the entry that is due next and moves the rule on to its following date. */
    suspend fun addDueEntry(ruleId: String)

    /** Moves the rule on without adding anything. */
    suspend fun skipDueEntry(ruleId: String)

    /**
     * Adds everything that has become due for rules the user set to automatic, including dates
     * missed while the phone was off. Safe to call as often as needed.
     */
    suspend fun addAutomaticEntries(today: LocalDate)

    /** The budgets in force in [month]. */
    fun budgets(month: YearMonth): Flow<List<Budget>>

    /** Applies from [month] on and leaves earlier months as they were. Zero removes the budget. */
    suspend fun saveBudget(month: YearMonth, budget: Budget)
}

internal class RoomPlanningRepository(
    private val provider: DatabaseProvider,
    private val now: () -> Long = System::currentTimeMillis,
) : PlanningRepository {

    override val rules: Flow<List<RecurringRule>> = flow {
        emitAll(provider.get().planning().observeRules().map { rows -> rows.map { it.toRule() } })
    }.flowOn(Dispatchers.Default)

    override suspend fun saveRule(rule: RecurringRule) = provider.get().planning().saveRule(rule.toEntity())

    override suspend fun removeRule(id: String) {
        val planning = provider.get().planning()
        val rule = planning.findRule(id) ?: return
        val time = now()
        planning.saveRule(rule.copy(deletedAt = time, updatedAt = time))
    }

    override suspend fun addDueEntry(ruleId: String) = advance(ruleId, addEntry = true)

    override suspend fun skipDueEntry(ruleId: String) = advance(ruleId, addEntry = false)

    override suspend fun addAutomaticEntries(today: LocalDate) {
        val database = provider.get()
        // One transaction, so a rule can never move on without its entries being saved.
        database.withTransaction {
            for (row in database.planning().dueRules(today.toString())) {
                val rule = row.toRule()
                if (!rule.addAutomatically) continue
                val dates = rule.dueDates(today)
                for (date in dates) addEntry(database, rule, date)
                dates.lastOrNull()?.let { database.planning().saveRule(rule.copy(nextDue = rule.dateAfter(it)).toEntity()) }
            }
        }
    }

    override fun budgets(month: YearMonth): Flow<List<Budget>> = flow {
        emitAll(
            provider.get().planning().observeBudgets(month.toString()).map { rows ->
                rows.map { Budget(it.categoryId, it.amountMinor) }
            },
        )
    }.flowOn(Dispatchers.Default)

    override suspend fun saveBudget(month: YearMonth, budget: Budget) = provider.get().planning().saveBudget(
        BudgetEntity(
            id = stableId("budget:$month:${budget.categoryId.orEmpty()}"),
            month = month.toString(),
            categoryId = budget.categoryId,
            amountMinor = budget.amountPaise,
            updatedAt = now(),
        ),
    )

    private suspend fun advance(ruleId: String, addEntry: Boolean) {
        val database = provider.get()
        database.withTransaction {
            val rule = database.planning().findRule(ruleId)?.toRule() ?: return@withTransaction
            if (rule.isFinished) return@withTransaction
            if (addEntry) addEntry(database, rule, rule.nextDue)
            database.planning().saveRule(rule.copy(nextDue = rule.dateAfter(rule.nextDue)).toEntity())
        }
    }

    private suspend fun addEntry(database: ExpenseDatabase, rule: RecurringRule, date: LocalDate) {
        // The ID depends only on the rule and the date, so the same rent is never added twice, even
        // by two phones. If the user deleted it, it stays deleted.
        val entry = rule.entryOn(date, stableId("recurring:${rule.id}:$date"))
        if (database.transactions().find(entry.id) != null) return
        val time = now()
        database.transactions().save(
            TransactionEntity(
                id = entry.id,
                type = entry.type.key,
                accountId = entry.accountId,
                toAccountId = entry.toAccountId,
                amountMinor = entry.amountPaise,
                currency = "INR",
                categoryId = entry.categoryId,
                merchant = entry.description,
                occurredOn = date.toString(),
                source = "recurring",
                recurringRuleId = rule.id,
                createdAt = time,
                updatedAt = time,
            ),
        )
    }

    private fun RecurringRule.toEntity() = RecurringRuleEntity(
        id = id,
        type = type.key,
        accountId = accountId,
        toAccountId = toAccountId,
        categoryId = categoryId,
        title = title.trim(),
        amountMinor = amountPaise,
        frequency = frequency.key,
        intervalCount = every,
        anchorOn = startsOn.toString(),
        nextDueOn = nextDue.toString(),
        endsOn = endsOn?.toString(),
        addAutomatically = addAutomatically,
        updatedAt = now(),
    )
}

/** The same text always gives the same ID, on every phone. */
internal fun stableId(text: String): String = UUID.nameUUIDFromBytes(text.toByteArray()).toString()

private val Frequency.key: String
    get() = when (this) {
        Frequency.Daily -> "daily"
        Frequency.Weekly -> "weekly"
        Frequency.Monthly -> "monthly"
        Frequency.Yearly -> "yearly"
    }

internal fun RecurringRuleEntity.toRule() = RecurringRule(
    id = id,
    title = title,
    type = EntryType.entries.first { it.key == type },
    accountId = accountId,
    toAccountId = toAccountId,
    categoryId = categoryId,
    amountPaise = amountMinor,
    frequency = Frequency.entries.first { it.key == frequency },
    every = intervalCount,
    startsOn = LocalDate.parse(anchorOn),
    nextDue = LocalDate.parse(nextDueOn),
    endsOn = endsOn?.let(LocalDate::parse),
    addAutomatically = addAutomatically,
)
