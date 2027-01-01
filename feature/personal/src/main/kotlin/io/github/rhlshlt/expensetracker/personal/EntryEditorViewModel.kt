package io.github.rhlshlt.expensetracker.personal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.BankMessage
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.CategoryHabits
import io.github.rhlshlt.expensetracker.domain.Entry
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.amountForEditing
import io.github.rhlshlt.expensetracker.domain.cleanTag
import io.github.rhlshlt.expensetracker.domain.fallbackCategoryId
import io.github.rhlshlt.expensetracker.domain.hasSameLastDigits
import io.github.rhlshlt.expensetracker.domain.hasTag
import io.github.rhlshlt.expensetracker.domain.parseRupees
import io.github.rhlshlt.expensetracker.domain.readBankMessage
import io.github.rhlshlt.expensetracker.domain.withTag
import io.github.rhlshlt.expensetracker.domain.withoutTag
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EntryEditorState(
    val isLoaded: Boolean = false,
    val isNew: Boolean = true,
    val type: EntryType = EntryType.Expense,
    val amount: String = "",
    val description: String = "",
    val categoryId: String? = null,
    val accountId: String? = null,
    val toAccountId: String? = null,
    val date: LocalDate,
    val tags: List<String> = emptyList(),
    /** Text in the tag field that has not been added yet. */
    val newTag: String = "",
    val knownTags: List<String> = emptyList(),
    /** True once the user picked a category, which a suggestion must never replace. */
    val isCategoryChosen: Boolean = false,
    val habits: CategoryHabits = CategoryHabits(),
    val allAccounts: List<Account> = emptyList(),
    val allCategories: List<Category> = emptyList(),
    /** Problems appear only after trying to save, not while the user is still typing. */
    val showProblems: Boolean = false,
    /** Set once a bank message was used. */
    val notice: MessageNotice? = null,
    /**
     * The digits in a bank message, if no account has them and the user has not chosen one yet.
     * Empty if the message has none.
     */
    val unknownDigits: String? = null,
    /** The bank message the form was filled in from. */
    val messageId: String? = null,
    val outcome: Outcome? = null,
) {
    /** Something was typed that would be lost by starting over. */
    val hasTyped: Boolean get() = amount.isNotBlank() || description.isNotBlank() || tags.isNotEmpty()

    /** What goes along to another form, besides the amount and the description. */
    val payment: MessagePayment? get() = messageId?.let { MessagePayment(it, type, date, accountId) }

    sealed interface Outcome {
        data object Saved : Outcome
        data class Deleted(val id: String) : Outcome
    }

    /** A removed account is offered only if this entry already uses it. */
    val accounts: List<Account>
        get() = allAccounts.filter { !it.isArchived || it.id == accountId || it.id == toAccountId }

    val categories: List<Category>
        get() = habits.sort(
            allCategories.filter { it.kind == type.categoryKind && (!it.isArchived || it.id == categoryId) },
        )

    /** A tag that was typed but not added is kept, rather than lost when saving. */
    fun tagsIncludingNew(): List<String> = cleanTag(newTag)?.let { tags.withTag(it) } ?: tags

    val amountPaise: Long? get() = parseRupees(amount)?.takeIf { it > 0 }
    val isAmountMissing: Boolean get() = amountPaise == null
    val isAccountMissing: Boolean get() = accountId == null
    val isToAccountMissing: Boolean get() = type == EntryType.Transfer && toAccountId == null
}

/** What to tell the user about the bank message the form was filled in from. */
enum class MessageNotice { Check, NoAmount, OneTimePassword, AlreadyAdded }

/** Adds a new entry, or edits the one called [entryId]. A new one can start from a bank [message]. */
class EntryEditorViewModel(
    private val entryId: String?,
    private val repository: PersonalRepository,
    private val memory: EntryMemory,
    private val usedMessages: UsedMessages,
    private val today: LocalDate = LocalDate.now(),
    message: BankMessage? = null,
    /** What was typed in the group form before the user chose Personal. */
    draft: EntryDraft? = null,
) : ViewModel() {

    private val mutableState = MutableStateFlow(EntryEditorState(isNew = entryId == null, date = today))
    val state: StateFlow<EntryEditorState> = mutableState.asStateFlow()
    private var isSaving = false

    /** Follows from the bank message, so the same message is noticed next time. */
    private var newId: String? = null

    init {
        viewModelScope.launch {
            // All at once: the form is empty until they are here.
            val loadingCategories = async { repository.categories.first() }
            val loadingAccounts = async { repository.accounts.first() }
            val entry = entryId?.let { id -> repository.entries.first().find { it.id == id } }
            val habits = memory.habits()
            val categories = loadingCategories.await()
            val accounts = loadingAccounts.await()
            val usable = accounts.filter { !it.isArchived }.map { it.id }
            mutableState.update { state ->
                val loaded = state.copy(
                    allCategories = categories,
                    allAccounts = accounts,
                    knownTags = habits.tags,
                    habits = habits.categories,
                    isLoaded = message == null && draft == null,
                )
                if (entry == null) {
                    // Most people pay from the same account each time.
                    val lastUsed = habits.recentAccounts.firstOrNull { it in usable }
                    loaded.copy(accountId = lastUsed ?: usable.firstOrNull())
                } else {
                    loaded.copy(
                        type = entry.type,
                        amount = amountForEditing(entry.amountPaise),
                        description = entry.description,
                        categoryId = entry.categoryId,
                        isCategoryChosen = true,
                        accountId = entry.accountId,
                        toAccountId = entry.toAccountId,
                        date = entry.date,
                        tags = entry.tags,
                    )
                }
            }
            if (message != null) {
                fill(message)
                mutableState.update { it.copy(isLoaded = true) }
            }
            if (draft != null) {
                fill(draft)
                mutableState.update { it.copy(isLoaded = true) }
            }
            // Keeps up with accounts and categories added from within this screen.
            launch { repository.accounts.collect { latest -> mutableState.update { it.copy(allAccounts = latest) } } }
            launch { repository.categories.collect(::updateCategories) }
        }
    }

    /** Fills in the form from text the user copied. */
    fun paste(text: String) {
        viewModelScope.launch { fill(readBankMessage(text, today)) }
    }

    /** What was in the other form. */
    private suspend fun fill(draft: EntryDraft) {
        mutableState.update { it.copy(amount = draft.amount) }
        draft.payment?.let { payment ->
            val notice = if (recognise(payment.messageId)) MessageNotice.AlreadyAdded else MessageNotice.Check
            setType(payment.type)
            mutableState.update {
                it.copy(notice = notice, messageId = payment.messageId, date = payment.date, accountId = payment.accountId)
            }
        }
        setDescription(draft.title)
    }

    /** True if the message was added already: here, to a group or as a loan. Also decides on [newId]. */
    private suspend fun recognise(messageId: String): Boolean {
        val record = usedMessages.recordOf(messageId)
        val isAdded = repository.entries.first().any { it.id == messageId || it.id == record }
        // A deleted entry keeps its ID, so adding its message again needs a new one.
        val isDeleted = repository.deletedEntries.first().any { it.id == messageId }
        newId = messageId.takeUnless { isAdded || isDeleted }
        return isAdded
    }

    /** Only fills in. Nothing is saved until the user agrees. */
    private suspend fun fill(message: BankMessage) {
        val isAdded = recognise(message.id)
        if (message.amountPaise == null) newId = null
        val notice = when {
            message.isOneTimePassword -> MessageNotice.OneTimePassword
            message.amountPaise == null -> MessageNotice.NoAmount
            isAdded -> MessageNotice.AlreadyAdded
            else -> MessageNotice.Check
        }
        mutableState.update { it.copy(notice = notice, unknownDigits = null, messageId = message.id.takeIf { message.amountPaise != null }) }
        val amount = message.amountPaise ?: return

        message.type?.let(::setType)
        mutableState.update { it.copy(amount = amountForEditing(amount), date = message.date ?: it.date) }
        setDescription(message.merchant)
        val digits = message.lastDigits.orEmpty()
        mutableState.update { state ->
            val match = state.accounts.find { hasSameLastDigits(it.lastDigits, digits) }
            // The usual account would probably be wrong, so the user has to choose.
            state.copy(accountId = match?.id, unknownDigits = digits.takeIf { match == null })
        }
    }

    /** A category the user just created from this screen is almost certainly the one they want. */
    private fun updateCategories(latest: List<Category>) = mutableState.update { state ->
        val knownIds = state.allCategories.map { it.id }
        val updated = state.copy(allCategories = latest)
        val added = updated.categories.firstOrNull { it.id !in knownIds }
        if (added == null) updated else updated.copy(categoryId = added.id, isCategoryChosen = true)
    }

    fun setType(type: EntryType) = mutableState.update { state ->
        val changed = state.copy(type = type, toAccountId = state.toAccountId.takeIf { type == EntryType.Transfer })
        // An expense category makes no sense for income, so drop it if it is no longer offered.
        changed.copy(categoryId = state.categoryId.takeIf { id -> changed.categories.any { it.id == id } })
    }

    fun setAmount(amount: String) = mutableState.update { it.copy(amount = amount) }

    fun setDescription(description: String) = mutableState.update { state ->
        val text = description.take(MAX_DESCRIPTION)
        val suggested = state.habits.suggest(state.type, text)?.takeIf { id -> state.categories.any { it.id == id } }
        state.copy(description = text, categoryId = if (state.isCategoryChosen) state.categoryId else suggested)
    }

    fun setCategory(id: String) = mutableState.update { state ->
        val isSame = state.categoryId == id
        state.copy(categoryId = if (isSame) null else id, isCategoryChosen = !isSame)
    }

    fun setAccount(id: String) = mutableState.update { state ->
        state.copy(accountId = id, unknownDigits = null, toAccountId = state.toAccountId.takeIf { it != id })
    }

    fun setToAccount(id: String) = mutableState.update { it.copy(toAccountId = id) }

    fun setDate(date: LocalDate) = mutableState.update { it.copy(date = date) }

    fun toggleTag(tag: String) = mutableState.update { state ->
        state.copy(tags = if (state.tags.hasTag(tag)) state.tags.withoutTag(tag) else state.tags.withTag(tag))
    }

    /** Typing a comma finishes a tag, so several can be typed in a row. */
    fun setNewTag(text: String) = mutableState.update { state ->
        val parts = text.split(',')
        val finished = parts.dropLast(1).mapNotNull(::cleanTag)
        state.copy(tags = finished.fold(state.tags) { tags, tag -> tags.withTag(tag) }, newTag = parts.last())
    }

    fun addNewTag() = mutableState.update { it.copy(tags = it.tagsIncludingNew(), newTag = "") }

    fun save() {
        val state = mutableState.value
        val amount = state.amountPaise
        val accountId = state.accountId
        if (amount == null || accountId == null || state.isToAccountMissing) {
            mutableState.update { it.copy(showProblems = true) }
            return
        }
        if (isSaving) return // a double tap must not add the entry twice
        isSaving = true
        viewModelScope.launch {
            repository.saveEntry(
                Entry(
                    id = entryId ?: newId ?: UUID.randomUUID().toString(),
                    type = state.type,
                    accountId = accountId,
                    toAccountId = state.toAccountId,
                    amountPaise = amount,
                    categoryId = state.categoryId ?: fallbackCategoryId(state.type),
                    description = state.description.trim(),
                    date = state.date,
                    tags = state.tagsIncludingNew(),
                ),
            )
            mutableState.update { it.copy(outcome = EntryEditorState.Outcome.Saved) }
        }
    }

    fun delete() {
        val id = entryId ?: return
        viewModelScope.launch {
            repository.deleteEntry(id)
            mutableState.update { it.copy(outcome = EntryEditorState.Outcome.Deleted(id)) }
        }
    }

    private companion object {
        const val MAX_DESCRIPTION = 100
    }
}
