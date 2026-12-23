package io.github.rhlshlt.expensetracker.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/**
 * What the server is known to have for each record.
 *
 * A record has to be uploaded when its own updated_at differs from [syncedAt]. That needs no list
 * of pending changes that could get lost or out of step: the data itself says what is missing.
 */
@Entity(tableName = "sync_records")
internal data class SyncRecordEntity(
    @PrimaryKey @ColumnInfo(name = "record_id") val recordId: String,
    val type: String,
    val rev: Int,
    @ColumnInfo(name = "synced_at") val syncedAt: Long,
    /** Removed for good everywhere. Only the fact that it existed is kept. */
    val gone: Boolean = false,
)

/**
 * A cloud space that this phone keeps in step with: the user's own data, or one group. A group the
 * user left, or was removed from, stays as [LEFT], so it is kept as it was and never created again.
 */
@Entity(tableName = "sync_spaces")
internal data class SyncSpaceEntity(
    /** For a group, the same as the ID of the group. */
    @PrimaryKey @ColumnInfo(name = "space_id") val spaceId: String,
    /** "personal", "group" or "left". */
    val kind: String,
    @ColumnInfo(name = "user_id") val userId: String,
    /**
     * Every key the space ever had, oldest first, [KEY_SIZE] bytes each. A group gets a new key when
     * someone leaves; records saved before stay locked with the key of their time.
     */
    @ColumnInfo(name = "key_bytes") val keyBytes: ByteArray,
    /** Everything up to this number has been fetched. */
    @ColumnInfo(name = "pulled_seq") val pulledSeq: Long = 0,
    @ColumnInfo(name = "last_synced_at") val lastSyncedAt: Long? = null,
    /** [ADMIN] or [MEMBER] in a group, as the server last said. Only decides what the app offers. */
    val role: String = MEMBER,
    /** An admin's phone has given owners to the records saved before there were owners. */
    @ColumnInfo(name = "owners_filled") val ownersFilled: Boolean = false,
) {
    val isPersonal: Boolean get() = kind == PERSONAL
    val isLeft: Boolean get() = kind == LEFT

    /** The number of the newest key, which locks everything saved now. */
    val keyVersion: Int get() = keyBytes.size / KEY_SIZE

    /** Null for a key this phone does not have. */
    fun key(version: Int): ByteArray? =
        if (version in 1..keyVersion) keyBytes.copyOfRange((version - 1) * KEY_SIZE, version * KEY_SIZE) else null

    companion object {
        const val PERSONAL = "personal"
        const val GROUP = "group"
        const val LEFT = "left"
        const val KEY_SIZE = 32
        const val ADMIN = "admin"
        const val MEMBER = "member"
    }
}

/** A group's place on the server, as far as screens need it. */
internal data class GroupSpace(
    @ColumnInfo(name = "space_id") val spaceId: String,
    val kind: String,
    val role: String,
)

/**
 * One record as it travels, before it is locked. Exactly one of the parts is set.
 *
 * Other versions of the app read this, so fields may be added but never renamed or reused. Raise
 * [FORMAT] if an older app would lose something by saving the record again.
 */
@Serializable
internal data class SyncDocument(
    val v: Int = 1,
    val account: AccountEntity? = null,
    val category: CategoryEntity? = null,
    val transaction: TransactionEntity? = null,
    val tags: List<String> = emptyList(),
    val rule: RecurringRuleEntity? = null,
    val budget: BudgetEntity? = null,
    val gone: Boolean = false,
    val group: GroupEntity? = null,
    val member: MemberEntity? = null,
    val expense: ExpenseEntity? = null,
    val settlement: SettlementEntity? = null,
    val activity: ActivityEntity? = null,
    val loan: LoanMoveEntity? = null,
) {
    val type: String
        get() = when {
            account != null -> ACCOUNT
            category != null -> CATEGORY
            rule != null -> RULE
            budget != null -> BUDGET
            group != null -> GROUP
            member != null -> MEMBER
            expense != null -> EXPENSE
            settlement != null -> SETTLEMENT
            activity != null -> ACTIVITY
            loan != null -> LOAN
            else -> TRANSACTION
        }

    val updatedAt: Long
        get() = account?.updatedAt ?: category?.updatedAt ?: transaction?.updatedAt ?: rule?.updatedAt
            ?: budget?.updatedAt ?: group?.updatedAt ?: member?.updatedAt ?: expense?.updatedAt ?: settlement?.updatedAt
            ?: activity?.at ?: loan?.updatedAt ?: 0

    val id: String?
        get() = account?.id ?: category?.id ?: transaction?.id ?: rule?.id ?: budget?.id ?: group?.id ?: member?.id
            ?: expense?.id ?: settlement?.id ?: activity?.id ?: loan?.id

    /** The same, whoever saved it and whenever. */
    fun hasSameContent(other: SyncDocument) = withoutTimes() == other.withoutTimes()

    private fun withoutTimes() = copy(
        v = 0,
        transaction = transaction?.copy(createdAt = 0, updatedAt = 0),
        expense = expense?.copy(createdAt = 0, updatedAt = 0),
        settlement = settlement?.copy(createdAt = 0, updatedAt = 0),
        loan = loan?.copy(createdAt = 0, updatedAt = 0),
    )

    companion object {
        /** The newest format this app understands. */
        const val FORMAT = 5
        const val ACCOUNT = "account"
        const val CATEGORY = "category"
        const val TRANSACTION = "transaction"
        const val RULE = "rule"
        const val BUDGET = "budget"
        const val GROUP = "group"
        const val MEMBER = "member"
        const val EXPENSE = "expense"
        const val SETTLEMENT = "settlement"
        const val ACTIVITY = "activity"
        const val LOAN = "loan"

        // Apps from before groups would misunderstand these, so they have to be updated first.
        // Older apps would turn a group that only records spending back into one that splits.
        fun of(group: GroupEntity) = SyncDocument(v = if (group.mode == GroupEntity.SPLIT) 2 else 3, group = group)
        // Apps before 0.10.1 do not know UPI accounts.
        fun of(account: AccountEntity) = SyncDocument(v = if (account.type == "upi") 4 else 1, account = account)
        // Apps before 0.11.0 do not know loans, and would show wrong balances.
        fun of(loan: LoanMoveEntity) = SyncDocument(v = 5, loan = loan)
        fun of(member: MemberEntity) = SyncDocument(v = 2, member = member)
        fun of(expense: ExpenseEntity) = SyncDocument(v = 2, expense = expense)
        fun of(settlement: SettlementEntity) = SyncDocument(v = 2, settlement = settlement)
        fun of(activity: ActivityEntity) = SyncDocument(v = 2, activity = activity)
        fun of(row: TransactionWithTags) =
            SyncDocument(transaction = row.transaction, tags = row.tags.map { it.name }.sorted())
    }
}

@Dao
internal interface SyncDao {
    @Query("SELECT * FROM sync_spaces ORDER BY kind = 'personal' DESC, space_id")
    suspend fun spaces(): List<SyncSpaceEntity>

    @Query("SELECT * FROM sync_spaces WHERE kind = 'personal'")
    fun observePersonalSpace(): Flow<SyncSpaceEntity?>

    @Upsert
    suspend fun saveSpace(space: SyncSpaceEntity)

    @Query("UPDATE sync_spaces SET key_bytes = :keys WHERE space_id = :spaceId")
    suspend fun setKeys(spaceId: String, keys: ByteArray)

    @Query("UPDATE sync_spaces SET kind = 'left' WHERE space_id = :spaceId")
    suspend fun markLeft(spaceId: String)

    @Query("UPDATE sync_spaces SET role = :role WHERE space_id = :spaceId")
    suspend fun setRole(spaceId: String, role: String)

    @Query("UPDATE sync_spaces SET owners_filled = 1 WHERE space_id = :spaceId")
    suspend fun setOwnersFilled(spaceId: String)

    /** Which groups are shared, left, or where the user is an admin. */
    @Query("SELECT space_id, kind, role FROM sync_spaces WHERE kind <> 'personal'")
    fun observeGroupSpaces(): Flow<List<GroupSpace>>

    @Query("SELECT space_id FROM sync_spaces WHERE kind = 'left'")
    fun observeLeftGroups(): Flow<List<String>>

    @Query("UPDATE sync_spaces SET pulled_seq = :seq WHERE space_id = :spaceId")
    suspend fun setPulled(spaceId: String, seq: Long)

    @Query("UPDATE sync_spaces SET last_synced_at = :time WHERE space_id = :spaceId")
    suspend fun setLastSynced(spaceId: String, time: Long)

    @Query("SELECT * FROM sync_records WHERE record_id = :id")
    suspend fun record(id: String): SyncRecordEntity?

    @Upsert
    suspend fun saveRecord(record: SyncRecordEntity)

    @Query("DELETE FROM sync_records")
    suspend fun clearRecords()

    /** Groups the user left stay marked, so that they are never shared again as if they were new. */
    @Query("DELETE FROM sync_spaces WHERE kind <> 'left'")
    suspend fun clearSpaces()

    @Transaction
    suspend fun clear() {
        clearRecords()
        clearSpaces()
    }

    @Query(
        "SELECT a.* FROM accounts a LEFT JOIN sync_records s ON s.record_id = a.id " +
            "WHERE s.record_id IS NULL OR s.synced_at <> a.updated_at LIMIT :limit",
    )
    suspend fun changedAccounts(limit: Int): List<AccountEntity>

    /** Built-in categories are the same on every phone and are never uploaded. */
    @Query(
        "SELECT c.* FROM categories c LEFT JOIN sync_records s ON s.record_id = c.id " +
            "WHERE c.is_system = 0 AND (s.record_id IS NULL OR s.synced_at <> c.updated_at) LIMIT :limit",
    )
    suspend fun changedCategories(limit: Int): List<CategoryEntity>

    @Transaction
    @Query(
        "SELECT t.* FROM transactions t LEFT JOIN sync_records s ON s.record_id = t.id " +
            "WHERE s.record_id IS NULL OR s.synced_at <> t.updated_at LIMIT :limit",
    )
    suspend fun changedTransactions(limit: Int): List<TransactionWithTags>

    @Query(
        "SELECT r.* FROM recurring_rules r LEFT JOIN sync_records s ON s.record_id = r.id " +
            "WHERE s.record_id IS NULL OR s.synced_at <> r.updated_at LIMIT :limit",
    )
    suspend fun changedRules(limit: Int): List<RecurringRuleEntity>

    @Query(
        "SELECT b.* FROM budgets b LEFT JOIN sync_records s ON s.record_id = b.id " +
            "WHERE s.record_id IS NULL OR s.synced_at <> b.updated_at LIMIT :limit",
    )
    suspend fun changedBudgets(limit: Int): List<BudgetEntity>

    @Query(
        "SELECT m.* FROM loan_moves m LEFT JOIN sync_records s ON s.record_id = m.id " +
            "WHERE s.record_id IS NULL OR s.synced_at <> m.updated_at LIMIT :limit",
    )
    suspend fun changedLoans(limit: Int): List<LoanMoveEntity>

    /** Entries deleted more than 30 days ago, whose content must now disappear from the server too. */
    @Query(
        "SELECT s.* FROM sync_records s LEFT JOIN transactions t ON t.id = s.record_id " +
            "WHERE s.type = 'transaction' AND s.gone = 0 AND t.id IS NULL LIMIT :limit",
    )
    suspend fun purgedTransactions(limit: Int): List<SyncRecordEntity>

    @Query(
        "SELECT s.* FROM sync_records s LEFT JOIN activities a ON a.id = s.record_id " +
            "WHERE s.type = 'activity' AND s.gone = 0 AND a.id IS NULL LIMIT :limit",
    )
    suspend fun purgedActivities(limit: Int): List<SyncRecordEntity>

    /** Groups that only exist on this phone so far. */
    @Query("SELECT id FROM shared_groups WHERE deleted_at IS NULL AND id NOT IN (SELECT space_id FROM sync_spaces)")
    suspend fun newGroups(): List<String>

    @Query(
        "SELECT g.* FROM shared_groups g LEFT JOIN sync_records s ON s.record_id = g.id " +
            "WHERE g.id = :groupId AND (s.record_id IS NULL OR s.synced_at <> g.updated_at)",
    )
    suspend fun changedGroup(groupId: String): List<GroupEntity>

    @Query(
        "SELECT m.* FROM group_members m LEFT JOIN sync_records s ON s.record_id = m.id " +
            "WHERE m.group_id = :groupId AND (s.record_id IS NULL OR s.synced_at <> m.updated_at) LIMIT :limit",
    )
    suspend fun changedMembers(groupId: String, limit: Int): List<MemberEntity>

    @Query(
        "SELECT e.* FROM expenses e LEFT JOIN sync_records s ON s.record_id = e.id " +
            "WHERE e.group_id = :groupId AND (s.record_id IS NULL OR s.synced_at <> e.updated_at) LIMIT :limit",
    )
    suspend fun changedExpenses(groupId: String, limit: Int): List<ExpenseEntity>

    @Query(
        "SELECT p.* FROM settlements p LEFT JOIN sync_records s ON s.record_id = p.id " +
            "WHERE p.group_id = :groupId AND (s.record_id IS NULL OR s.synced_at <> p.updated_at) LIMIT :limit",
    )
    suspend fun changedSettlements(groupId: String, limit: Int): List<SettlementEntity>

    /** Empty [groupId] for the history of personal entries. History is only ever added to. */
    @Query(
        "SELECT a.* FROM activities a LEFT JOIN sync_records s ON s.record_id = a.id " +
            "WHERE a.group_id = :groupId AND s.record_id IS NULL LIMIT :limit",
    )
    suspend fun newActivities(groupId: String, limit: Int): List<ActivityEntity>

    @Transaction
    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun transaction(id: String): TransactionWithTags?

    @Query("SELECT updated_at FROM shared_groups WHERE id = :id")
    suspend fun groupUpdatedAt(id: String): Long?

    @Query("SELECT updated_at FROM group_members WHERE id = :id")
    suspend fun memberUpdatedAt(id: String): Long?

    /**
     * So that the user's other phones know which member they are, and the others have their public
     * key. Someone who came back is active again.
     */
    @Query(
        "UPDATE group_members SET user_id = :userId, public_key = :publicKey, status = 'active', updated_at = :now " +
            "WHERE id = (SELECT my_member_id FROM shared_groups WHERE id = :groupId) " +
            "AND (user_id IS NULL OR user_id <> :userId OR status <> 'active' OR public_key IS NULL OR public_key <> :publicKey)",
    )
    suspend fun claimMember(groupId: String, userId: String, publicKey: String, now: Long)

    /** People whose account is no longer in the group: they stay in its history, as someone who left. */
    @Query(
        "UPDATE group_members SET user_id = NULL, status = 'removed', updated_at = :now " +
            "WHERE group_id = :groupId AND user_id IS NOT NULL AND user_id NOT IN (:userIds)",
    )
    suspend fun unlinkMembers(groupId: String, userIds: List<String>, now: Long)

    @Query("SELECT id FROM group_members WHERE group_id = :groupId AND user_id = :userId AND deleted_at IS NULL LIMIT 1")
    suspend fun memberOf(groupId: String, userId: String): String?

    @Query("UPDATE shared_groups SET my_member_id = :memberId WHERE id = :groupId AND my_member_id <> :memberId")
    suspend fun setMyMember(groupId: String, memberId: String)

    @Query("SELECT updated_at FROM accounts WHERE id = :id")
    suspend fun accountUpdatedAt(id: String): Long?

    @Query("SELECT updated_at FROM categories WHERE id = :id")
    suspend fun categoryUpdatedAt(id: String): Long?

    @Query("SELECT updated_at FROM transactions WHERE id = :id")
    suspend fun transactionUpdatedAt(id: String): Long?

    @Query("SELECT updated_at FROM recurring_rules WHERE id = :id")
    suspend fun ruleUpdatedAt(id: String): Long?

    @Query("SELECT updated_at FROM budgets WHERE id = :id")
    suspend fun budgetUpdatedAt(id: String): Long?

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun removeTransaction(id: String)
}
