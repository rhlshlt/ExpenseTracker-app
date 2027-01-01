package io.github.rhlshlt.expensetracker.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhlshlt.expensetracker.data.GroupsRepository
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.data.ledgers
import io.github.rhlshlt.expensetracker.domain.Account
import io.github.rhlshlt.expensetracker.domain.BillItem
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.domain.CategoryHabits
import io.github.rhlshlt.expensetracker.domain.CategoryKind
import io.github.rhlshlt.expensetracker.domain.EntryType
import io.github.rhlshlt.expensetracker.domain.GroupMode
import io.github.rhlshlt.expensetracker.domain.ItemKind
import io.github.rhlshlt.expensetracker.domain.Member
import io.github.rhlshlt.expensetracker.domain.Paid
import io.github.rhlshlt.expensetracker.domain.Share
import io.github.rhlshlt.expensetracker.domain.SharedExpense
import io.github.rhlshlt.expensetracker.domain.SplitType
import io.github.rhlshlt.expensetracker.domain.WHOLE_PERCENT
import io.github.rhlshlt.expensetracker.domain.amountForEditing
import io.github.rhlshlt.expensetracker.domain.asOwnShares
import io.github.rhlshlt.expensetracker.domain.billTotal
import io.github.rhlshlt.expensetracker.domain.parseRupees
import io.github.rhlshlt.expensetracker.domain.splitBill
import io.github.rhlshlt.expensetracker.domain.splitExpense
import io.github.rhlshlt.expensetracker.personal.EntryDraft
import io.github.rhlshlt.expensetracker.personal.EntryMemory
import io.github.rhlshlt.expensetracker.personal.UsedMessages
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One item of a bill while it is being typed. */
data class ItemInput(val id: String, val name: String = "", val amount: String = "", val portions: Map<String, Int> = emptyMap()) {
    val paise: Long? get() = parseRupees(amount)
    val isBlank: Boolean get() = name.isBlank() && amount.isBlank()
}

data class SharedExpenseState(
    /** Known from the start, because it decides who gets a leftover paisa. */
    val id: String,
    val isLoaded: Boolean = false,
    val isNew: Boolean = true,
    /** Set when the user may only look at it: only whoever added it, or paid, may change it. */
    val readOnly: SharedExpense? = null,
    val groupName: String = "",
    /** In a group that only records spending there is no split: everyone's share is what they paid. */
    val mode: GroupMode = GroupMode.Split,
    /** Who added it, if known. */
    val addedBy: Member? = null,
    /** Everyone who can take part: current members, and former ones this expense already uses. */
    val members: List<Member> = emptyList(),
    val amount: String = "",
    val title: String = "",
    val categoryId: String? = null,
    val isCategoryChosen: Boolean = false,
    val date: LocalDate,
    val splitType: SplitType = SplitType.Equal,
    /** For an equal split. */
    val included: Set<String> = emptySet(),
    /** What was typed for each member, for the other ways to split. */
    val inputs: Map<String, String> = emptyMap(),
    /** For a split by item. */
    val items: List<ItemInput> = emptyList(),
    /** Tax, tip and discount as typed. */
    val extras: Map<ItemKind, String> = emptyMap(),
    /** The total was filled in from the bill, so it follows the bill until the user types one. */
    val isTotalFromBill: Boolean = false,
    val isBillOpen: Boolean = false,
    val showBillProblems: Boolean = false,
    val payerId: String? = null,
    val hasSeveralPayers: Boolean = false,
    val payerAmounts: Map<String, String> = emptyMap(),
    val accountId: String? = null,
    val allAccounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val habits: CategoryHabits = CategoryHabits(),
    /** Problems appear only after trying to save, not while the user is still typing. */
    val showProblems: Boolean = false,
    val outcome: Outcome? = null,
) {
    enum class Outcome { Saved, Deleted }

    val totalPaise: Long? get() = parseRupees(amount)?.takeIf { it > 0 }

    private val numbers: Map<String, Long>
        get() = when (splitType) {
            SplitType.Equal -> included.associateWith { 1L }
            SplitType.Shares -> inputs.mapValues { it.value.toLongOrNull() ?: 0 }
            // A percentage has two decimals at most, exactly like an amount.
            SplitType.Exact, SplitType.Percent -> inputs.mapValues { parseRupees(it.value) ?: 0 }
            SplitType.Items -> emptyMap()
        }

    /** The bill as typed so far. Lines that were never filled in are ignored. */
    val billItems: List<BillItem>
        get() = items.filter { !it.isBlank }.map { BillItem(it.id, ItemKind.Item, it.name.trim(), it.paise ?: 0, it.portions) } +
            extras.mapNotNull { (kind, text) ->
                parseRupees(text)?.takeIf { it > 0 }?.let { BillItem(kind.name.lowercase(), kind, paise = it) }
            }

    val billPaise: Long get() = billTotal(billItems)

    /** Null until every item has a price and someone who had it. */
    val billShares: List<Share>?
        get() = if (items.any { !it.isBlank && it.paise == null }) null else splitBill(billItems, id)

    val isTracking: Boolean get() = mode == GroupMode.Tracking

    /** Null until the split fits the total. */
    val shares: List<Share>?
        get() = if (isTracking) paid?.asOwnShares() else when (splitType) {
            SplitType.Items -> billShares.takeIf { billPaise == totalPaise }
            else -> totalPaise?.let { splitExpense(splitType, it, numbers, id) }
        }

    /** What is still missing (or too much, below zero), in paise or hundredths of a percent. */
    val leftToSplit: Long
        get() = when (splitType) {
            SplitType.Exact -> (totalPaise ?: 0) - numbers.values.sum()
            SplitType.Percent -> WHOLE_PERCENT - numbers.values.sum()
            SplitType.Items -> (totalPaise ?: 0) - billPaise
            SplitType.Equal, SplitType.Shares -> 0
        }

    private val paidAmounts: Map<String, Long>
        get() = payerAmounts.mapValues { parseRupees(it.value) ?: 0 }.filterValues { it > 0 }

    val leftToPay: Long get() = (totalPaise ?: 0) - paidAmounts.values.sum()

    /** Null until what was paid fits the total. */
    val paid: List<Paid>?
        get() {
            val total = totalPaise ?: return null
            if (!hasSeveralPayers) return payerId?.let { listOf(Paid(it, total)) }
            return paidAmounts.map { Paid(it.key, it.value) }.takeIf { leftToPay == 0L }
        }

    /** The user's own account matters only if they paid something. */
    val needsAccount: Boolean
        get() {
            val me = members.find { it.isMe }?.id
            return if (hasSeveralPayers) paidAmounts.containsKey(me) else payerId == me
        }

    val accounts: List<Account> get() = allAccounts.filter { !it.isArchived || it.id == accountId }
    val isAccountMissing: Boolean get() = needsAccount && accountId == null
}

/** Adds an expense to the group called [groupId], or edits the one called [expenseId]. */
class SharedExpenseViewModel(
    private val groupId: String,
    private val expenseId: String?,
    private val groups: GroupsRepository,
    private val personal: PersonalRepository,
    private val memory: EntryMemory,
    private val usedMessages: UsedMessages,
    today: LocalDate = LocalDate.now(),
    /** What was typed in the other form before the user chose this group. */
    private val draft: EntryDraft? = null,
) : ViewModel() {

    private val mutableState = MutableStateFlow(
        SharedExpenseState(id = expenseId ?: UUID.randomUUID().toString(), isNew = expenseId == null, date = today),
    )
    val state: StateFlow<SharedExpenseState> = mutableState.asStateFlow()
    private var isSaving = false

    init {
        viewModelScope.launch {
            // All at once: the form is empty until they are here.
            val loadingAccounts = async { personal.accounts.first() }
            val loadingCategories = async { personal.categories.first() }
            val loadingHabits = async { memory.habits() }
            val ledger = groups.ledgers().first().find { it.group.id == groupId } ?: return@launch
            val expense = ledger.expenses.find { it.id == expenseId }
            val accounts = loadingAccounts.await()
            val known = loadingHabits.await()
            val usable = accounts.filter { !it.isArchived }.map { it.id }
            val usualAccount = known.recentAccounts.firstOrNull { it in usable } ?: usable.firstOrNull()
            val usedAccount = expense?.let { groups.accountOf(it.id) }
            val members = ledger.group.members.filter { member ->
                member.isActive || expense != null && (expense.paidBy(member.id) > 0 || expense.shareOf(member.id) > 0)
            }
            val habits = known.categories
            // Other members do not have the user's own categories.
            val categories = habits.sort(loadingCategories.await().filter { it.isBuiltIn && it.kind == CategoryKind.Expense })
            mutableState.update { state ->
                val loaded = state.copy(
                    isLoaded = true,
                    readOnly = expense?.takeIf { !it.mayBeChangedIn(ledger.group) },
                    groupName = ledger.group.name,
                    mode = ledger.group.mode,
                    addedBy = ledger.group.members.find { it.id == expense?.createdBy },
                    members = members,
                    allAccounts = accounts,
                    accountId = usedAccount ?: usualAccount,
                    categories = categories,
                    habits = habits,
                )
                if (expense == null) {
                    loaded.withDefaults(ledger.group.me?.id).let { if (draft == null) it else it.with(draft) }
                } else {
                    loaded.with(expense)
                }
            }
            // Also suggests a category, as if it had been typed here.
            if (expense == null && draft != null) setTitle(draft.title)
            launch { personal.accounts.collect { latest -> mutableState.update { it.copy(allAccounts = latest) } } }
        }
    }

    /** Only the user takes part at first: they add whoever shares it, so nobody owes anything by accident. */
    private fun SharedExpenseState.withDefaults(me: String?) =
        copy(included = setOfNotNull(me), payerId = me)

    private fun SharedExpenseState.with(draft: EntryDraft): SharedExpenseState {
        val filled = copy(amount = draft.amount)
        // If the message's account is not known, the usual one would probably be wrong, so the user has to choose.
        return draft.payment?.let { filled.copy(date = it.date, accountId = it.accountId) } ?: filled
    }

    private fun SharedExpenseState.with(expense: SharedExpense) = copy(
        amount = amountForEditing(expense.totalPaise),
        title = expense.title,
        categoryId = expense.categoryId,
        isCategoryChosen = true,
        date = expense.date,
        splitType = expense.splitType,
        included = if (expense.splitType == SplitType.Equal) expense.shares.map { it.memberId }.toSet() else members.map { it.id }.toSet(),
        inputs = expense.shares.associate { share ->
            share.memberId to when (expense.splitType) {
                SplitType.Equal, SplitType.Exact, SplitType.Items -> amountForEditing(share.paise)
                SplitType.Percent -> amountForEditing(share.input ?: 0)
                SplitType.Shares -> (share.input ?: 0).toString()
            }
        },
        isTotalFromBill = expense.splitType == SplitType.Items,
        items = expense.items.filter { it.kind == ItemKind.Item }
            .map { ItemInput(it.id, it.name, amountForEditing(it.paise), it.portions) },
        extras = expense.items.filter { it.kind != ItemKind.Item }.associate { it.kind to amountForEditing(it.paise) },
        payerId = expense.paid.first().memberId,
        hasSeveralPayers = expense.paid.size > 1,
        payerAmounts = expense.paid.associate { it.memberId to amountForEditing(it.paise) },
    )

    fun setAmount(amount: String) = mutableState.update { it.copy(amount = amount, isTotalFromBill = false) }

    fun setTitle(title: String) = mutableState.update { state ->
        val text = title.take(MAX_TITLE)
        val suggested = state.habits.suggest(EntryType.Expense, text)?.takeIf { id -> state.categories.any { it.id == id } }
        state.copy(title = text, categoryId = if (state.isCategoryChosen) state.categoryId else suggested)
    }

    fun setCategory(id: String) = mutableState.update { state ->
        val isSame = state.categoryId == id
        state.copy(categoryId = if (isSame) null else id, isCategoryChosen = !isSame)
    }

    fun setDate(date: LocalDate) = mutableState.update { it.copy(date = date) }

    /** Starts from the current shares where that makes sense, so switching does not lose the work. */
    fun setSplitType(type: SplitType) = mutableState.update { state ->
        if (type == SplitType.Items) return@update state.withOpenBill()
        if (type == state.splitType) return@update state
        val shares = state.shares.orEmpty().associateBy { it.memberId }
        state.copy(
            splitType = type,
            inputs = state.members.associate { member ->
                member.id to when (type) {
                    SplitType.Equal, SplitType.Percent, SplitType.Items -> ""
                    SplitType.Exact -> shares[member.id]?.let { amountForEditing(it.paise) }.orEmpty()
                    SplitType.Shares -> "1"
                }
            },
        )
    }

    fun toggleIncluded(id: String) = mutableState.update { state ->
        state.copy(included = if (id in state.included) state.included - id else state.included + id)
    }

    fun setInput(id: String, text: String) = mutableState.update { it.copy(inputs = it.inputs + (id to text)) }

    private fun SharedExpenseState.withOpenBill() = copy(
        splitType = SplitType.Items,
        isBillOpen = true,
        items = items.ifEmpty { listOf(newItem()) },
    )

    private fun newItem() = ItemInput(UUID.randomUUID().toString())

    fun openBill() = mutableState.update { it.withOpenBill() }

    /** Goes back to the form and keeps everything, finished or not. */
    fun closeBill() = mutableState.update { it.copy(isBillOpen = false) }

    /** Goes back if the bill is complete. Otherwise shows what is missing. */
    fun finishBill() = mutableState.update { state ->
        // Someone who typed every item should not have to type the total as well.
        val canFill = state.billShares != null && (state.totalPaise == null || state.isTotalFromBill)
        val filled = if (canFill) state.withBillTotal() else state
        if (filled.shares == null) filled.copy(showBillProblems = true) else filled.copy(isBillOpen = false, showBillProblems = false)
    }

    fun useBillTotal() = mutableState.update { it.withBillTotal() }

    private fun SharedExpenseState.withBillTotal() = copy(amount = amountForEditing(billPaise), isTotalFromBill = true)

    fun addItem() = mutableState.update { it.copy(items = it.items + newItem()) }

    fun removeItem(id: String) = mutableState.update { state -> state.copy(items = state.items.filter { it.id != id }) }

    fun changeItem(id: String, change: (ItemInput) -> ItemInput) =
        mutableState.update { state -> state.copy(items = state.items.map { if (it.id == id) change(it) else it }) }

    fun toggleEater(itemId: String, memberId: String) = changeItem(itemId) { item ->
        item.copy(portions = if (memberId in item.portions) item.portions - memberId else item.portions + (memberId to 1))
    }

    fun chooseEveryone(itemId: String) {
        val everyone = mutableState.value.members.map { it.id }
        changeItem(itemId) { item -> item.copy(portions = everyone.associateWith { item.portions[it] ?: 1 }) }
    }

    fun setExtra(kind: ItemKind, text: String) = mutableState.update { it.copy(extras = it.extras + (kind to text)) }

    fun setPayer(id: String) = mutableState.update { it.copy(payerId = id, hasSeveralPayers = false) }

    fun setSeveralPayers() = mutableState.update { state ->
        val start = listOfNotNull(state.payerId).associateWith { state.amount }
        state.copy(hasSeveralPayers = true, payerAmounts = state.payerAmounts.ifEmpty { start })
    }

    fun setPayerAmount(id: String, text: String) =
        mutableState.update { it.copy(payerAmounts = it.payerAmounts + (id to text)) }

    fun setAccount(id: String) = mutableState.update { it.copy(accountId = id) }

    fun save() {
        val state = mutableState.value
        if (state.readOnly != null) return
        val total = state.totalPaise
        val shares = state.shares
        val paid = state.paid
        if (total == null || shares == null || paid == null || state.isAccountMissing) {
            mutableState.update { it.copy(showProblems = true) }
            return
        }
        if (isSaving) return // a double tap must not add the expense twice
        isSaving = true
        viewModelScope.launch {
            groups.saveExpense(
                SharedExpense(
                    id = state.id,
                    groupId = groupId,
                    title = state.title.trim(),
                    categoryId = state.categoryId ?: "system:other",
                    totalPaise = total,
                    date = state.date,
                    splitType = if (state.isTracking) SplitType.Exact else state.splitType,
                    paid = paid,
                    shares = shares,
                    items = if (!state.isTracking && state.splitType == SplitType.Items) state.billItems else emptyList(),
                ),
                accountId = state.accountId.takeIf { state.needsAccount },
            )
            draft?.payment?.let { usedMessages.add(it.messageId, state.id) }
            mutableState.update { it.copy(outcome = SharedExpenseState.Outcome.Saved) }
        }
    }

    fun delete() {
        if (mutableState.value.readOnly != null) return
        viewModelScope.launch {
            groups.deleteRecord(mutableState.value.id)
            mutableState.update { it.copy(outcome = SharedExpenseState.Outcome.Deleted) }
        }
    }

    private companion object {
        const val MAX_TITLE = 100
    }
}
