package io.github.rhlshlt.expensetracker.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.GroupPart
import io.github.rhlshlt.expensetracker.domain.GroupPartKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json

/** "groups" is a reserved word in newer versions of SQLite. */
@Entity(tableName = "shared_groups")
@Serializable
internal data class GroupEntity(
    @PrimaryKey val id: String,
    val name: String,
    val icon: String,
    val currency: String,
    @ColumnInfo(name = "has_fewest_payments") val hasFewestPayments: Boolean,
    /** Which member uses this phone. Different for everyone, so it is never sent. */
    @Transient @ColumnInfo(name = "my_member_id") val myMemberId: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    /** [SPLIT] or [TRACKING]. Older apps leave it out, and those groups are all [SPLIT]. */
    val mode: String = SPLIT,
) {
    companion object {
        const val SPLIT = "split"
        const val TRACKING = "tracking"
    }
}

/** Separate from the group, so that two people can join at the same moment. */
@Entity(tableName = "group_members", indices = [Index("group_id", name = "idx_group_members_group")])
@Serializable
internal data class MemberEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "group_id") val groupId: String,
    val name: String,
    /** "active" or "removed". */
    val status: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    /** The account of this person. Null for someone without the app. */
    @ColumnInfo(name = "user_id") val userId: String? = null,
    /**
     * The public key of that account, in hex, for sending them a new group key. It travels locked with
     * the group's data, so the server cannot swap it for one of its own.
     */
    @ColumnInfo(name = "public_key") val publicKey: String? = null,
)

@Entity(tableName = "expenses", indices = [Index("group_id", "spent_on", name = "idx_expenses_group")])
@Serializable
internal data class ExpenseEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "group_id") val groupId: String,
    val title: String,
    @ColumnInfo(name = "category_id") val categoryId: String,
    @ColumnInfo(name = "total_minor") val totalMinor: Long,
    val currency: String,
    /** "equal", "exact", "percent", "shares" or "items". */
    @ColumnInfo(name = "split_type") val splitType: String,
    /** Who paid and who owes what, as [ExpenseParts]. Kept in one piece so it always fits the total. */
    val parts: String,
    @ColumnInfo(name = "spent_on") val spentOn: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    /** The member who added it. Null if it was added before Version 2. */
    @ColumnInfo(name = "created_by") val createdBy: String? = null,
)

/** Saved data: fields may be added but never renamed. */
@Serializable
internal data class ExpenseParts(val paid: List<Part>, val shares: List<Part>, val items: List<Item> = emptyList()) {
    @Serializable
    data class Part(val member: String, val amount: Long, val input: Long? = null)

    @Serializable
    data class Item(
        val id: String,
        /** "item", "tax", "tip" or "discount". */
        val kind: String,
        val name: String,
        val amount: Long,
        /** Portions for each member. */
        val people: Map<String, Int> = emptyMap(),
    )

    fun toText() = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Empty if it cannot be read. Such an expense is not shown, because its parts do not add up. */
        fun of(text: String): ExpenseParts = readable { json.decodeFromString(serializer(), text) } ?: ExpenseParts(emptyList(), emptyList())
    }
}

@Entity(tableName = "settlements", indices = [Index("group_id", "settled_on", name = "idx_settlements_group")])
@Serializable
internal data class SettlementEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "group_id") val groupId: String,
    @ColumnInfo(name = "from_member_id") val fromMemberId: String,
    @ColumnInfo(name = "to_member_id") val toMemberId: String,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val currency: String,
    @ColumnInfo(name = "settled_on") val settledOn: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    /** The member who noted it. Null if it was noted before Version 2. */
    @ColumnInfo(name = "created_by") val createdBy: String? = null,
)

@Dao
internal interface GroupDao {
    @Query("SELECT * FROM shared_groups WHERE deleted_at IS NULL ORDER BY created_at DESC")
    fun observeGroups(): Flow<List<GroupEntity>>

    @Query("SELECT * FROM group_members WHERE deleted_at IS NULL ORDER BY created_at, name")
    fun observeMembers(): Flow<List<MemberEntity>>

    // Only of groups that still exist.
    @Query(
        """
        SELECT e.* FROM expenses e JOIN shared_groups g ON g.id = e.group_id
        WHERE e.deleted_at IS NULL AND g.deleted_at IS NULL ORDER BY e.spent_on DESC, e.created_at DESC
        """,
    )
    fun observeExpenses(): Flow<List<ExpenseEntity>>

    @Query(
        """
        SELECT s.* FROM settlements s JOIN shared_groups g ON g.id = s.group_id
        WHERE s.deleted_at IS NULL AND g.deleted_at IS NULL ORDER BY s.settled_on DESC, s.created_at DESC
        """,
    )
    fun observeSettlements(): Flow<List<SettlementEntity>>

    @Query("SELECT * FROM transactions WHERE deleted_at IS NULL AND type IN ('group_payment', 'settlement_out', 'settlement_in')")
    fun observeMoney(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM shared_groups WHERE id = :id")
    suspend fun group(id: String): GroupEntity?

    @Query("SELECT * FROM group_members WHERE group_id = :groupId")
    suspend fun members(groupId: String): List<MemberEntity>

    @Query("SELECT group_id FROM group_members WHERE id = :id")
    suspend fun groupOfMember(id: String): String?

    @Query("SELECT * FROM expenses WHERE id = :id")
    suspend fun expense(id: String): ExpenseEntity?

    @Query("SELECT * FROM expenses WHERE group_id = :groupId")
    suspend fun expensesOf(groupId: String): List<ExpenseEntity>

    @Query("SELECT * FROM settlements WHERE group_id = :groupId")
    suspend fun settlementsOf(groupId: String): List<SettlementEntity>

    @Query("SELECT * FROM settlements WHERE id = :id")
    suspend fun settlement(id: String): SettlementEntity?

    @Upsert
    suspend fun saveGroup(group: GroupEntity)

    @Upsert
    suspend fun saveMembers(members: List<MemberEntity>)

    @Upsert
    suspend fun saveExpense(expense: ExpenseEntity)

    @Upsert
    suspend fun saveSettlement(settlement: SettlementEntity)

    @Query("UPDATE expenses SET deleted_at = :deletedAt, updated_at = :now WHERE id = :id")
    suspend fun setExpenseDeleted(id: String, deletedAt: Long?, now: Long)

    @Query("UPDATE settlements SET deleted_at = :deletedAt, updated_at = :now WHERE id = :id")
    suspend fun setSettlementDeleted(id: String, deletedAt: Long?, now: Long)

    /** The payment from or to the user's own account that belongs to a record. */
    @Query(
        """
        UPDATE transactions SET deleted_at = :now, updated_at = :now
        WHERE deleted_at IS NULL AND (expense_id = :recordId OR settlement_id = :recordId)
        """,
    )
    suspend fun deleteMoney(recordId: String, now: Long)

    /** Only what was deleted together with the record, not a payment that was dropped before that. */
    @Query(
        """
        UPDATE transactions SET deleted_at = NULL, updated_at = :now
        WHERE deleted_at = :deletedAt AND (expense_id = :recordId OR settlement_id = :recordId)
        """,
    )
    suspend fun restoreMoney(recordId: String, deletedAt: Long, now: Long)

    @Query(
        """
        UPDATE transactions SET deleted_at = :now, updated_at = :now
        WHERE deleted_at IS NULL AND (expense_id IN (SELECT id FROM expenses WHERE group_id = :groupId)
                                      OR settlement_id IN (SELECT id FROM settlements WHERE group_id = :groupId))
        """,
    )
    suspend fun deleteMoneyOfGroup(groupId: String, now: Long)

    /** Only if it has none yet, so a name the user chose stays. */
    @Query("UPDATE group_members SET name = :name, updated_at = :now WHERE id = :id AND name = '' AND :name <> ''")
    suspend fun nameMember(id: String, name: String, now: Long)

    @Query("UPDATE shared_groups SET deleted_at = :now, updated_at = :now WHERE id = :id")
    suspend fun deleteGroup(id: String, now: Long)

    @Query("SELECT COUNT(*) FROM expenses WHERE deleted_at IS NULL")
    suspend fun countExpenses(): Int
}

/** An entry with the time it was added, which decides the order within a day. */
internal data class TimedEntry(val entry: Entry, val createdAt: Long)

/** The user's part of group expenses and settlements, as entries for the personal lists and totals. */
internal fun GroupDao.observeEntries(): Flow<List<TimedEntry>> {
    val records = combine(observeExpenses(), observeSettlements(), observeMoney(), ::Triple)
    return combine(observeGroups(), observeMembers(), records) { groups, members, (expenses, settlements, money) ->
        val groupsById = groups.associateBy { it.id }
        val names = members.associate { it.id to it.name }
        val accounts = money.associate { (it.expenseId ?: it.settlementId) to it.accountId }
        val fromExpenses = expenses.mapNotNull { expense ->
            groupsById[expense.groupId]?.let { expenseEntry(expense, it, accounts[expense.id]) }
        }
        val fromSettlements = settlements.mapNotNull { settlement ->
            groupsById[settlement.groupId]?.let { settlementEntry(settlement, it, names, accounts[settlement.id]) }
        }
        fromExpenses + fromSettlements
    }
}

/** Null if the user has nothing to do with it, or if it cannot be read. */
private fun expenseEntry(expense: ExpenseEntity, group: GroupEntity, accountId: String?): TimedEntry? {
    val shown = expense.toExpense() ?: return null
    val share = shown.shareOf(group.myMemberId)
    val paid = shown.paidBy(group.myMemberId)
    if (share == 0L && paid == 0L) return null
    return TimedEntry(
        Entry(
            id = expense.id,
            type = EntryType.Expense,
            accountId = accountId.orEmpty(),
            amountPaise = if (share > 0) share else paid,
            categoryId = expense.categoryId,
            description = expense.title,
            date = shown.date,
            group = GroupPart(group.id, group.name, GroupPartKind.Expense, share, paid),
        ),
        expense.createdAt,
    )
}

private fun settlementEntry(
    settlement: SettlementEntity,
    group: GroupEntity,
    names: Map<String, String>,
    accountId: String?,
): TimedEntry? {
    val isPaid = settlement.fromMemberId == group.myMemberId
    if (!isPaid && settlement.toMemberId != group.myMemberId) return null
    val shown = settlement.toSettlement() ?: return null
    val other = if (isPaid) settlement.toMemberId else settlement.fromMemberId
    return TimedEntry(
        Entry(
            id = settlement.id,
            type = if (isPaid) EntryType.Expense else EntryType.Income,
            accountId = accountId.orEmpty(),
            amountPaise = settlement.amountMinor,
            description = names[other].orEmpty(),
            date = shown.date,
            group = GroupPart(group.id, group.name, if (isPaid) GroupPartKind.Paid else GroupPartKind.Received),
        ),
        settlement.createdAt,
    )
}
