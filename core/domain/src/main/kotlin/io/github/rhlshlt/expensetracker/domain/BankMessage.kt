package io.github.rhlshlt.expensetracker.domain

import java.security.MessageDigest
import java.time.DateTimeException
import java.time.LocalDate
import java.util.UUID

/**
 * What a bank's text message says about a payment. Anything that was not found is null or empty,
 * because an empty field is better than a wrong one. The text itself is not kept.
 */
data class BankMessage(
    /** The same for the same message, so adding it twice can be noticed. */
    val id: String,
    /** Money out is an expense, money in is income or a refund. */
    val type: EntryType? = null,
    val amountPaise: Long? = null,
    val merchant: String = "",
    /** Of the account or card, usually three or four. */
    val lastDigits: String? = null,
    val date: LocalDate? = null,
    /** Then nothing else is read. */
    val isOneTimePassword: Boolean = false,
)

/** Reads a message the user shared or pasted. [today] completes dates without a year. */
fun readBankMessage(message: String, today: LocalDate): BankMessage {
    val text = message.take(MAX_LENGTH).replace(Regex("""\s+"""), " ").trim()
    val id = fingerprint(text)
    if (passwords.any { it.containsMatchIn(text) }) return BankMessage(id, isOneTimePassword = true)
    // Without an amount it is probably not from a bank, and the rest would be guesswork.
    val amount = findAmount(text) ?: return BankMessage(id)
    val date = findDate(text, today)
    // Some banks give neither a date nor a payment number. Then the same words on another day are another payment.
    val isUnique = date != null || paymentNumber.containsMatchIn(text)
    return BankMessage(
        id = if (isUnique) id else fingerprint("$today:$text"),
        type = findType(text),
        amountPaise = amount,
        merchant = findMerchant(text),
        lastDigits = lastDigits.find(text)?.groupValues?.get(1)?.takeLast(4),
        date = date,
    )
}

/**
 * True if the text warns the way banks do about a payment by card or account. Some banks never say
 * which card it was, so this tells their messages from those of friends.
 */
fun isPaymentAlert(message: String): Boolean {
    val text = message.take(MAX_LENGTH)
    return cardOrAccount.containsMatchIn(text) && warning.containsMatchIn(text)
}

/** True if both belong to the same account. Banks show three, four or more digits. */
fun hasSameLastDigits(one: String?, other: String?): Boolean =
    !one.isNullOrEmpty() && !other.isNullOrEmpty() && (one.endsWith(other) || other.endsWith(one))

private const val MAX_LENGTH = 1000
private val ignoreCase = setOf(RegexOption.IGNORE_CASE)

// The code itself must be there: ordinary messages also warn "never share your OTP".
private const val PASSWORD = """(?:OTP|one[- ]time password|verification code)"""
private val passwords = listOf(
    Regex("""\b\d{4,8}\b is [^.]{0,30}\b$PASSWORD\b""", ignoreCase),
    Regex("""\b$PASSWORD\b(?:[^.]|\.\d){0,80}?(?:\bis|:) ?\d{4,8}\b""", ignoreCase),
)

private val amounts = Regex("""(?:\bINR|\bRs\b\.?|₹) ?(\d[\d,]*(?:\.\d{1,2})?)""", ignoreCase)
private val notThePayment = Regex("""\b(?:bal|balance|limit|lmt)\b[^.;]{0,30}$""", ignoreCase)

private fun findAmount(text: String): Long? = amounts.findAll(text)
    .filter { !notThePayment.containsMatchIn(text.substring(0, it.range.first)) }
    .firstNotNullOfOrNull { match -> parseRupees(match.groupValues[1])?.takeIf { it > 0 } }

private val directions = Regex("""\b(?:(debited|spent|sent|paid|withdrawn|txn)|(credited|received|deposited|refunded))\b""", ignoreCase)

private val notYet = Regex("""\b(?:will|to) be (?:debited|credited|refunded|paid)\b|\brequest(?:ed|s) (?:money|payment|rs|inr|₹)""", ignoreCase)

/** The first word decides: "debited for Rs 854; SHOP credited" is money out. */
private fun findType(text: String): EntryType? {
    if (notYet.containsMatchIn(text)) return null
    val match = directions.find(text) ?: return null
    return when {
        match.groupValues[1].isNotEmpty() -> EntryType.Expense
        text.contains("refund", ignoreCase = true) -> EntryType.Refund
        else -> EntryType.Income
    }
}

private val merchants = listOf(
    // An account payment: "debited for Rs 854.00 on 08-Nov-26; SHOP credited."
    Regex("""; ?([^;]{2,60}?) credited\b""", ignoreCase),
    // A credit card: "at SHOP. Avl limit". A card by UPI: "At shop@bank by UPI 123 On 13-12".
    Regex("""\bat ([^ ].{0,60}?)(?= (?:on|by|via|ref|avl|not you)\b|\.(?: |$)|;|$)""", ignoreCase),
    // A mandate: "debited from Bank XX789 on 08-Nov-26 towards SHOP via UPI AutoPay".
    Regex("""\btowards ([^ ].{0,60}?)(?= (?:on|by|via|ref|rrn)\b|\.(?: |$)|;|$)""", ignoreCase),
)

private fun findMerchant(text: String): String = merchants
    .firstNotNullOfOrNull { pattern -> pattern.find(text)?.groupValues?.get(1)?.trim(' ', '*', '.', ',') }
    ?.takeIf { name -> name.any { it.isLetter() } }
    .orEmpty()

private val lastDigits =
    Regex("""\b(?:(?:card|acct|a/c|account)\b[ .:]*(?:(?:no|number|ending|with|in)\b[ .:]*)*[x*]*|bank [x*]+)(\d{3,6})\b""", ignoreCase)

private val cardOrAccount = Regex("""\b(?:card|acct|a/c|account)\b""", ignoreCase)
private val warning = Regex("""\bnot (?:done by )?you\b ?\?|\bif not (?:done )?(?:by )?you\b""", ignoreCase)

// UPI and card networks use twelve digits. So does a phone number with +91, which says nothing about the payment.
private val paymentNumber = Regex("""(?<!\+)\b\d{12}\b""")

private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
private val fullDate = Regex("""\b(\d{1,2})(?:[-/ ]?([a-z]{3})[-/ ]?|[-/](\d{1,2})[-/])(\d{4}|\d{2})\b""", ignoreCase)
private val dateWithoutYear = Regex("""\bon (\d{1,2})[-/ ]?(?:([a-z]{3})|(\d{1,2}))\b""", ignoreCase)

private fun findDate(text: String, today: LocalDate): LocalDate? {
    for (match in fullDate.findAll(text)) {
        val year = match.groupValues[4].toInt()
        val date = dateOf(if (year < 100) 2000 + year else year, match) ?: continue
        if (date <= today) return date
    }
    val match = dateWithoutYear.find(text) ?: return null
    // In January, "on 30-12" means last year.
    return listOf(today.year, today.year - 1).firstNotNullOfOrNull { year -> dateOf(year, match)?.takeIf { it <= today } }
}

/** Indian banks write the day first. */
private fun dateOf(year: Int, match: MatchResult): LocalDate? {
    val (day, name, number) = match.destructured
    val month = if (name.isEmpty()) number.toInt() else months.indexOf(name.lowercase()) + 1
    return try {
        LocalDate.of(year, month, day.toInt())
    } catch (_: DateTimeException) {
        null
    }
}

private fun fingerprint(text: String): String {
    val hash = MessageDigest.getInstance("SHA-256").digest("bank message:$text".toByteArray())
    return UUID.nameUUIDFromBytes(hash).toString()
}
