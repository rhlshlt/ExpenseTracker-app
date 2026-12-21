package io.github.rhlshlt.expensetracker.domain

enum class ItemKind { Item, Tax, Tip, Discount }

/** One line of a bill. */
data class BillItem(
    val id: String,
    val kind: ItemKind,
    val name: String = "",
    /** Never below zero. A discount is taken off. */
    val paise: Long,
    /** Who had it and how many portions. Only for [ItemKind.Item]: the rest follows what people had. */
    val portions: Map<String, Int> = emptyMap(),
) {
    init {
        require(paise >= 0) { "An amount cannot be below zero" }
        require(portions.values.all { it > 0 }) { "Someone who had nothing is left out" }
    }
}

fun billTotal(items: List<BillItem>): Long = items.sumOf { if (it.kind == ItemKind.Discount) -it.paise else it.paise }

/**
 * What everyone owes for what they had, or null if something is missing.
 *
 * Tax, tip and discount are shared in proportion to what each person's items cost. The shares always
 * add up to [billTotal] exactly, and nobody's share is ever below zero.
 */
fun splitBill(items: List<BillItem>, seed: String): List<Share>? {
    val food = items.filter { it.kind == ItemKind.Item }
    if (food.isEmpty() || food.any { it.portions.isEmpty() }) return null

    val had = linkedMapOf<String, Long>()
    for (item in food) {
        // Each item has its own draw for the leftover paisa, so it is not the same person every time.
        divide(item.paise, item.portions.mapValues { it.value.toLong() }, "$seed:${item.id}")
            .forEach { (id, paise) -> had.merge(id, paise, Long::plus) }
    }
    val extra = billTotal(items) - had.values.sum()
    if (had.values.sum() == 0L || had.values.sum() + extra <= 0) return null

    val extras = divide(if (extra < 0) -extra else extra, had, seed)
    return had.map { (id, paise) -> Share(id, if (extra < 0) paise - extras.getValue(id) else paise + extras.getValue(id)) }
}
