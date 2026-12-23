package io.github.rhlshlt.expensetracker.data

import java.time.DateTimeException
import java.time.LocalDate
import java.util.UUID

// Everyone in a group has its key, so a record that opens only proves that a member wrote it, maybe
// with a changed app. What it says is checked here before anything is saved.

private val personalTypes = setOf(
    SyncDocument.ACCOUNT, SyncDocument.CATEGORY, SyncDocument.TRANSACTION, SyncDocument.RULE, SyncDocument.BUDGET, SyncDocument.ACTIVITY,
    SyncDocument.LOAN,
)
private val groupTypes = setOf(
    SyncDocument.GROUP, SyncDocument.MEMBER, SyncDocument.EXPENSE, SyncDocument.SETTLEMENT, SyncDocument.ACTIVITY,
)

/** Whether this is one readable record that is called [recordId] and belongs in [space]. */
internal fun SyncDocument.fits(space: SyncSpaceEntity, recordId: String): Boolean {
    val count = listOfNotNull(account, category, transaction, rule, budget, group, member, expense, settlement, activity, loan).size
    // Only the user's own entries and their history are ever removed for good.
    if (gone) return space.isPersonal && count == 0
    if (count != 1 || id != recordId) return false
    if (space.isPersonal) return type in personalTypes && activity?.groupId.isNullOrEmpty() && isReadable()
    return type in groupTypes && groupId == space.spaceId && hasOrdinaryId() && isReadable()
}

/**
 * The IDs of people, expenses and settlements are random. The user's own data also has IDs that
 * anyone could work out, such as next month's budget, and a member must not take one of those first.
 */
private fun SyncDocument.hasOrdinaryId(): Boolean =
    type == SyncDocument.GROUP || type == SyncDocument.ACTIVITY || readable { UUID.fromString(id).version() } == RANDOM

private const val RANDOM = 4

/** The group this belongs to. Null for the user's own data. */
private val SyncDocument.groupId: String?
    get() = group?.id ?: member?.groupId ?: expense?.groupId ?: settlement?.groupId ?: activity?.groupId?.ifEmpty { null }

/** The history is not checked here: a version nobody can read is left out where it is shown. */
private fun SyncDocument.isReadable(): Boolean = when {
    expense != null -> expense.toExpense() != null
    settlement != null -> settlement.toSettlement() != null
    member != null -> member.publicKey == null || readable { AccountKey.isPublicKey(member.publicKey.fromHex()) } == true
    transaction != null -> !transaction.isOwnEntry || readable { transaction.toEntry(tags) } != null
    loan != null -> loan.toLoan() != null || loan.toReturn() != null
    rule != null -> readable { rule.toRule() } != null
    else -> true
}

/**
 * Whether the ID of this record is taken by something in another group or among the user's own
 * data, which must stay as it is.
 */
internal suspend fun SyncDocument.isTakenElsewhere(database: ExpenseDatabase, space: SyncSpaceEntity): Boolean {
    val id = id ?: return false
    val home = when (type) {
        SyncDocument.MEMBER -> database.groups().groupOfMember(id)
        SyncDocument.EXPENSE -> database.groups().expense(id)?.groupId
        SyncDocument.SETTLEMENT -> database.groups().settlement(id)?.groupId
        SyncDocument.ACTIVITY -> database.activities().find(id)?.groupId
        else -> null
    }
    return home != null && home != (if (space.isPersonal) "" else space.spaceId)
}

/** Null if what was saved makes no sense, such as a date that does not exist. */
internal inline fun <T> readable(read: () -> T): T? = try {
    read()
} catch (_: IllegalArgumentException) { // includes text that is not JSON, and numbers that are none
    null
} catch (_: DateTimeException) {
    null
} catch (_: NoSuchElementException) {
    null
}

/** Far more than anyone can type, and small enough that adding up many never overflows. */
internal const val MAX_PAISE = 1_000_000_000_000_000L

/** More people or items than any real expense has. */
internal const val MAX_PARTS = 1_000

/** A date as the app writes it. Others exist, but calculating with the year 999999999 fails. */
internal fun savedDate(text: String): LocalDate = LocalDate.parse(text).also { require(it.year in 1..9999) { "Not a real date" } }
