package io.github.rhlshlt.expensetracker.data

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlin.math.abs

/**
 * The time of edits, corrected with the server's clock. When two people change the same thing the
 * later edit wins, so a phone whose clock runs ahead must not win every time.
 */
internal class CorrectedClock(
    private val preferences: SharedPreferences,
    private val phoneTime: () -> Long = System::currentTimeMillis,
) {
    @Volatile
    private var offset = preferences.getLong(OFFSET, 0)

    fun now(): Long = phoneTime() + offset

    fun learn(serverTime: Long) {
        val measured = serverTime - phoneTime()
        // Small differences are just the time the answer took to arrive.
        val corrected = if (abs(measured) < TOLERANCE) 0 else measured
        if (abs(corrected - offset) < TOLERANCE) return
        offset = corrected
        preferences.edit { putLong(OFFSET, corrected) }
    }

    private companion object {
        const val OFFSET = "offset"
        const val TOLERANCE = 30_000L
    }
}
