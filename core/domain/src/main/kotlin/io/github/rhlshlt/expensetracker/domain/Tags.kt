package io.github.rhlshlt.expensetracker.domain

private const val MAX_TAG_LENGTH = 30
private val spaces = Regex("\\s+")

/** Tidies a tag typed by the user: "  #Goa   Trip " becomes "Goa Trip". Null if nothing is left. */
fun cleanTag(input: String): String? =
    input.trim().trimStart('#').trim().replace(spaces, " ").take(MAX_TAG_LENGTH).trim().ifEmpty { null }

/** Adds [tag] unless it is already there. "goa" and "Goa" are the same tag. */
fun List<String>.withTag(tag: String): List<String> = if (hasTag(tag)) this else this + tag

fun List<String>.withoutTag(tag: String): List<String> = filterNot { it.equals(tag, ignoreCase = true) }

fun List<String>.hasTag(tag: String): Boolean = any { it.equals(tag, ignoreCase = true) }
