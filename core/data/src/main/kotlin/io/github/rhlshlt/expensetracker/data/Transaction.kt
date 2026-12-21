package io.github.rhlshlt.expensetracker.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/**
 * Money entering or leaving the user's own accounts.
 *
 * References to other tables are not enforced on purpose; see docs/04-database.md.
 */
@Entity(
    tableName = "transactions",
    indices = [
        Index("occurred_on", name = "idx_transactions_date"),
        Index("account_id", "occurred_on", name = "idx_transactions_account"),
        Index("to_account_id", name = "idx_transactions_to_account"),
        Index("category_id", "occurred_on", name = "idx_transactions_category"),
        Index("expense_id", name = "idx_transactions_expense"),
        Index("source_hash", name = "idx_transactions_source_hash"),
    ],
)
@Serializable
internal data class TransactionEntity(
    @PrimaryKey val id: String,
    val type: String,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "to_account_id") val toAccountId: String?,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val currency: String,
    @ColumnInfo(name = "category_id") val categoryId: String?,
    val merchant: String?,
    val note: String? = null,
    /** Local date, "YYYY-MM-DD". */
    @ColumnInfo(name = "occurred_on") val occurredOn: String,
    val source: String,
    @ColumnInfo(name = "source_hash") val sourceHash: String? = null,
    @ColumnInfo(name = "recurring_rule_id") val recurringRuleId: String? = null,
    @ColumnInfo(name = "expense_id") val expenseId: String? = null,
    @ColumnInfo(name = "settlement_id") val settlementId: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
)

/** False for the payments that belong to a group. */
internal val TransactionEntity.isOwnEntry: Boolean get() = expenseId == null && settlementId == null

@Dao
internal interface TransactionDao {
    @Transaction
    @Query(
        """
        SELECT * FROM transactions
        WHERE deleted_at IS NULL AND type IN ('expense', 'income', 'refund', 'transfer')
        ORDER BY occurred_on DESC, created_at DESC
        """,
    )
    fun observePersonal(): Flow<List<TransactionWithTags>>

    @Transaction
    @Query(
        """
        SELECT * FROM transactions
        WHERE deleted_at IS NOT NULL AND type IN ('expense', 'income', 'refund', 'transfer')
        ORDER BY deleted_at DESC
        """,
    )
    fun observeDeleted(): Flow<List<TransactionWithTags>>

    @Query("DELETE FROM transactions WHERE deleted_at < :before")
    suspend fun purgeDeleted(before: Long)

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun find(id: String): TransactionEntity?

    @Query("SELECT EXISTS (SELECT 1 FROM transactions WHERE account_id = :accountId OR to_account_id = :accountId)")
    suspend fun existsForAccount(accountId: String): Boolean

    @Query("UPDATE transactions SET deleted_at = :deletedAt, updated_at = :now WHERE id = :id")
    suspend fun setDeleted(id: String, deletedAt: Long?, now: Long)

    @Upsert
    suspend fun save(transaction: TransactionEntity)
}
