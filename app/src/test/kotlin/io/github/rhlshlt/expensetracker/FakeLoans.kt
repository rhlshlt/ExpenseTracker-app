package io.github.rhlshlt.expensetracker

import io.github.rhlshlt.expensetracker.data.LoansRepository
import io.github.rhlshlt.expensetracker.domain.Loan
import io.github.rhlshlt.expensetracker.domain.LoanReturn
import io.github.rhlshlt.expensetracker.domain.LoanSide
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

class FakeLoans : LoansRepository {
    private val saved = MutableStateFlow(emptyList<Loan>())
    private val deletedIds = MutableStateFlow(emptySet<String>())

    override val loans = combine(saved, deletedIds) { all, deleted ->
        all.filter { it.id !in deleted }.map { loan -> loan.copy(returns = loan.returns.filter { it.id !in deleted }) }
    }

    override suspend fun saveLoan(loan: Loan) {
        val returns = saved.value.find { it.id == loan.id }?.returns.orEmpty()
        saved.value = listOf(loan.copy(returns = returns)) + saved.value.filter { it.id != loan.id }
    }

    override suspend fun saveReturn(loanId: String, item: LoanReturn) {
        saved.value = saved.value.map { loan ->
            if (loan.id == loanId) loan.copy(returns = loan.returns.filter { it.id != item.id } + item) else loan
        }
    }

    override suspend fun delete(id: String) {
        deletedIds.value += id
    }

    override suspend fun restore(id: String) {
        deletedIds.value -= id
    }

    suspend fun addExamples(today: LocalDate = LocalDate.now()) {
        saveLoan(Loan("sam", LoanSide.Borrowed, "Sam", 3_000_00, today.minusDays(3), "cash", today.plusMonths(1), "For the bike"))
        saveReturn("sam", LoanReturn("part", 1_000_00, today, "cash"))
        saveLoan(Loan("ram", LoanSide.Lent, "Ram", 2_000_00, today.minusDays(9), "bank"))
        saveLoan(Loan("tara", LoanSide.Lent, "Tara", 750_00, today.minusDays(40), null, today.minusDays(5)))
        saveLoan(Loan("old", LoanSide.Borrowed, "Uma", 500_00, today.minusDays(60), "cash"))
        saveReturn("old", LoanReturn("all", 500_00, today.minusDays(50), "cash"))
    }
}
