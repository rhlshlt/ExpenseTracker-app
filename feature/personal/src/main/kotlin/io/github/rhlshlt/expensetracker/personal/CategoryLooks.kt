package io.github.rhlshlt.expensetracker.personal

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.core.graphics.toColorInt
import io.github.rhlshlt.expensetracker.domain.Category
import io.github.rhlshlt.expensetracker.ui.R as UiR

@Composable
fun categoryName(category: Category): String =
    builtInNames[category.id]?.let { stringResource(it) } ?: category.name

/** For texts outside the screens, such as notifications. */
fun categoryName(context: Context, category: Category): String =
    builtInNames[category.id]?.let { context.getString(it) } ?: category.name

/** An icon added by a newer version of the app falls back to the plain one. */
@DrawableRes
fun categoryIcon(icon: String): Int = categoryIcons[icon] ?: UiR.drawable.ic_cat_other

internal fun categoryColor(color: String): Color = Color(color.toColorInt())

/** The names are saved with categories, so they must not change. */
internal val categoryIcons: Map<String, Int> = linkedMapOf(
    "food" to UiR.drawable.ic_cat_food,
    "coffee" to UiR.drawable.ic_cat_coffee,
    "groceries" to UiR.drawable.ic_cat_groceries,
    "shopping" to UiR.drawable.ic_cat_shopping,
    "transport" to UiR.drawable.ic_cat_transport,
    "bus" to UiR.drawable.ic_cat_bus,
    "fuel" to UiR.drawable.ic_cat_fuel,
    "travel" to UiR.drawable.ic_cat_travel,
    "rent" to UiR.drawable.ic_cat_rent,
    "bills" to UiR.drawable.ic_cat_bills,
    "phone" to UiR.drawable.ic_cat_phone,
    "repairs" to UiR.drawable.ic_cat_repairs,
    "laundry" to UiR.drawable.ic_cat_laundry,
    "insurance" to UiR.drawable.ic_cat_insurance,
    "health" to UiR.drawable.ic_cat_health,
    "fitness" to UiR.drawable.ic_cat_fitness,
    "beauty" to UiR.drawable.ic_cat_beauty,
    "family" to UiR.drawable.ic_cat_family,
    "children" to UiR.drawable.ic_cat_children,
    "pets" to UiR.drawable.ic_cat_pets,
    "gift" to UiR.drawable.ic_cat_gift,
    "donation" to UiR.drawable.ic_cat_donation,
    "entertainment" to UiR.drawable.ic_cat_entertainment,
    "games" to UiR.drawable.ic_cat_games,
    "music" to UiR.drawable.ic_cat_music,
    "education" to UiR.drawable.ic_cat_education,
    "work" to UiR.drawable.ic_cat_work,
    "salary" to UiR.drawable.ic_cat_salary,
    "other_income" to UiR.drawable.ic_cat_other_income,
    "other" to UiR.drawable.ic_cat_other,
)

/** All dark enough for a white icon to stand out. */
internal val categoryColors = listOf(
    "#B3541E",
    "#A66A00",
    "#3D7A37",
    "#2F7D4F",
    "#0F7C8A",
    "#2B6CB0",
    "#4C5FD5",
    "#8A4FBF",
    "#B83280",
    "#9C4668",
    "#C0392B",
    "#7A5C3E",
    "#5F6B6D",
)

private val builtInNames = mapOf(
    "system:food" to R.string.category_food,
    "system:groceries" to R.string.category_groceries,
    "system:transport" to R.string.category_transport,
    "system:shopping" to R.string.category_shopping,
    "system:rent" to R.string.category_rent,
    "system:bills" to R.string.category_bills,
    "system:health" to R.string.category_health,
    "system:entertainment" to R.string.category_entertainment,
    "system:travel" to R.string.category_travel,
    "system:education" to R.string.category_education,
    "system:family" to R.string.category_family,
    "system:other" to R.string.category_other,
    "system:salary" to R.string.category_salary,
    "system:other_income" to R.string.category_other_income,
)
