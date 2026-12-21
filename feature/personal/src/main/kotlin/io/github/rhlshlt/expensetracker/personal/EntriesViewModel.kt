package io.github.rhlshlt.expensetracker.personal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.EntryFilter
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.parseRupees
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class EntryDay(val date: LocalDate, val spentPaise: Long, val items: List<EntryItem>)

/** Everything the entries screen shows, apart from what the user is typing. */
data class EntriesState(
    val days: List<EntryDay>,
    val count: Int,
    val spentPaise: Long,
    /** False when there is nothing to search through yet. */
    val hasEntries: Boolean,
    val accounts: List<Account>,
    val categories: List<Category>,
    val tags: List<String>,
)

private fun EntriesTarget.toChoices() = FilterChoices(
    text = text,
    categoryId = categoryId,
    dates = DateChoice.Between(LocalDate.parse(from), LocalDate.parse(to)),
)

sealed interface DateChoice {
    data object Any : DateChoice
    data object ThisMonth : DateChoice
    data object LastMonth : DateChoice
    data object ThisYear : DateChoice
    data class Between(val from: LocalDate, val to: LocalDate) : DateChoice
}

/** The search text and filters exactly as the user left them. */
data class FilterChoices(
    val text: String = "",
    val type: EntryType? = null,
    val accountId: String? = null,
    val categoryId: String? = null,
    val tag: String? = null,
    val dates: DateChoice = DateChoice.Any,
    val minAmount: String = "",
    val maxAmount: String = "",
) {
    /** How many filters are on, not counting the search text. */
    val count: Int
        get() = listOf(
            type != null,
            accountId != null,
            categoryId != null,
            tag != null,
            dates != DateChoice.Any,
            parseRupees(minAmount) != null,
            parseRupees(maxAmount) != null,
        ).count { it }

    val isActive: Boolean get() = count > 0 || text.isNotBlank()

    fun toFilter(today: LocalDate): EntryFilter {
        val monthStart = today.withDayOfMonth(1)
        val (from, to) = when (dates) {
            DateChoice.Any -> null to null
            DateChoice.ThisMonth -> monthStart to monthStart.plusMonths(1).minusDays(1)
            DateChoice.LastMonth -> monthStart.minusMonths(1) to monthStart.minusDays(1)
            DateChoice.ThisYear -> today.withDayOfYear(1) to today.withMonth(12).withDayOfMonth(31)
            is DateChoice.Between -> dates.from to dates.to
        }
        return EntryFilter(
            text = text,
            type = type,
            accountId = accountId,
            categoryId = categoryId,
            tag = tag,
            from = from,
            to = to,
            minPaise = parseRupees(minAmount),
            maxPaise = parseRupees(maxAmount),
        )
    }
}

/** Shows everything, or starts with the filters from [target]. */
class EntriesViewModel(
    repository: PersonalRepository,
    target: EntriesTarget? = null,
    private val today: () -> LocalDate = LocalDate::now,
) : ViewModel() {

    private val mutableChoices = MutableStateFlow(target?.toChoices() ?: FilterChoices())
    val choices: StateFlow<FilterChoices> = mutableChoices.asStateFlow()

    /** Category names in the user's language, so search finds what is on the screen. */
    private val categoryNames = MutableStateFlow(emptyMap<String, String>())

    private class Loaded(
        val items: List<EntryItem>,
        val accounts: List<Account>,
        val categories: List<Category>,
        val tags: List<String>,
    )

    // Kept apart from the filtering below, so typing a letter does not rebuild the whole list.
    private val loaded = combine(
        repository.entries,
        repository.accounts,
        repository.categories,
        repository.tags,
    ) { entries, accounts, categories, tags ->
        Loaded(entries.toItems(accounts, categories), accounts, categories, tags)
    }

    /** Null until the first data arrives. */
    val state: StateFlow<EntriesState?> = combine(loaded, mutableChoices, categoryNames) { loaded, choices, names ->
        val filter = choices.toFilter(today())
        val found = if (!choices.isActive) {
            loaded.items
        } else {
            loaded.items.filter { filter.matches(it.entry, it.searchNames(names)) }
        }
        EntriesState(
            days = found.groupBy { it.entry.date }
                .map { (date, items) -> EntryDay(date, items.sumOf { it.entry.spendingPaise }, items) },
            count = found.size,
            spentPaise = found.sumOf { it.entry.spendingPaise },
            hasEntries = loaded.items.isNotEmpty(),
            accounts = loaded.accounts,
            categories = loaded.categories,
            tags = loaded.tags,
        )
    }.stateIn(viewModelScope, whileVisible, null)

    fun setCategoryNames(names: Map<String, String>) {
        categoryNames.value = names
    }

    fun change(update: (FilterChoices) -> FilterChoices) = mutableChoices.update(update)

    fun clear() {
        mutableChoices.value = FilterChoices()
    }

    private fun EntryItem.searchNames(names: Map<String, String>) =
        listOfNotNull(account?.name, toAccount?.name, names[entry.categoryId])
}
