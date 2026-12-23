package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate

enum class LoanSide {
    /** The user got money and owes it. */
    Borrowed,

    /** The user gave money and gets it back. */
    Lent,
}

/** A part, or all, that came back. */
data class LoanReturn(
    val id: String,
    val paise: Long,
    val date: LocalDate,
    /** Null if it should not change any balance. */
    val accountId: String? = null,
    /** Closed without paying: no money moved, but nothing is owed any more. */
    val isWrittenOff: Boolean = false,
)

/** Money between the user and one person. Private: the other person sees nothing of it. */
data class Loan(
    val id: String,
    val side: LoanSide,
    val person: String,
    val paise: Long,
    val date: LocalDate,
    /** Null if it should not change any balance. */
    val accountId: String? = null,
    /** Null if there is no fixed time. */
    val dueOn: LocalDate? = null,
    val note: String = "",
    /** Oldest first. */
    val returns: List<LoanReturn> = emptyList(),
) {
    init {
        require(paise > 0) { "An amount must be more than zero" }
    }

    val returnedPaise: Long get() = returns.filter { !it.isWrittenOff }.sumOf { it.paise }

    /** Never below zero, even if two phones recorded the same return. */
    val leftPaise: Long get() = (paise - returns.sumOf { it.paise }).coerceAtLeast(0)
    val isOpen: Boolean get() = leftPaise > 0
    val isWrittenOff: Boolean get() = returns.any { it.isWrittenOff }

    fun isOverdue(today: LocalDate): Boolean = isOpen && dueOn != null && dueOn < today

    /** What the return called [returnId] may be at most. Null for a new one. */
    fun mostFor(returnId: String?): Long =
        (paise - returns.filter { it.id != returnId }.sumOf { it.paise }).coerceAtLeast(0)
}

/** What is still open with everyone together. */
data class LoanTotals(val owePaise: Long, val getPaise: Long, val next: Loan?) {
    val isEmpty: Boolean get() = owePaise == 0L && getPaise == 0L
}

fun List<Loan>.totals(): LoanTotals {
    val (borrowed, lent) = filter { it.isOpen }.partition { it.side == LoanSide.Borrowed }
    return LoanTotals(
        owePaise = borrowed.sumOf { it.leftPaise },
        getPaise = lent.sumOf { it.leftPaise },
        next = (borrowed + lent).filter { it.dueOn != null }.minByOrNull { checkNotNull(it.dueOn) },
    )
}

/** First what has a date, soonest first, then the newest without one. */
fun List<Loan>.byDueDate(): List<Loan> =
    sortedWith(compareBy<Loan, LocalDate?>(nullsLast()) { it.dueOn }.thenByDescending { it.date })

/** 1 on the day a loan is due, 2 from three days later, 0 when there is nothing to remind of. */
fun Loan.reminderStage(today: LocalDate): Int = when {
    !isOpen || dueOn == null || today < dueOn -> 0
    today < dueOn.plusDays(DAYS_UNTIL_SECOND) -> 1
    else -> 2
}

private const val DAYS_UNTIL_SECOND = 3L

enum class LoanPartKind {
    Borrowed,
    Lent,

    /** The user paid back. */
    Repaid,

    /** The other person paid back. */
    Received,

    /** The other person never paid back: money the user lost, so it counts as spending. */
    Lost,

    /** The user did not have to pay back: money the user kept, so it counts as income. */
    Kept,
    ;

    val counts: Boolean get() = this == Lost || this == Kept
}

/** Says that an entry belongs to a loan, which is where it is changed. */
data class LoanPart(val loanId: String, val kind: LoanPartKind)

/** How a loan and its returns show up among the entries, each with its ID in the lists. */
fun Loan.entries(): List<Entry> {
    val isBorrowed = side == LoanSide.Borrowed
    fun entry(id: String, kind: LoanPartKind, paise: Long, date: LocalDate, accountId: String?): Entry {
        val isIncoming = kind == LoanPartKind.Borrowed || kind == LoanPartKind.Received || kind == LoanPartKind.Kept
        val type = if (isIncoming) EntryType.Income else EntryType.Expense
        return Entry(
            id = id,
            type = type,
            accountId = accountId.orEmpty(),
            amountPaise = paise,
            categoryId = if (kind.counts) fallbackCategoryId(type) else null,
            description = person,
            date = date,
            loan = LoanPart(this.id, kind),
        )
    }
    return listOf(entry(id, if (isBorrowed) LoanPartKind.Borrowed else LoanPartKind.Lent, paise, date, accountId)) +
        returns.map {
            val kind = when {
                it.isWrittenOff -> if (isBorrowed) LoanPartKind.Kept else LoanPartKind.Lost
                isBorrowed -> LoanPartKind.Repaid
                else -> LoanPartKind.Received
            }
            entry(it.id, kind, it.paise, it.date, it.accountId)
        }
}
