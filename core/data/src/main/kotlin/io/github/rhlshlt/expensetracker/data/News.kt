package io.github.rhlshlt.expensetracker.data

/** Something another member did in a group, found while syncing. Shown as a notification. */
data class GroupNews(
    val groupId: String,
    val groupName: String,
    /** Who did it, as the group calls them. Empty for someone without a name. */
    val who: String,
    val kind: Kind,
    /** The expense's title, or for a settlement the name of who was paid. */
    val title: String,
    val paise: Long,
    /** For [Kind.Commented]. */
    val comment: String = "",
    /** Only for [Kind.Settled]: the user was paid. */
    val isToMe: Boolean = false,
    /** About a payment between members rather than an expense. */
    val isPayment: Boolean = false,
) {
    enum class Kind { Added, Changed, Deleted, Restored, Settled, Commented }
}

/** Shows news to the user. Provided by the app, which knows how to word it. */
fun interface NewsListener {
    suspend fun show(news: List<GroupNews>)
}

/** Null for anything that is not worth telling, or that this version of the app does not understand. */
internal suspend fun ExpenseDatabase.newsOf(activity: ActivityEntity): GroupNews? {
    val group = groups().group(activity.groupId) ?: return null
    val members = groups().members(activity.groupId).associateBy { it.id }
    fun name(id: String) = members[id]?.name.orEmpty()
    val who = name(activity.memberId)
    if (activity.action == ActivityEntity.COMMENT) {
        val about = groups().expense(activity.recordId)?.title ?: return null
        return GroupNews(group.id, group.name, who, GroupNews.Kind.Commented, about, 0, comment = activity.version)
    }
    val document = activity.document() ?: return null
    val kind = when (activity.action) {
        ActivityEntity.ADDED -> GroupNews.Kind.Added
        ActivityEntity.CHANGED -> GroupNews.Kind.Changed
        ActivityEntity.DELETED -> GroupNews.Kind.Deleted
        ActivityEntity.RESTORED -> GroupNews.Kind.Restored
        else -> return null // conflicts are explained in the history instead
    }
    document.expense?.let { return GroupNews(group.id, group.name, who, kind, it.title, it.totalMinor) }
    val settlement = document.settlement ?: return null
    if (kind != GroupNews.Kind.Added) {
        return GroupNews(group.id, group.name, who, kind, name(settlement.toMemberId), settlement.amountMinor, isPayment = true)
    }
    return GroupNews(
        group.id, group.name, name(settlement.fromMemberId), GroupNews.Kind.Settled, name(settlement.toMemberId),
        settlement.amountMinor, isToMe = settlement.toMemberId == group.myMemberId, isPayment = true,
    )
}
