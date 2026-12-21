package io.github.rhlshlt.expensetracker.domain

enum class ActivityAction {
    Added,
    Changed,
    Deleted,
    Restored,

    /** Two phones changed the same thing. The later change was kept, and this is the other one. */
    Conflict,

    /** Changed on this phone by someone who doesn't own it. The server refused, and this is that change. */
    Refused,

    // About people: the record is the member concerned, and no version is set.
    Joined,
    Left,
    Removed,
    MadeAdmin,
    NoLongerAdmin,

    // About the group: what it is for changed. The record is the group, and no version is set.
    SwitchedToTracking,
    SwitchedToSplit,
    ;

    /** Something that happened to the group or its people, rather than a version of a record. */
    val isEvent: Boolean get() = this in setOf(Joined, Left, Removed, MadeAdmin, NoLongerAdmin, SwitchedToTracking, SwitchedToSplit)
}

/**
 * Something that happened in a group, with the version it led to. Exactly one version is set, except
 * for events ([ActivityAction.isEvent]), where [recordId] is the member concerned.
 */
data class Activity(
    val id: String,
    val groupId: String,
    val recordId: String,
    val action: ActivityAction,
    val memberId: String,
    /** Milliseconds since 1970. */
    val at: Long,
    val expense: SharedExpense? = null,
    val settlement: Settlement? = null,
)

/** A personal entry as it was on a phone whose change was not kept. */
data class ReplacedEntry(val id: String, val entry: Entry)

/** Something a member wrote about an expense. Only its author can take it back. */
data class Comment(
    val id: String,
    val recordId: String,
    val memberId: String,
    val text: String,
    /** Milliseconds since 1970. */
    val at: Long,
) {
    companion object {
        const val MAX_LENGTH = 500
    }
}
