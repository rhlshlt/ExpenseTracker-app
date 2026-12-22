package io.github.rhlshlt.expensetracker.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import kotlin.math.absoluteValue

/** An amount now and in the period before. */
data class Comparison(val currentPaise: Long, val previousPaise: Long) {
    val differencePaise: Long get() = currentPaise - previousPaise
}

data class MonthTotal(val month: YearMonth, val incomePaise: Long, val spentPaise: Long) {
    val leftPaise: Long get() = incomePaise - spentPaise
}

/**
 * Spending on one thing. [key] is a category ID or a description. [previousPaise] is what a
 * category had in the same days of the month before.
 */
data class SpendingOn(val key: String, val paise: Long, val previousPaise: Long = 0) {
    val change: Comparison get() = Comparison(paise, previousPaise)
}

data class MonthInsights(
    val month: YearMonth,
    val spent: Comparison,
    /** One amount for each day of the month, starting with the 1st. */
    val daily: List<Long>,
    /** The same for the whole month before. */
    val previousDaily: List<Long>,
    /** Largest first. Leaves out categories where refunds cancel the spending. */
    val categories: List<SpendingOn>,
    /** The descriptions most was spent on, largest first. */
    val places: List<SpendingOn>,
    /** Refunds that could not be taken off one of the [places], because no description matches. */
    val refundsElsewherePaise: Long,
    /** Oldest first, ending with [month]. */
    val months: List<MonthTotal>,
) {
    /**
     * The category that changed most since the month before, or null when nothing stands out.
     * Small changes, and categories that are new this month, are not worth pointing at.
     */
    val highlight: SpendingOn?
        get() = categories
            .filter { it.previousPaise > 0 }
            .filter { it.change.differencePaise.absoluteValue.let { by -> by >= 100_00 && by * 5 >= it.previousPaise } }
            .maxByOrNull { it.change.differencePaise.absoluteValue }

    /** How many days have a total to show: until [today], or longer if later days have entries already. */
    fun daysSoFar(today: LocalDate): Int =
        if (month == YearMonth.from(today)) maxOf(today.dayOfMonth, daily.indexOfLast { it != 0L } + 1) else daily.size
}

/** Turns an amount for each day into what was spent up to and including that day. */
fun List<Long>.runningTotals(): List<Long> = runningReduce { total, paise -> total + paise }

/**
 * Everything the analytics screen shows for [month].
 *
 * A month still in progress is compared with the same number of days of the month before.
 * Comparing 13 days with a whole month would always look like good news.
 */
fun List<Entry>.monthInsights(month: YearMonth, today: LocalDate, monthCount: Int = 6): MonthInsights {
    val entriesByMonth = groupBy { YearMonth.from(it.date) }
    val current = entriesByMonth[month].orEmpty()
    val previous = entriesByMonth[month.minusMonths(1)].orEmpty()
    val lastDay = if (month == YearMonth.from(today)) today.dayOfMonth else 31
    val previousSameDays = previous.filter { it.date.dayOfMonth <= lastDay }
    val previousByCategory = previousSameDays.groupBy { it.categoryId }.mapValues { (_, entries) -> entries.spent() }
    val allPlaces = current.filter { it.description.isNotBlank() }
        .groupBy { it.description.trim().lowercase() }
        // Shown the way it was written last.
        .mapKeys { (_, entries) -> entries.first().description.trim() }
        .largest()
    val placeNames = allPlaces.map { it.key.lowercase() }.toSet()

    return MonthInsights(
        month = month,
        spent = Comparison(current.spent(), previousSameDays.spent()),
        daily = current.daily(month),
        previousDaily = previous.daily(month.minusMonths(1)),
        categories = current.filter { it.categoryId != null }.groupBy { it.categoryId.orEmpty() }.largest()
            .map { it.copy(previousPaise = previousByCategory[it.key] ?: 0) },
        places = allPlaces.take(5),
        refundsElsewherePaise = -current
            .filter { it.spendingPaise < 0 && it.description.trim().lowercase() !in placeNames }
            .spent(),
        months = (monthCount - 1L downTo 0L).map { ago ->
            val entries = entriesByMonth[month.minusMonths(ago)].orEmpty()
            MonthTotal(
                month = month.minusMonths(ago),
                incomePaise = entries.sumOf { it.incomePaise },
                spentPaise = entries.spent(),
            )
        },
    )
}

/** This week so far against the same days of last week. Weeks start on Monday. */
fun List<Entry>.weekSpending(today: LocalDate): Comparison {
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    return Comparison(
        currentPaise = filter { it.date in monday..today }.spent(),
        previousPaise = filter { it.date in monday.minusWeeks(1)..today.minusWeeks(1) }.spent(),
    )
}

/** This month so far against the same days of the month before. */
fun List<Entry>.monthSpending(today: LocalDate): Comparison {
    val month = YearMonth.from(today)
    return Comparison(
        currentPaise = filter { YearMonth.from(it.date) == month }.spent(),
        previousPaise = filter { YearMonth.from(it.date) == month.minusMonths(1) && it.date.dayOfMonth <= today.dayOfMonth }.spent(),
    )
}

data class DaySpending(val date: LocalDate, val paise: Long)

/** The last [count] days, ending with [today]. */
fun List<Entry>.lastDays(today: LocalDate, count: Int): List<DaySpending> {
    val byDay = groupBy { it.date }
    return (count - 1L downTo 0L).map { ago ->
        val date = today.minusDays(ago)
        DaySpending(date, byDay[date].orEmpty().spent())
    }
}

private fun List<Entry>.daily(month: YearMonth): List<Long> {
    val byDay = groupBy { it.date.dayOfMonth }
    return (1..month.lengthOfMonth()).map { byDay[it].orEmpty().spent() }
}

private fun List<Entry>.spent() = sumOf { it.spendingPaise }

private fun Map<String, List<Entry>>.largest() = map { (key, entries) -> SpendingOn(key, entries.spent()) }
    .filter { it.paise > 0 }
    .sortedByDescending { it.paise }

/** The next round number (1, 2 or 5 and zeros) at or above [paise], so a chart's scale is easy to read. */
fun chartCeiling(paise: Long): Long {
    var step = 100L // one rupee
    while (true) {
        for (factor in longArrayOf(1, 2, 5)) if (step * factor >= paise) return step * factor
        step *= 10
    }
}

/** A short amount for a chart's scale: ₹500, ₹2.5K, ₹50K, ₹2L, ₹1Cr. */
fun compactRupees(paise: Long): String {
    val rupees = paise / 100
    val (unit, suffix) = when {
        rupees >= 1_00_00_000 -> 1_00_00_000L to "Cr"
        rupees >= 1_00_000 -> 1_00_000L to "L"
        rupees >= 1_000 -> 1_000L to "K"
        else -> 1L to ""
    }
    val tenths = rupees * 10 / unit
    return if (tenths % 10 == 0L || unit == 1L) "₹${rupees / unit}$suffix" else "₹${tenths / 10}.${tenths % 10}$suffix"
}
