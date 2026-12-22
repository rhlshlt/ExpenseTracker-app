package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate

/** An entry with names instead of IDs, already in the user's language. */
data class ExportRow(
    val entry: Entry,
    val type: String,
    val category: String,
    val account: String,
    val toAccount: String = "",
)

enum class ExportPeriod {
    ThisMonth,
    LastMonth,
    ThisYear,
    Everything,
    ;

    fun includes(date: LocalDate, today: LocalDate): Boolean {
        val month = today.withDayOfMonth(1)
        return when (this) {
            ThisMonth -> date >= month && date < month.plusMonths(1)
            LastMonth -> date >= month.minusMonths(1) && date < month
            ThisYear -> date.year == today.year
            Everything -> true
        }
    }
}

/**
 * A table that Excel, Google Sheets and others can open. Oldest entry first.
 *
 * [headers] are the names of the 8 columns: date, type, amount, category, account, to account,
 * description, tags.
 */
fun exportCsv(rows: List<ExportRow>, headers: List<String>): String {
    require(headers.size == 8) { "There are 8 columns" }
    val lines = rows.sortedBy { it.entry.date }.map { row ->
        listOf(
            row.entry.date.toString(),
            row.type.csvText(),
            plainAmount(row.entry.amountPaise),
            row.category.csvText(),
            row.account.csvText(),
            row.toAccount.csvText(),
            row.entry.description.csvText(),
            row.entry.tags.joinToString(" ") { "#$it" }.csvText(),
        )
    }
    // Excel only recognises Hindi and other scripts if the file starts with this invisible mark.
    return "﻿" + (listOf(headers.map { it.csvText() }) + lines).joinToString("") { it.joinToString(",") + "\r\n" }
}

/** Without ₹ or commas, so that a spreadsheet can add it up. */
internal fun plainAmount(paise: Long) = "${paise / 100}.${(paise % 100).toString().padStart(2, '0')}"

internal fun String.csvText(): String {
    // A spreadsheet would run text that starts like this as a formula.
    val safe = if (firstOrNull() in listOf('=', '+', '-', '@', '\t', '\r')) "'$this" else this
    return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"${safe.replace("\"", "\"\"")}\"" else safe
}
