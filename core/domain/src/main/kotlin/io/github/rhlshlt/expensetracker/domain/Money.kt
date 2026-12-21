package io.github.rhlshlt.expensetracker.domain

// Money is always a whole number of paise held in a Long. It is never a Float or Double,
// because those cannot represent amounts such as 0.10 exactly.

private const val MINUS = '−'
private const val MAX_RUPEE_DIGITS = 10

/**
 * Formats paise for display with Indian grouping: 12345650 becomes "₹1,23,456.50".
 *
 * Whole amounts drop the paise ("₹840") unless [alwaysShowPaise] is set, which keeps
 * amounts in a column lined up.
 */
fun formatRupees(paise: Long, alwaysShowPaise: Boolean = false): String {
    val digits = paise.toString().removePrefix("-").padStart(3, '0')
    val rupees = digits.dropLast(2)
    val fraction = digits.takeLast(2)
    return buildString {
        if (paise < 0) append(MINUS)
        append('₹')
        append(groupIndian(rupees))
        if (alwaysShowPaise || fraction != "00") append('.').append(fraction)
    }
}

/**
 * Reads an amount typed by the user and returns paise, or null if it is not a valid amount.
 *
 * Accepts grouping commas, a leading "₹" and Hindi digits. Rejects negative numbers and more
 * than two decimal places, rather than guessing what was meant.
 */
fun parseRupees(input: String): Long? {
    val text = input.trim().removePrefix("₹").trim().replace(",", "")
    val parts = text.split('.')
    if (parts.size > 2) return null

    val rupees = parts[0].toPlainDigits() ?: return null
    val fraction = parts.getOrElse(1) { "" }.toPlainDigits() ?: return null
    if (rupees.isEmpty() && fraction.isEmpty()) return null
    if (rupees.trimStart('0').length > MAX_RUPEE_DIGITS || fraction.length > 2) return null

    return rupees.ifEmpty { "0" }.toLong() * 100 + fraction.padEnd(2, '0').toLong()
}

/** True while [input] could still become a valid amount, so a text field can refuse anything else. */
fun isAmountInProgress(input: String): Boolean = input.isEmpty() || input == "." || parseRupees(input) != null

/** Plain text for an amount field: 123450 becomes "1234.50". */
fun amountForEditing(paise: Long): String = formatRupees(paise).filter { it.isDigit() || it == '.' }

/** The last three digits stay together, then pairs: 1234567 becomes 12,34,567. */
private fun groupIndian(digits: String): String {
    if (digits.length <= 3) return digits
    val pairs = digits.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
    return "$pairs,${digits.takeLast(3)}"
}

private fun String.toPlainDigits(): String? {
    val digits = map { it.digitToIntOrNull() ?: return null }
    return digits.joinToString("")
}
