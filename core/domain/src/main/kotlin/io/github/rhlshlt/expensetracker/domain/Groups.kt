package io.github.rhlshlt.expensetracker.domain

import java.math.BigInteger
import java.security.MessageDigest
import java.time.LocalDate

data class Member(
    val id: String,
    /** Empty for the user, who is shown as "You". */
    val name: String,
    val isMe: Boolean = false,
    /** False after being removed. Kept, because older expenses still refer to them. */
    val isActive: Boolean = true,
    /** False for someone added by name who has not joined with the app. */
    val hasAccount: Boolean = false,
)

/** What a group is for. Chosen when it is created. */
enum class GroupMode {
    /** Who owes whom, and settling up. Every group before Version 2 is one of these. */
    Split,

    /** Only a shared record of who spent what. Nobody owes anybody. */
    Tracking,
}

data class Group(
    val id: String,
    val name: String,
    /** Name of one of the app's category icons, such as "travel". */
    val icon: String,
    val members: List<Member>,
    /** Suggest as few payments as possible, instead of everyone paying exactly whom they owe. */
    val hasFewestPayments: Boolean = true,
    /** The user left or was removed. What is here stays as it was, and nothing is shared any more. */
    val isLeft: Boolean = false,
    val mode: GroupMode = GroupMode.Split,
    /** May change the group's name and settings, invite and remove people. Says nothing about expenses. */
    val isAdmin: Boolean = false,
) {
    val me: Member? get() = members.find { it.isMe }

    /** The user and at least one other person share this group through the app. */
    val canLeave: Boolean
        get() = !isLeft && me?.hasAccount == true && members.any { !it.isMe && it.isActive && it.hasAccount }

    /**
     * Whether the user may change or delete a record that [creatorId] added and that concerns [people],
     * such as whoever paid. The server applies the same rule.
     *
     * Its owners are the creator and those people, as far as they have an account. While one of them
     * is still in the group, only they may. When none is left, the admins may. A record from before
     * there were owners ([creatorId] null) is open to everyone, as it always was.
     */
    fun mayChange(creatorId: String?, people: List<String>): Boolean {
        val me = me ?: return false
        if (isLeft) return false
        if (creatorId == null) return true
        val ids = (people + creatorId).toSet()
        val owners = members.filter { it.id in ids && it.isActive && (it.hasAccount || it.isMe) }
        return if (owners.isEmpty()) isAdmin else owners.any { it.id == me.id }
    }
}

enum class SplitType { Equal, Exact, Percent, Shares, Items }

data class Paid(val memberId: String, val paise: Long)

data class Share(
    val memberId: String,
    val paise: Long,
    /** What was typed: hundredths of a percent, or a number of shares. Null for the other ways to split. */
    val input: Long? = null,
)

/** Something bought for the group. What everyone paid and what everyone owes both add up to the total. */
data class SharedExpense(
    val id: String,
    val groupId: String,
    val title: String,
    val categoryId: String,
    val totalPaise: Long,
    val date: LocalDate,
    val splitType: SplitType,
    val paid: List<Paid>,
    val shares: List<Share>,
    /** The bill, for [SplitType.Items]. */
    val items: List<BillItem> = emptyList(),
    /** The member who added it. Null for some saved before Version 2, whose history doesn't say. */
    val createdBy: String? = null,
) {
    init {
        require((splitType == SplitType.Items) == items.isNotEmpty()) { "Items belong to a split by item" }
        require(totalPaise > 0) { "An amount must be more than zero" }
        require(paid.all { it.paise > 0 } && paid.sumOf { it.paise } == totalPaise) { "Payments must add up to the total" }
        require(shares.all { it.paise >= 0 } && shares.sumOf { it.paise } == totalPaise) { "Shares must add up to the total" }
        require(paid.distinctBy { it.memberId }.size == paid.size) { "Each person pays once" }
        require(shares.distinctBy { it.memberId }.size == shares.size) { "Each person has one share" }
    }

    fun paidBy(memberId: String): Long = paid.find { it.memberId == memberId }?.paise ?: 0
    fun shareOf(memberId: String): Long = shares.find { it.memberId == memberId }?.paise ?: 0

    /** Who added it and who paid may change it. */
    fun mayBeChangedIn(group: Group): Boolean = group.mayChange(createdBy, paid.map { it.memberId })
}

/** Money one member gave another to settle up. The app only notes it and never moves money. */
data class Settlement(
    val id: String,
    val groupId: String,
    val fromId: String,
    val toId: String,
    val paise: Long,
    val date: LocalDate,
    /** The member who noted it. Null for some saved before Version 2. */
    val createdBy: String? = null,
) {
    init {
        require(paise > 0) { "An amount must be more than zero" }
        require(fromId != toId) { "Nobody pays themselves" }
    }

    /** Who noted it and both people in it may change it. */
    fun mayBeChangedIn(group: Group): Boolean = group.mayChange(createdBy, listOf(fromId, toId))
}

/** For a group that only records spending: each payer's share is what they paid, so nobody owes anybody. */
fun List<Paid>.asOwnShares(): List<Share> = map { Share(it.memberId, it.paise) }

/** A payment that would settle a debt. */
data class Payment(val fromId: String, val toId: String, val paise: Long)

/** 100% in the unit of [Share.input]. */
const val WHOLE_PERCENT = 100_00L

/**
 * Works out everyone's share, or null if [inputs] do not fit the total yet.
 *
 * [inputs] holds one number per member: anything above zero for an equal split, paise for exact
 * amounts, hundredths of a percent, or a number of shares. Members with zero are left out. Items are
 * split by [splitBill] instead.
 */
fun splitExpense(type: SplitType, totalPaise: Long, inputs: Map<String, Long>, seed: String): List<Share>? {
    val used = inputs.filterValues { it > 0 }
    if (totalPaise <= 0 || used.isEmpty()) return null
    return when (type) {
        SplitType.Equal -> divide(totalPaise, used.mapValues { 1L }, seed).map { Share(it.key, it.value) }
        SplitType.Exact -> used.map { Share(it.key, it.value) }.takeIf { used.values.sum() == totalPaise }
        SplitType.Percent ->
            if (used.values.sum() != WHOLE_PERCENT) null else divide(totalPaise, used, seed).map { Share(it.key, it.value, used[it.key]) }
        SplitType.Shares -> divide(totalPaise, used, seed).map { Share(it.key, it.value, used[it.key]) }
        SplitType.Items -> null
    }
}

/**
 * Divides [paise] in proportion to [weights] without losing or inventing a single paisa.
 *
 * Leftover paise go to those who lost most by rounding down. When that is equal, [seed] decides, so
 * every phone picks the same person but it is not always the same one.
 */
fun divide(paise: Long, weights: Map<String, Long>, seed: String): Map<String, Long> {
    require(paise >= 0 && weights.values.all { it >= 0 } && weights.values.any { it > 0 }) { "Nothing to divide by" }
    val whole = BigInteger.valueOf(weights.values.sum())
    val parts = weights.mapValues { (_, weight) ->
        BigInteger.valueOf(paise).multiply(BigInteger.valueOf(weight)).divideAndRemainder(whole)
    }
    val rounded = parts.mapValues { it.value[0].toLong() }
    val leftover = (paise - rounded.values.sum()).toInt()
    val lucky = parts.entries
        .sortedWith(compareByDescending<Map.Entry<String, Array<BigInteger>>> { it.value[1] }.thenBy { lot(seed, it.key) })
        .take(leftover)
        .map { it.key }
    return rounded.mapValues { (id, amount) -> if (id in lucky) amount + 1 else amount }
}

private fun lot(seed: String, id: String): String =
    MessageDigest.getInstance("SHA-256").digest("$seed:$id".toByteArray()).joinToString("") { "%02x".format(it) }

/** Everything about the money in one group. Always worked out from the records, never stored. */
class GroupLedger(val group: Group, val expenses: List<SharedExpense>, val settlements: List<Settlement>) {

    /** Above zero: the group owes them. Always adds up to zero. */
    val balances: Map<String, Long> = buildMap {
        for (member in group.members) put(member.id, 0)
        fun add(id: String, paise: Long) = put(id, (get(id) ?: 0) + paise)
        for (expense in expenses) {
            expense.paid.forEach { add(it.memberId, it.paise) }
            expense.shares.forEach { add(it.memberId, -it.paise) }
        }
        for (settlement in settlements) {
            add(settlement.fromId, settlement.paise)
            add(settlement.toId, -settlement.paise)
        }
    }

    val myBalance: Long get() = balances[group.me?.id] ?: 0

    /** Everything the group spent. */
    val totalPaise: Long get() = expenses.sumOf { it.totalPaise }

    /** What each member paid for the group, which is not the same as their share of it. */
    val contributions: Map<String, Long> = buildMap {
        for (member in group.members) put(member.id, 0)
        for (expense in expenses) expense.paid.forEach { put(it.memberId, (get(it.memberId) ?: 0) + it.paise) }
    }

    /**
     * Whether the group may change to [mode]. Splitting may always start: what was recorded stays as
     * it was. A group only stops splitting once everyone is settled, so no debt is ever lost.
     */
    fun canSwitchTo(mode: GroupMode): Boolean = mode == group.mode || mode == GroupMode.Split || balances.values.all { it == 0L }

    /** The payments that would settle everyone, largest first. */
    val payments: List<Payment> by lazy {
        (if (group.hasFewestPayments) fewestPayments(balances) else directPayments(expenses, settlements))
            .sortedByDescending { it.paise }
    }

    fun isUsed(memberId: String): Boolean =
        expenses.any { expense -> expense.paid.any { it.memberId == memberId } || expense.shares.any { it.memberId == memberId } } ||
            settlements.any { it.fromId == memberId || it.toId == memberId }
}

/** Above this many people with a balance, finding the very fewest payments takes too long. */
private const val MAX_EXACT = 15

/**
 * As few payments as possible that bring every balance to zero.
 *
 * A circle of people who settle among themselves needs one payment less than it has people. So the
 * fewest payments come from splitting everyone into as many separate circles as possible.
 */
fun fewestPayments(balances: Map<String, Long>): List<Payment> {
    val open = balances.filterValues { it != 0L }.entries.sortedBy { it.key }.map { it.key to it.value }
    if (open.isEmpty()) return emptyList()
    if (open.size > MAX_EXACT) return settleCircle(open)

    // circles[set] is the largest number of circles that can be completed within that set of people.
    val all = (1 shl open.size) - 1
    val sums = LongArray(all + 1)
    val circles = IntArray(all + 1)
    for (set in 1..all) {
        sums[set] = sums[set and (set - 1)] + open[set.countTrailingZeroBits()].second
        var best = 0
        for (person in open.indices) if (set and (1 shl person) != 0) best = maxOf(best, circles[set xor (1 shl person)])
        circles[set] = best + if (sums[set] == 0L) 1 else 0
    }

    val payments = mutableListOf<Payment>()
    var circle = mutableListOf<Pair<String, Long>>()
    var set = all
    while (set != 0) {
        if (sums[set] == 0L && circle.isNotEmpty()) {
            payments += settleCircle(circle)
            circle = mutableListOf()
        }
        val wanted = circles[set] - if (sums[set] == 0L) 1 else 0
        val person = open.indices.first { set and (1 shl it) != 0 && circles[set xor (1 shl it)] == wanted }
        circle += open[person]
        set = set xor (1 shl person)
    }
    return payments + settleCircle(circle)
}

/** Whoever owes most pays whoever is owed most, until nothing is left. */
private fun settleCircle(people: List<Pair<String, Long>>): List<Payment> {
    val left = people.toMap().toMutableMap()
    val payments = mutableListOf<Payment>()
    while (true) {
        val from = left.entries.sortedBy { it.key }.minBy { it.value }
        val to = left.entries.sortedBy { it.key }.maxBy { it.value }
        if (from.value >= 0 || to.value <= 0) return payments
        val paise = minOf(-from.value, to.value)
        payments += Payment(from.key, to.key, paise)
        left[from.key] = from.value + paise
        left[to.key] = to.value - paise
    }
}

/** Everyone pays exactly the people who paid for them. Debts in both directions cancel out. */
fun directPayments(expenses: List<SharedExpense>, settlements: List<Settlement>): List<Payment> {
    val owed = mutableMapOf<Pair<String, String>, Long>() // the first owes the second
    fun add(from: String, to: String, paise: Long) {
        if (from < to) owed.merge(from to to, paise, Long::plus) else owed.merge(to to from, -paise, Long::plus)
    }
    for (expense in expenses) {
        val people = (expense.paid.map { it.memberId } + expense.shares.map { it.memberId }).distinct()
        settleCircle(people.map { it to expense.paidBy(it) - expense.shareOf(it) }).forEach { add(it.fromId, it.toId, it.paise) }
    }
    for (settlement in settlements) add(settlement.toId, settlement.fromId, settlement.paise)
    return owed.mapNotNull { (pair, paise) ->
        when {
            paise > 0 -> Payment(pair.first, pair.second, paise)
            paise < 0 -> Payment(pair.second, pair.first, -paise)
            else -> null
        }
    }
}
