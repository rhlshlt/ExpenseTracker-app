package io.github.rhlshlt.expensetracker.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Entity(tableName = "accounts")
@Serializable
internal data class AccountEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** "cash", "bank", "upi" (from 0.10.1), "wallet" or "credit". */
    val type: String,
    val currency: String,
    @ColumnInfo(name = "opening_balance_minor") val openingBalanceMinor: Long,
    @ColumnInfo(name = "credit_limit_minor") val creditLimitMinor: Long? = null,
    @ColumnInfo(name = "last_digits") val lastDigits: String? = null,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "archived_at") val archivedAt: Long? = null,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
)

internal data class AccountWithBalance(
    @Embedded val account: AccountEntity,
    @ColumnInfo(name = "balance_minor") val balanceMinor: Long,
)

@Dao
internal interface AccountDao {
    /** Balances are always worked out from the entries, never stored. */
    @Query(
        """
        SELECT a.*,
               a.opening_balance_minor
               + COALESCE((SELECT SUM(CASE WHEN t.type IN ('income', 'refund', 'settlement_in')
                                           THEN t.amount_minor ELSE -t.amount_minor END)
                           FROM transactions t
                           WHERE t.account_id = a.id AND t.deleted_at IS NULL), 0)
               + COALESCE((SELECT SUM(t.amount_minor)
                           FROM transactions t
                           WHERE t.to_account_id = a.id AND t.deleted_at IS NULL), 0)
               + COALESCE((SELECT SUM(CASE WHEN m.type = 'borrowed' OR l.type = 'lent'
                                           THEN m.amount_minor ELSE -m.amount_minor END)
                           FROM loan_moves m LEFT JOIN loan_moves l ON l.id = m.loan_id
                           WHERE m.account_id = a.id AND m.deleted_at IS NULL AND m.type <> 'written_off'
                             AND (m.loan_id IS NULL OR (l.loan_id IS NULL AND l.id IS NOT NULL AND l.deleted_at IS NULL))), 0)
               AS balance_minor
        FROM accounts a
        WHERE a.deleted_at IS NULL
        ORDER BY a.sort_order, a.name
        """,
    )
    fun observeWithBalances(): Flow<List<AccountWithBalance>>

    @Query("SELECT id FROM accounts WHERE deleted_at IS NULL AND archived_at IS NULL ORDER BY sort_order, name LIMIT 1")
    suspend fun firstActive(): String?

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun find(id: String): AccountEntity?

    /** Includes deleted accounts, so a starter account is only ever added to a new database. */
    @Query("SELECT COUNT(*) FROM accounts")
    suspend fun countIncludingDeleted(): Int

    @Query("SELECT COALESCE(MAX(sort_order) + 1, 0) FROM accounts")
    suspend fun nextSortOrder(): Int

    @Upsert
    suspend fun save(account: AccountEntity)
}
