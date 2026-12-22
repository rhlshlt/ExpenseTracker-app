package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate
import java.time.YearMonth

/** The most the user wants to spend in a month. [categoryId] is null for the whole month. */
data class Budget(val categoryId: String?, val amountPaise: Long)

enum class BudgetLevel {
    Fine,

    /** 80% or more is used. */
    Close,
    Over,
}

data class BudgetProgress(val budget: Budget, val spentPaise: Long) {
    /** Negative when the budget is exceeded. */
    val leftPaise: Long get() = budget.amountPaise - spentPaise

    /** From 0 to 1, for drawing a bar. */
    val fraction: Float get() = (spentPaise.toDouble() / budget.amountPaise).coerceIn(0.0, 1.0).toFloat()

    val level: BudgetLevel
        get() = when {
            spentPaise > budget.amountPaise -> BudgetLevel.Over
            spentPaise >= budget.amountPaise * 0.8 -> BudgetLevel.Close
            else -> BudgetLevel.Fine
        }

    /**
     * About how much can still be spent each day, counting [today], until its month ends. Rounded
     * down. Null when nothing is left, or on the last day, when it is simply what is left.
     */
    fun perDayPaise(today: LocalDate): Long? {
        val days = today.lengthOfMonth() - today.dayOfMonth + 1
        if (days == 1) return null
        val perDay = leftPaise / days
        val step = if (perDay >= 100_00) 10_00 else 1_00
        return (perDay / step * step).takeIf { it > 0 }
    }
}

/** Compares each budget with what was spent in [month]. */
fun List<Budget>.progress(entries: List<Entry>, month: YearMonth): List<BudgetProgress> {
    val spent = entries.filter { YearMonth.from(it.date) == month }
    val byCategory = spent.groupBy { it.categoryId }.mapValues { (_, items) -> items.sumOf { it.spendingPaise } }
    return map { budget ->
        val total = if (budget.categoryId == null) spent.sumOf { it.spendingPaise } else byCategory[budget.categoryId] ?: 0
        BudgetProgress(budget, total)
    }
}
