package io.github.rhlshlt.expensetracker.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Entity(tableName = "recurring_rules", indices = [Index("next_due_on", name = "idx_recurring_due")])
@Serializable
internal data class RecurringRuleEntity(
    @PrimaryKey val id: String,
    val type: String,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "to_account_id") val toAccountId: String?,
    @ColumnInfo(name = "category_id") val categoryId: String?,
    val title: String,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    /** "daily", "weekly", "monthly" or "yearly". */
    val frequency: String,
    @ColumnInfo(name = "interval_count") val intervalCount: Int,
    @ColumnInfo(name = "anchor_on") val anchorOn: String,
    @ColumnInfo(name = "next_due_on") val nextDueOn: String,
    @ColumnInfo(name = "ends_on") val endsOn: String?,
    @ColumnInfo(name = "add_automatically") val addAutomatically: Boolean,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
)

@Entity(tableName = "budgets", indices = [Index("month", name = "idx_budgets_month")])
@Serializable
internal data class BudgetEntity(
    /** Calculated from the month and category, so two phones cannot create the same budget twice. */
    @PrimaryKey val id: String,
    /** "YYYY-MM". The budget stays in force until a later month has its own. */
    val month: String,
    /** Null for the whole month's spending. */
    @ColumnInfo(name = "category_id") val categoryId: String?,
    /** Zero means the budget was removed from this month on. */
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Dao
internal interface PlanningDao {
    @Query("SELECT * FROM recurring_rules WHERE deleted_at IS NULL ORDER BY next_due_on, title")
    fun observeRules(): Flow<List<RecurringRuleEntity>>

    @Query("SELECT * FROM recurring_rules WHERE id = :id AND deleted_at IS NULL")
    suspend fun findRule(id: String): RecurringRuleEntity?

    @Query("SELECT * FROM recurring_rules WHERE deleted_at IS NULL AND next_due_on <= :today ORDER BY next_due_on")
    suspend fun dueRules(today: String): List<RecurringRuleEntity>

    @Upsert
    suspend fun saveRule(rule: RecurringRuleEntity)

    /** For each category, the budget from the latest month that has one. */
    @Query(
        """
        SELECT * FROM budgets AS b
        WHERE b.amount_minor > 0
          AND b.month = (SELECT MAX(o.month) FROM budgets o
                         WHERE o.category_id IS b.category_id AND o.month <= :month)
        ORDER BY b.category_id
        """,
    )
    fun observeBudgets(month: String): Flow<List<BudgetEntity>>

    @Upsert
    suspend fun saveBudget(budget: BudgetEntity)
}
