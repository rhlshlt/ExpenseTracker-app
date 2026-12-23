package io.github.rhlshlt.expensetracker.data

import androidx.room.withTransaction
import io.github.rhlshlt.expensetracker.domain.Loan
import io.github.rhlshlt.expensetracker.domain.LoanReturn
import io.github.rhlshlt.expensetracker.domain.LoanSide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** Money borrowed and lent. It moves account balances, but is neither spending nor income. */
interface LoansRepository {
    /** Newest first, with everything that came back. */
    val loans: Flow<List<Loan>>

    /** Adds or changes a loan. [Loan.returns] is ignored: they are saved with [saveReturn]. */
    suspend fun saveLoan(loan: Loan)

    /** Does nothing if the loan is gone. */
    suspend fun saveReturn(loanId: String, item: LoanReturn)

    /** Deletes a loan with everything that belongs to it, or one return. [restore] brings it back. */
    suspend fun delete(id: String)
    suspend fun restore(id: String)
}

internal class RoomLoansRepository(
    private val provider: DatabaseProvider,
    private val now: () -> Long = System::currentTimeMillis,
) : LoansRepository {

    override val loans: Flow<List<Loan>> = flow {
        emitAll(provider.get().loans().observe().map { rows -> rows.toLoans().map { it.loan } })
    }.flowOn(Dispatchers.Default)

    override suspend fun saveLoan(loan: Loan) {
        val database = provider.get()
        database.withTransaction {
            val existing = database.loans().find(loan.id)
            val time = now()
            database.loans().save(
                LoanMoveEntity(
                    id = loan.id,
                    loanId = null,
                    type = if (loan.side == LoanSide.Borrowed) LoanMoveEntity.BORROWED else LoanMoveEntity.LENT,
                    person = loan.person.trim(),
                    amountMinor = loan.paise,
                    currency = existing?.currency ?: "INR",
                    accountId = loan.accountId,
                    occurredOn = loan.date.toString(),
                    dueOn = loan.dueOn?.toString(),
                    note = loan.note.trim(),
                    createdAt = existing?.createdAt ?: time,
                    updatedAt = time,
                ),
            )
        }
    }

    override suspend fun saveReturn(loanId: String, item: LoanReturn) {
        val database = provider.get()
        database.withTransaction {
            val loan = database.loans().find(loanId)?.takeIf { it.deletedAt == null && it.loanId == null } ?: return@withTransaction
            val existing = database.loans().find(item.id)
            val time = now()
            database.loans().save(
                LoanMoveEntity(
                    id = item.id,
                    loanId = loanId,
                    type = if (item.isWrittenOff) LoanMoveEntity.WRITTEN_OFF else LoanMoveEntity.RETURNED,
                    person = "",
                    amountMinor = item.paise,
                    currency = loan.currency,
                    // No money moves when a loan is closed without paying.
                    accountId = item.accountId.takeIf { !item.isWrittenOff },
                    occurredOn = item.date.toString(),
                    dueOn = null,
                    note = "",
                    createdAt = existing?.createdAt ?: time,
                    updatedAt = time,
                ),
            )
        }
    }

    // Its returns stay as they are. Without the loan they count nowhere, and they come back with it.
    override suspend fun delete(id: String) {
        val time = now()
        provider.get().loans().setDeleted(id, deletedAt = time, now = time)
    }

    override suspend fun restore(id: String) = provider.get().loans().setDeleted(id, deletedAt = null, now = now())
}
