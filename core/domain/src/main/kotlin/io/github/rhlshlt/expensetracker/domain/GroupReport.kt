package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate
import java.time.YearMonth

/** What to look for in a group's expenses. Anything left empty matches everything. */
data class GroupFilter(
    val text: String = "",
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val categoryId: String? = null,
    /** The member who added it. */
    val addedBy: String? = null,
    /** A member who paid for it. */
    val paidBy: String? = null,
    /** A member who had a share in it. */
    val partOf: String? = null,
) {
    private val words = text.lowercase().filterNot { it == ',' || it == '₹' }.split(' ').filter { it.isNotEmpty() }

    /** [names] are words that describe it as the user sees it, such as the category and the payers. */
    fun matches(expense: SharedExpense, names: List<String> = emptyList()): Boolean {
        if (from != null && expense.date < from) return false
        if (to != null && expense.date > to) return false
        if (categoryId != null && expense.categoryId != categoryId) return false
        if (addedBy != null && expense.createdBy != addedBy) return false
        if (paidBy != null && expense.paidBy(paidBy) == 0L) return false
        if (partOf != null && expense.shareOf(partOf) == 0L) return false
        if (words.isEmpty()) return true
        val haystack = (names + expense.title + amountForEditing(expense.totalPaise)).joinToString("\n").lowercase()
            .filterNot { it == ',' || it == '₹' }
        return words.all { it in haystack }
    }
}

/**
 * The totals of some of a group's expenses. What someone paid and their share are kept apart: in a
 * group that splits, they differ, and the difference is what is owed.
 */
class GroupReport(val expenses: List<SharedExpense>) {
    val totalPaise: Long = expenses.sumOf { it.totalPaise }

    val paid: Map<String, Long> = expenses.flatMap { it.paid }.groupBy { it.memberId }.mapValues { (_, all) -> all.sumOf { it.paise } }

    val shares: Map<String, Long> = expenses.flatMap { it.shares }.groupBy { it.memberId }.mapValues { (_, all) -> all.sumOf { it.paise } }

    /** Largest first. */
    val byCategory: List<Pair<String, Long>> = expenses.groupBy { it.categoryId }
        .map { (id, all) -> id to all.sumOf { it.totalPaise } }
        .sortedByDescending { it.second }

    /** How many each member added, most first. Records from before there were creators are left out. */
    val added: List<Pair<String, Int>> = expenses.mapNotNull { it.createdBy }.groupingBy { it }.eachCount()
        .toList().sortedByDescending { it.second }

    /** The [count] largest expenses, largest first. */
    fun largest(count: Int = 3): List<SharedExpense> = expenses.sortedByDescending { it.totalPaise }.take(count)

    /** Spending in each of the [count] months up to [last], oldest first, including months without any. */
    fun byMonth(last: YearMonth, count: Int = 6): List<Pair<YearMonth, Long>> {
        val totals = expenses.groupBy { YearMonth.from(it.date) }.mapValues { (_, all) -> all.sumOf { it.totalPaise } }
        return (count - 1 downTo 0).map { back -> last.minusMonths(back.toLong()).let { it to (totals[it] ?: 0) } }
    }
}

/**
 * A group's expenses as a table, oldest first. [headers] name the 6 columns: date, title, category,
 * total, paid by, shares. [name] gives a member's name, [category] a category's.
 */
fun groupCsv(
    expenses: List<SharedExpense>,
    headers: List<String>,
    name: (String) -> String,
    category: (String) -> String,
): String {
    require(headers.size == 6) { "There are 6 columns" }
    fun people(parts: List<Pair<String, Long>>) = parts.joinToString("; ") { (id, paise) -> "${name(id)} ${plainAmount(paise)}" }
    val lines = expenses.sortedBy { it.date }.map { expense ->
        listOf(
            expense.date.toString(),
            expense.title.csvText(),
            category(expense.categoryId).csvText(),
            plainAmount(expense.totalPaise),
            people(expense.paid.map { it.memberId to it.paise }).csvText(),
            people(expense.shares.map { it.memberId to it.paise }).csvText(),
        )
    }
    // Excel only recognises Hindi and other scripts if the file starts with this invisible mark.
    return "\uFEFF" + (listOf(headers.map { it.csvText() }) + lines).joinToString("") { it.joinToString(",") + "\r\n" }
}
