package io.github.rhlshlt.expensetracker.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import io.github.rhlshlt.expensetracker.domain.Loan
import io.github.rhlshlt.expensetracker.domain.LoanReturn
import io.github.rhlshlt.expensetracker.domain.LoanSide
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/**
 * Money borrowed or lent, and each time some of it came back. Returns are rows of their own, so two
 * phones can record one each without either getting lost.
 *
 * Which way the money of a return went follows from its loan, so the two cannot disagree.
 */
@Entity(
    tableName = "loan_moves",
    indices = [Index("loan_id", name = "idx_loan_moves_loan"), Index("account_id", name = "idx_loan_moves_account")],
)
@Serializable
internal data class LoanMoveEntity(
    @PrimaryKey val id: String,
    /** Null for the loan itself. Otherwise the loan that this belongs to. */
    @ColumnInfo(name = "loan_id") val loanId: String?,
    /** [BORROWED] or [LENT] for a loan, [RETURNED] or [WRITTEN_OFF] for what came after. */
    val type: String,
    /** Only for a loan. */
    val person: String,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val currency: String,
    /** Null if no balance changes. */
    @ColumnInfo(name = "account_id") val accountId: String?,
    /** Local date, "YYYY-MM-DD". */
    @ColumnInfo(name = "occurred_on") val occurredOn: String,
    /** Only for a loan. Null if there is no fixed time. */
    @ColumnInfo(name = "due_on") val dueOn: String?,
    val note: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
) {
    companion object {
        const val BORROWED = "borrowed"
        const val LENT = "lent"
        const val RETURNED = "returned"

        /** Closed without paying. */
        const val WRITTEN_OFF = "written_off"
    }
}

@Dao
internal interface LoanDao {
    /** What belongs to a deleted loan is left out where the two are put together. */
    @Query("SELECT * FROM loan_moves WHERE deleted_at IS NULL ORDER BY occurred_on, created_at")
    fun observe(): Flow<List<LoanMoveEntity>>

    @Query("SELECT * FROM loan_moves WHERE id = :id")
    suspend fun find(id: String): LoanMoveEntity?

    @Upsert
    suspend fun save(move: LoanMoveEntity)

    @Query("UPDATE loan_moves SET deleted_at = :deletedAt, updated_at = :now WHERE id = :id")
    suspend fun setDeleted(id: String, deletedAt: Long?, now: Long)

    @Query("SELECT EXISTS (SELECT 1 FROM loan_moves WHERE account_id = :accountId)")
    suspend fun existsForAccount(accountId: String): Boolean

    @Query("SELECT COUNT(*) FROM loan_moves WHERE deleted_at IS NULL")
    suspend fun count(): Int
}

/** A loan with the time it was added, and the times of its returns, which decide the order within a day. */
internal class TimedLoan(val loan: Loan, val createdAt: Map<String, Long>)

/** Newest first. Anything that cannot be read is left out. */
internal fun List<LoanMoveEntity>.toLoans(): List<TimedLoan> {
    val returns = filter { it.loanId != null }.groupBy { it.loanId }
    return filter { it.loanId == null }.mapNotNull { row ->
        val own = returns[row.id].orEmpty()
        val loan = row.toLoan(own.mapNotNull { it.toReturn() }) ?: return@mapNotNull null
        TimedLoan(loan, (own + row).associate { it.id to it.createdAt })
    }.sortedWith(compareByDescending<TimedLoan> { it.loan.date }.thenByDescending { it.createdAt[it.loan.id] })
}

internal fun LoanMoveEntity.toLoan(returns: List<LoanReturn> = emptyList()): Loan? = readable {
    require(loanId == null && amountMinor in 1..MAX_PAISE)
    Loan(
        id = id,
        side = when (type) {
            LoanMoveEntity.BORROWED -> LoanSide.Borrowed
            LoanMoveEntity.LENT -> LoanSide.Lent
            else -> throw IllegalArgumentException("Not a loan")
        },
        person = person,
        paise = amountMinor,
        date = savedDate(occurredOn),
        accountId = accountId,
        dueOn = dueOn?.let(::savedDate),
        note = note,
        returns = returns,
    )
}

internal fun LoanMoveEntity.toReturn(): LoanReturn? = readable {
    require(loanId != null && amountMinor in 1..MAX_PAISE)
    require(type == LoanMoveEntity.RETURNED || type == LoanMoveEntity.WRITTEN_OFF)
    LoanReturn(id, amountMinor, savedDate(occurredOn), accountId, isWrittenOff = type == LoanMoveEntity.WRITTEN_OFF)
}
