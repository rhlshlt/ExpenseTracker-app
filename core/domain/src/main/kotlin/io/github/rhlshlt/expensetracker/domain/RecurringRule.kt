package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class Frequency { Daily, Weekly, Monthly, Yearly }

/** An entry that repeats, such as rent. */
data class RecurringRule(
    val id: String,
    val title: String,
    val type: EntryType,
    val accountId: String,
    val toAccountId: String? = null,
    val categoryId: String? = null,
    val amountPaise: Long,
    val frequency: Frequency,
    /** 1 for every month, 3 for every third month, and so on. */
    val every: Int = 1,
    /**
     * All dates are counted from here and not from the previous one. Otherwise something due on the
     * 31st would move to the 28th in February and stay there.
     */
    val startsOn: LocalDate,
    val nextDue: LocalDate = startsOn,
    val endsOn: LocalDate? = null,
    /** False means the user is asked each time. */
    val addAutomatically: Boolean = false,
) {
    init {
        require(every > 0) { "A rule must repeat" }
        entryOn(startsOn, "check") // applies the same rules as any entry
    }

    val isFinished: Boolean get() = endsOn != null && nextDue > endsOn

    fun isDue(today: LocalDate): Boolean = !isFinished && nextDue <= today

    /** The first date of this rule later than [date]. */
    fun dateAfter(date: LocalDate): LocalDate {
        val unit = when (frequency) {
            Frequency.Daily -> ChronoUnit.DAYS
            Frequency.Weekly -> ChronoUnit.WEEKS
            Frequency.Monthly -> ChronoUnit.MONTHS
            Frequency.Yearly -> ChronoUnit.YEARS
        }
        var count = (unit.between(startsOn, date) / every).coerceAtLeast(0)
        while (startsOn.plus(count * every, unit) <= date) count++
        return startsOn.plus(count * every, unit)
    }

    /** Every date that has arrived but has not been handled yet, oldest first. */
    fun dueDates(today: LocalDate): List<LocalDate> {
        val last = if (endsOn != null && endsOn < today) endsOn else today
        return generateSequence(nextDue, ::dateAfter).takeWhile { it <= last }.toList()
    }

    fun entryOn(date: LocalDate, id: String) = Entry(
        id = id,
        type = type,
        accountId = accountId,
        toAccountId = toAccountId,
        amountPaise = amountPaise,
        categoryId = categoryId,
        description = title,
        date = date,
    )
}
