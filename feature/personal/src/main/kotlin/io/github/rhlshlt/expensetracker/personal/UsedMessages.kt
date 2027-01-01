package io.github.rhlshlt.expensetracker.personal

import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Which group expense or loan a bank message became, so that adding the message again is noticed.
 * They get a random ID of their own: the one of the message follows from its text, and the ID of a
 * group expense leaves this phone unencrypted. This list never does, and holds no text either.
 */
class UsedMessages(private val preferences: SharedPreferences) {

    fun recordOf(messageId: String): String? =
        all().lastOrNull { it.startsWith("$messageId:") }?.substringAfter(':')

    fun add(messageId: String, recordId: String) =
        preferences.edit { putString(KEY, (all() + "$messageId:$recordId").takeLast(MAX).joinToString(",")) }

    private fun all(): List<String> = preferences.getString(KEY, null).orEmpty().split(',').filter { it.isNotEmpty() }

    private companion object {
        const val KEY = "used"
        const val MAX = 200
    }
}
