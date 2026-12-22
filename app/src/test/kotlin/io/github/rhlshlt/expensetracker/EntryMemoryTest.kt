package io.github.rhlshlt.expensetracker

import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.personal.EntryMemory
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryMemoryTest {

    private val repository = FakeRepository()
    private val groups = FakeGroups()
    private val memory = EntryMemory(repository, groups, Dispatchers.Unconfined)

    @Test
    fun `suggestions are ready beforehand and follow new entries`() = runBlocking {
        save("1", "cash", "Lunch", daysAgo = 1)
        // Also right when nothing was prepared, for example when the widget opens the app.
        assertEquals("system:food", memory.habits().categories.suggest(EntryType.Expense, "lunch"))

        val ready = launch(Dispatchers.Unconfined) { memory.keepReady() }
        repeat(10) { yield() }
        assertSame("prepared once, not again for each form", memory.habits(), memory.habits())
        assertNull(memory.habits().categories.suggest(EntryType.Expense, "dinner"))

        save("2", "bank", "Dinner", daysAgo = 0)
        waitUntil { memory.habits().categories.suggest(EntryType.Expense, "dinner") == "system:food" }
        assertEquals(setOf("cash", "bank"), memory.habits().recentAccounts.toSet())

        groups.addExamples()
        waitUntil { memory.knownGroups == groups.groups.value }

        ready.cancelAndJoin()
        assertTrue("nothing old is kept", memory.knownGroups.isEmpty())
    }

    private suspend fun waitUntil(isTrue: suspend () -> Boolean) = withTimeout(5_000) { while (!isTrue()) yield() }

    private suspend fun save(id: String, account: String, title: String, daysAgo: Long) = repository.saveEntry(
        Entry(id, EntryType.Expense, account, null, 100_00, "system:food", title, LocalDate.now().minusDays(daysAgo)),
    )
}
