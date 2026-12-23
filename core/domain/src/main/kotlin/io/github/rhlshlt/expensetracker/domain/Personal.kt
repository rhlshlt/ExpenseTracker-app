package io.github.rhlshlt.expensetracker.domain

import java.time.LocalDate

/** In the order they are offered. UPI arrived in 0.10.1. */
enum class AccountType { Cash, Bank, Upi, Wallet, Credit }

/**
 * Somewhere the user keeps money. A credit card normally has a negative balance, because the
 * money is owed.
 */
data class Account(
    val id: String,
    val name: String,
    val type: AccountType,
    val openingBalancePaise: Long,
    val balancePaise: Long = openingBalancePaise,
    /** The digits a bank shows in its messages, to find the account they are about. */
    val lastDigits: String? = null,
    /** Removed by the user but kept, because older entries still refer to it. */
    val isArchived: Boolean = false,
)

enum class CategoryKind { Expense, Income }

data class Category(
    val id: String,
    val kind: CategoryKind,
    /** English name for built-in categories. Screens show a translation based on [id]. */
    val name: String,
    /** "#RRGGBB" */
    val color: String,
    /** Name of one of the app's category icons, such as "food". */
    val icon: String,
    /** Removed by the user but kept, because older entries still refer to it. */
    val isArchived: Boolean = false,
) {
    /** Built-in categories are the same for everyone and cannot be changed. */
    val isBuiltIn: Boolean get() = id.startsWith("system:")
}

enum class EntryType {
    Expense,
    Income,

    /** Money back for something bought earlier. Lowers spending instead of counting as income. */
    Refund,

    /** Moves money between the user's own accounts. Never counts as spending. */
    Transfer,
}

data class Entry(
    val id: String,
    val type: EntryType,
    /** Empty if someone else paid for the group. */
    val accountId: String,
    /** Only for transfers. */
    val toAccountId: String? = null,
    val amountPaise: Long,
    val categoryId: String? = null,
    val description: String = "",
    val date: LocalDate,
    val tags: List<String> = emptyList(),
    /** Set if this is the user's part of something in a group, which is changed there and not here. */
    val group: GroupPart? = null,
    /** Set if this is money borrowed or lent, or some of it coming back. Changed in its loan. */
    val loan: LoanPart? = null,
) {
    init {
        require(amountPaise > 0) { "An amount must be more than zero" }
        require((type == EntryType.Transfer) == (toAccountId != null)) { "Only a transfer has a second account" }
        require(accountId != toAccountId) { "A transfer needs two different accounts" }
    }

    /** Borrowed or lent money still belongs to someone else, or still to the user. */
    private val isOnlyMoved: Boolean get() = loan != null && !loan.kind.counts

    /** How much this adds to spending. Negative for a refund, zero for income and transfers. */
    val spendingPaise: Long
        get() = when {
            group != null -> group.sharePaise
            isOnlyMoved -> 0
            type == EntryType.Expense -> amountPaise
            type == EntryType.Refund -> -amountPaise
            else -> 0
        }

    /** Being paid back by a friend is not income. */
    val incomePaise: Long get() = if (type == EntryType.Income && group == null && !isOnlyMoved) amountPaise else 0

    /** Settling up moves money without spending or earning any, so it is shown like a transfer. */
    val shownType: EntryType
        get() = if (isOnlyMoved || (group != null && group.kind != GroupPartKind.Expense)) EntryType.Transfer else type
}

enum class GroupPartKind { Expense, Paid, Received }

data class GroupPart(
    val groupId: String,
    val groupName: String,
    val kind: GroupPartKind,
    /** What counts as the user's spending. */
    val sharePaise: Long = 0,
    /** What the user paid for everyone. */
    val paidPaise: Long = 0,
)

/** Choosing a category is optional; an entry saved without one goes here. */
fun fallbackCategoryId(type: EntryType): String? = when (type) {
    EntryType.Expense, EntryType.Refund -> "system:other"
    EntryType.Income -> "system:other_income"
    EntryType.Transfer -> null
}
