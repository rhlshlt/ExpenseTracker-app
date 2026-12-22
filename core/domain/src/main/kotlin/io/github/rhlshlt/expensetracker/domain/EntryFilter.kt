package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate

/** What to look for in the list of entries. Anything left empty matches everything. */
data class EntryFilter(
    val text: String = "",
    val type: EntryType? = null,
    val accountId: String? = null,
    val categoryId: String? = null,
    val tag: String? = null,
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val minPaise: Long? = null,
    val maxPaise: Long? = null,
    /** Only entries that are not part of a group. */
    val onlyPersonal: Boolean = false,
    /** Only the user's part of any group. */
    val onlyGroups: Boolean = false,
    /** Only the user's part of this group's expenses and payments. */
    val groupId: String? = null,
) {
    // "1,249" and "₹1249" should both find 1249, so separators are ignored.
    private val words = text.searchable().split(' ').filter { it.isNotEmpty() }

    /**
     * Every word of [text] has to appear somewhere: in the description, a tag, the amount, or one of
     * [names], which are the account and category names as the user sees them.
     */
    fun matches(entry: Entry, names: List<String>): Boolean {
        if (onlyPersonal && entry.group != null) return false
        if (onlyGroups && entry.group == null) return false
        if (groupId != null && entry.group?.groupId != groupId) return false
        if (type != null && entry.shownType != type) return false
        if (accountId != null && entry.accountId != accountId && entry.toAccountId != accountId) return false
        if (categoryId != null && entry.categoryId != categoryId) return false
        if (tag != null && !entry.tags.hasTag(tag)) return false
        if (from != null && entry.date < from) return false
        if (to != null && entry.date > to) return false
        if (minPaise != null && entry.amountPaise < minPaise) return false
        if (maxPaise != null && entry.amountPaise > maxPaise) return false
        if (words.isEmpty()) return true

        val haystack = (names + entry.tags + entry.description + amountForEditing(entry.amountPaise))
            .joinToString("\n").searchable()
        return words.all { it in haystack }
    }
}

private fun String.searchable() = lowercase().filterNot { it == ',' || it == '₹' || it == '#' }
