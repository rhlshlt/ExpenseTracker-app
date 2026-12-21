package io.github.rhlshlt.expensetracker.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** See docs/sql/local-schema.sql, which is the reference for every table. */
@Entity(tableName = "categories")
@Serializable
internal data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** "expense" or "income". */
    val kind: String,
    val icon: String,
    val color: String,
    @ColumnInfo(name = "is_system", defaultValue = "0") val isSystem: Boolean,
    @ColumnInfo(name = "sort_order", defaultValue = "0") val sortOrder: Int,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "archived_at") val archivedAt: Long? = null,
)

@Dao
internal interface CategoryDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMissing(categories: List<CategoryEntity>)

    @Query("SELECT * FROM categories ORDER BY sort_order")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun find(id: String): CategoryEntity?

    @Query("SELECT COALESCE(MAX(sort_order) + 1, 0) FROM categories")
    suspend fun nextSortOrder(): Int

    @Upsert
    suspend fun save(category: CategoryEntity)

    @Query("UPDATE categories SET archived_at = :now, updated_at = :now WHERE id = :id AND is_system = 0")
    suspend fun archive(id: String, now: Long)
}

/**
 * Categories every phone starts with.
 *
 * The IDs are sent to other group members, so they must never be changed or reused. The names
 * are English fallbacks; screens show a translated name based on the ID.
 */
internal val builtInCategories: List<CategoryEntity> = listOf(
    expense("food", "Food", "#B3541E"),
    expense("groceries", "Groceries", "#3D7A37"),
    expense("transport", "Transport", "#2B6CB0"),
    expense("shopping", "Shopping", "#8A4FBF"),
    expense("rent", "Rent", "#7A5C3E"),
    expense("bills", "Bills", "#A66A00"),
    expense("health", "Health", "#C0392B"),
    expense("entertainment", "Entertainment", "#B83280"),
    expense("travel", "Travel", "#0F7C8A"),
    expense("education", "Education", "#4C5FD5"),
    expense("family", "Family", "#9C4668"),
    expense("other", "Other", "#5F6B6D"),
    income("salary", "Salary", "#2F7D4F"),
    income("other_income", "Other income", "#5F6B6D"),
).mapIndexed { index, category -> category.copy(sortOrder = index) }

private fun expense(id: String, name: String, color: String) = builtIn(id, name, "expense", color)

private fun income(id: String, name: String, color: String) = builtIn(id, name, "income", color)

private fun builtIn(id: String, name: String, kind: String, color: String) = CategoryEntity(
    id = "system:$id",
    name = name,
    kind = kind,
    icon = id,
    color = color,
    isSystem = true,
    sortOrder = 0,
    updatedAt = 0,
)
