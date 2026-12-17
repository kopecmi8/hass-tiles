package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.data.EntityState
import java.text.Normalizer

// Entity search in the widget editor, kept free of Android and Compose so it can be unit tested.

/** The search words of [query]: folded like names, so "Obývák" and "obyvak" are the same. */
internal fun searchTokens(query: String): List<String> = query.fold().split(WHITESPACE).filter { it.isNotEmpty() }

/** Lowercase without diacritics, so "obyvak" finds "Obývák". */
private fun String.fold(): String =
    Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").trim()

private val WHITESPACE = Regex("\\s+")

/** An entity with its name and id prepared for matching. */
internal class SearchEntry(val entity: EntityState) {
    val name = entity.friendlyName.fold().replace(WHITESPACE, " ")
    val id = entity.entityId.lowercase().asIdWords()
}

/**
 * How well [entry] matches the search words, lower is better, null for no match. Every word has
 * to appear, in any order, in the name or the entity id; the exact name or entity id comes first,
 * then names matching the whole phrase.
 */
internal fun matchRank(entry: SearchEntry, tokens: List<String>): Int? {
    if (tokens.isEmpty()) return 0
    val name = entry.name
    val id = entry.id
    val phrase = tokens.joinToString(" ")
    return when {
        name == phrase || id == phrase.asIdWords() -> 0
        name.startsWith(phrase) -> 1
        name.contains(phrase) -> 2
        tokens.all { name.contains(it) } -> 3
        tokens.all { name.contains(it) || it.asIdWords().trim().let { w -> w.isNotEmpty() && id.contains(w) } } -> 4
        else -> null
    }
}

/** "light.bed_light" -> "light bed light", the form [SearchEntry.id] is kept in, so a pasted id matches. */
private fun String.asIdWords(): String = replace('_', ' ').replace('.', ' ')
