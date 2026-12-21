package io.github.rhlshlt.expensetracker.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.Junction
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import java.util.Locale
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tags")
internal data class TagEntity(
    @PrimaryKey val id: String,
    val name: String,
)

@Entity(
    tableName = "transaction_tags",
    primaryKeys = ["transaction_id", "tag_id"],
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transaction_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("tag_id", name = "idx_transaction_tags_tag")],
)
internal data class TransactionTagEntity(
    @ColumnInfo(name = "transaction_id") val transactionId: String,
    @ColumnInfo(name = "tag_id") val tagId: String,
)

internal data class TransactionWithTags(
    @Embedded val transaction: TransactionEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = TransactionTagEntity::class,
            parentColumn = "transaction_id",
            entityColumn = "tag_id",
        ),
    )
    val tags: List<TagEntity>,
)

@Dao
internal interface TagDao {
    /** Tags in use, most used first. */
    @Query(
        """
        SELECT g.name FROM tags g
        JOIN transaction_tags u ON u.tag_id = g.id
        JOIN transactions t ON t.id = u.transaction_id
        WHERE t.deleted_at IS NULL
        GROUP BY g.id
        ORDER BY COUNT(*) DESC, g.name
        """,
    )
    fun observeNames(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMissing(tags: List<TagEntity>)

    @Query("DELETE FROM transaction_tags WHERE transaction_id = :transactionId")
    suspend fun clear(transactionId: String)

    @Insert
    suspend fun attach(links: List<TransactionTagEntity>)
}

/**
 * The ID is calculated from the name, so the same tag made on two offline phones is one tag after
 * they sync, and "goa" and "Goa" are never two different tags.
 */
internal fun tagEntity(name: String) = TagEntity(
    id = stableId("tag:${name.lowercase(Locale.ROOT)}"),
    name = name,
)
