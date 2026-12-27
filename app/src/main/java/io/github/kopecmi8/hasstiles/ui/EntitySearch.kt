package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.ha.Registry
import java.text.Normalizer

// Entity search in the widget editor, kept free of Android and Compose so it can be unit tested.

/** The search words of [query]: folded like names, so "Obývák" and "obyvak" are the same. */
internal fun searchTokens(query: String): List<String> = query.fold().split(WHITESPACE).filter { it.isNotEmpty() }

/** Lowercase without diacritics, so "obyvak" finds "Obývák". */
private fun String.fold(): String =
    Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").trim()

private val WHITESPACE = Regex("\\s+")

/** An entity with its name, its id and the name of its [area], if it has one, prepared for matching. */
internal class SearchEntry(val entity: EntityState, area: String? = null) {
    val name = entity.friendlyName.fold().replace(WHITESPACE, " ")
    val id = entity.entityId.lowercase().asIdWords()
    val area = area?.fold().orEmpty()
}

/** [entities] prepared for matching, each with its area's name from [registry]. */
internal fun searchEntries(entities: Collection<EntityState>, registry: Registry): List<SearchEntry> {
    val areaNames = registry.areas.associate { it.id to it.name }
    return entities.map { SearchEntry(it, registry.entities[it.entityId]?.areaId?.let(areaNames::get)) }
}

/**
 * How well [entry] matches the search words, lower is better, null for no match. Every word has
 * to appear, in any order, in the name or the entity id; the exact name or entity id comes first,
 * then names matching the whole phrase. Last come those where a word is only the entity's area or
 * its type: "kitchen lights" finds the lights in the kitchen whatever they are called.
 */
internal fun matchRank(entry: SearchEntry, tokens: List<String>): Int? {
    if (tokens.isEmpty()) return 0
    val name = entry.name
    val id = entry.id
    val phrase = tokens.joinToString(" ")
    fun inNameOrId(word: String) =
        name.contains(word) || word.asIdWords().trim().let { it.isNotEmpty() && id.contains(it) }
    return when {
        name == phrase || id == phrase.asIdWords() -> 0
        name.startsWith(phrase) -> 1
        name.contains(phrase) -> 2
        tokens.all { name.contains(it) } -> 3
        tokens.all(::inNameOrId) -> 4
        tokens.all { inNameOrId(it) || entry.area.contains(it) || isTypeWord(it, entry.entity) } -> AREA_OR_TYPE
        else -> null
    }
}

/** "light.bed_light" -> "light bed light", the form [SearchEntry.id] is kept in, so a pasted id matches. */
private fun String.asIdWords(): String = replace('_', ' ').replace('.', ' ')

/** Whether a [matchRank] is only by the entity's area or type: such matches come after those by name or id. */
internal fun byAreaOrType(rank: Int): Boolean = rank == AREA_OR_TYPE

private const val AREA_OR_TYPE = 5

/**
 * Whether [word], folded, says what kind of entity [entity] is, in English or Czech. Three letters
 * are enough while typing ("sve" for "svetla"); past the stem only an ending may follow, or its
 * beginning, so "gateway" is no gate. Covers differ too much for one set of words: what a cover is
 * says its device class.
 */
private fun isTypeWord(word: String, entity: EntityState): Boolean {
    if (word.length < 3) return false
    val stems = TYPE_WORDS[entity.domain].orEmpty() +
        if (entity.domain == "cover") COVER_WORDS[entity.deviceClass].orEmpty() else emptyList()
    return stems.any { stem ->
        stem.startsWith(word) || (word.startsWith(stem) && ENDINGS.any { it.startsWith(word.substring(stem.length)) })
    }
}

/** English plurals and the endings of Czech nouns, folded. */
private val ENDINGS = listOf(
    "", "s", "es", "a", "e", "i", "o", "u", "y", "ou", "um", "em", "im", "am", "ech", "ich", "ach", "ami", "emi", "mi", "ch",
)

/**
 * The stems of everyday words for a domain's entities, folded; those that change inside
 * ("svetlo", "svetel") are there twice. The domain itself matches as a part of the id.
 */
private val TYPE_WORDS: Map<String, List<String>> = mapOf(
    "light" to listOf("light", "lamp", "bulb", "svetl", "svetel", "lampick", "lampicek", "zarovk", "zarovek"),
    "switch" to listOf("switch", "outlet", "socket", "plug", "zasuvk", "zasuvek", "vypinac", "spinac"),
    "input_boolean" to listOf("toggle", "helper", "prepinac", "pomocnik"),
    "fan" to listOf("fan", "ventilator", "vetrak"),
    "climate" to listOf("climate", "thermostat", "heating", "klim", "klimatizac", "termostat", "topeni", "hlavic"),
    "humidifier" to listOf("humidifier", "zvlhcovac", "odvlhcovac"),
    "water_heater" to listOf("boiler", "bojler", "ohrivac"),
    "cover" to listOf("cover"),
    "valve" to listOf("valve", "ventil"),
    "lock" to listOf("lock", "zamek", "zamk", "zamc"),
    "alarm_control_panel" to listOf("alarm", "zabezpecen"),
    "siren" to listOf("siren"),
    "media_player" to listOf("player", "speaker", "television", "televiz", "televizor", "prehravac", "reproduktor"),
    "vacuum" to listOf("vacuum", "robot", "vysavac"),
    "lawn_mower" to listOf("mower", "robot", "sekack", "sekacek"),
    "scene" to listOf("scene", "scen"),
    "script" to listOf("script", "skript"),
    "automation" to listOf("automation", "automatizac"),
    "button" to listOf("button", "tlacitk", "tlacitek"),
    "input_button" to listOf("button", "tlacitk", "tlacitek"),
    "sensor" to listOf("sensor", "senzor", "cidl", "cidel"),
    "binary_sensor" to listOf("sensor", "senzor", "cidl", "cidel"),
    "person" to listOf("person", "people", "osob"),
    "camera" to listOf("camera", "kamer"),
    "weather" to listOf("weather", "pocasi"),
    "update" to listOf("update", "aktualizac"),
)

/** As [TYPE_WORDS], for a cover by its device class. */
private val COVER_WORDS: Map<String, List<String>> = mapOf(
    "awning" to listOf("awning", "markyz"),
    "blind" to listOf("blind", "zaluzi"),
    "curtain" to listOf("curtain", "zaves"),
    "door" to listOf("door", "dver"),
    "garage" to listOf("garage", "garaz", "vrat"),
    "gate" to listOf("gate", "bran", "vrat"),
    "shade" to listOf("shade", "rolet"),
    "shutter" to listOf("shutter", "rolet"),
    "window" to listOf("window", "okn"),
)
