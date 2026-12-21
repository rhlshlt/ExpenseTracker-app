package io.github.rhlshlt.expensetracker.domain

/** What earlier entries say about the category the user is likely to want next. */
class CategoryHabits(entries: List<Entry> = emptyList()) {

    // Only recent entries count, so the order follows changing habits. "Other" is left out, or
    // skipping the category would move it to the front and make skipping even more likely.
    private val uses = entries.take(RECENT).filter { it.categoryId != fallbackCategoryId(it.type) }.groupingBy { it.categoryId }.eachCount()

    // Entries are newest first, so the latest choice for a description wins.
    private val byDescription = entries
        .filter { it.categoryId != null && it.categoryId != fallbackCategoryId(it.type) }
        .asReversed()
        .associate { key(it.type, it.description) to it.categoryId }

    /** Most used first. Categories used equally often keep their usual order. */
    fun sort(categories: List<Category>): List<Category> = categories.sortedByDescending { uses[it.id] ?: 0 }

    /** The category last used with the same description, or null. */
    fun suggest(type: EntryType, description: String): String? =
        if (description.isBlank()) null else byDescription[key(type, description)]

    private fun key(type: EntryType, description: String): Pair<Boolean, String> =
        (type == EntryType.Income) to description.trim().lowercase()

    private companion object {
        const val RECENT = 200
    }
}
