package io.github.rhlshlt.expensetracker.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * One change to an expense or settlement, together with the version it led to. Never edited, so
 * every version anyone ever saved can be found again.
 *
 * For personal entries only [CONFLICT] is noted, with [groupId] empty.
 *
 * A comment is something that happened too: [COMMENT] holds its text in [version], and
 * [COMMENT_REMOVED] the ID of a comment its author took back. Older versions of the app do not know
 * these words and leave them out.
 */
@Entity(
    tableName = "activities",
    indices = [Index("group_id", "at", name = "idx_activities_group"), Index("record_id", name = "idx_activities_record")],
)
@Serializable
internal data class ActivityEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "group_id") val groupId: String,
    @ColumnInfo(name = "record_id") val recordId: String,
    /** One of the words below. */
    val action: String,
    /** Who did it, or for a conflict whose phone noticed. Empty for personal entries. */
    @ColumnInfo(name = "member_id") val memberId: String,
    /** The version as a [SyncDocument]. For a conflict, the one that was not kept. For comments, see above. */
    val version: String,
    val at: Long,
) {
    companion object {
        const val ADDED = "added"
        const val CHANGED = "changed"
        const val DELETED = "deleted"
        const val RESTORED = "restored"
        const val CONFLICT = "conflict"
        const val REFUSED = "refused"

        // About people rather than records: [recordId] is the member concerned, [version] is empty.
        const val JOINED = "joined"
        const val LEFT = "left"
        const val REMOVED = "removed"
        const val MADE_ADMIN = "made_admin"
        const val NOT_ADMIN = "not_admin"

        // About the group itself: [recordId] is the group.
        const val TO_TRACKING = "to_tracking"
        const val TO_SPLIT = "to_split"
        const val COMMENT = "comment"
        const val COMMENT_REMOVED = "comment_removed"
    }
}

@Dao
internal interface ActivityDao {
    @Query("SELECT * FROM activities WHERE group_id <> '' ORDER BY at DESC, id")
    fun observeGroups(): Flow<List<ActivityEntity>>

    @Query("SELECT * FROM activities WHERE group_id = '' ORDER BY at DESC, id")
    fun observePersonal(): Flow<List<ActivityEntity>>

    /** Who added each group record, from its first "added" in the history. */
    @Query(
        "SELECT record_id, member_id, MIN(at) AS at FROM activities " +
            "WHERE action = 'added' AND group_id <> '' GROUP BY record_id",
    )
    fun observeCreators(): Flow<List<RecordCreator>>

    @Query(
        "SELECT member_id FROM activities WHERE record_id = :recordId AND action = 'added' AND group_id <> '' " +
            "ORDER BY at, id LIMIT 1",
    )
    suspend fun creatorOf(recordId: String): String?

    @Query("SELECT * FROM activities WHERE id = :id")
    suspend fun find(id: String): ActivityEntity?

    @Query("SELECT * FROM activities WHERE record_id = :recordId AND action IN ('comment', 'comment_removed') ORDER BY at, id")
    fun observeComments(recordId: String): Flow<List<ActivityEntity>>

    /** Whether the history of a record has begun. Comments do not count. */
    @Query("SELECT EXISTS (SELECT 1 FROM activities WHERE record_id = :recordId AND action NOT IN ('comment', 'comment_removed'))")
    suspend fun existsFor(recordId: String): Boolean

    @Upsert
    suspend fun save(activity: ActivityEntity)

    @Query("DELETE FROM activities WHERE id = :id")
    suspend fun remove(id: String)

    /** Versions of personal entries are kept as long as deleted entries. */
    @Query("DELETE FROM activities WHERE group_id = '' AND at < :before")
    suspend fun purgePersonal(before: Long)
}

/** How documents are written, on the server and in the history. */
internal data class RecordCreator(
    @ColumnInfo(name = "record_id") val recordId: String,
    @ColumnInfo(name = "member_id") val memberId: String,
    val at: Long,
)

internal val documentJson = Json {
    ignoreUnknownKeys = true
    // Defaults are written out, because another version of the app may have different ones.
    encodeDefaults = true
}

internal fun SyncDocument.toText() = documentJson.encodeToString(SyncDocument.serializer(), this)

/** Null if it was made by a newer version of the app and makes no sense to this one. */
internal fun ActivityEntity.document(): SyncDocument? = try {
    documentJson.decodeFromString(SyncDocument.serializer(), version)
} catch (_: SerializationException) {
    null
}
