package io.github.rhlshlt.expensetracker.personal

import io.github.rhlshlt.expensetracker.data.GroupsRepository
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.domain.CategoryHabits
import io.github.rhlshlt.expensetracker.domain.Group
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/** What earlier entries say about the next one. [recentAccounts] starts with the last one used. */
class EntryHabits(val categories: CategoryHabits, val recentAccounts: List<String>, val tags: List<String>)

/**
 * Has ready what a new entry's form needs from all earlier entries, because reading them only when
 * the form opens makes it open slowly. Only for suggestions: it may be a moment behind.
 */
class EntryMemory(
    personal: PersonalRepository,
    private val groups: GroupsRepository,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val latest = combine(personal.entries, personal.tags) { entries, tags ->
        EntryHabits(CategoryHabits(entries), entries.mapNotNull { it.accountId }.distinct(), tags)
    }.flowOn(dispatcher)

    @Volatile
    private var known: EntryHabits? = null

    /** The user's groups as last seen. Empty until they were read. */
    @Volatile
    var knownGroups: List<Group> = emptyList()
        private set

    /** Follows every change. Runs until cancelled. */
    suspend fun keepReady() {
        try {
            coroutineScope {
                launch { groups.groups.collect { knownGroups = it } }
                launch { latest.collect { known = it } }
            }
        } finally {
            known = null
            knownGroups = emptyList()
        }
    }

    suspend fun habits(): EntryHabits = known ?: latest.first()
}
