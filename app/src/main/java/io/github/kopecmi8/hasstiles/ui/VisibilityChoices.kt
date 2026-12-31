package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.valueText
import io.github.kopecmi8.hasstiles.ha.Registry
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// What the visibility editor offers, kept free of Android and Compose so it can be unit tested.

/** States an entity of each domain can have, offered as values even when it isn't in them now. */
private val DOMAIN_STATES = mapOf(
    "person" to listOf("home", "not_home"),
    "device_tracker" to listOf("home", "not_home"),
    "binary_sensor" to listOf("on", "off"),
    "light" to listOf("on", "off"),
    "switch" to listOf("on", "off"),
    "fan" to listOf("on", "off"),
    "input_boolean" to listOf("on", "off"),
    "automation" to listOf("on", "off"),
    "schedule" to listOf("on", "off"),
    "siren" to listOf("on", "off"),
    "humidifier" to listOf("on", "off"),
    "remote" to listOf("on", "off"),
    "cover" to listOf("open", "closed", "opening", "closing"),
    "valve" to listOf("open", "closed", "opening", "closing"),
    "lock" to listOf("locked", "unlocked", "open", "jammed"),
    "alarm_control_panel" to listOf(
        "disarmed", "armed_home", "armed_away", "armed_night", "armed_vacation", "arming", "pending", "triggered",
    ),
    "media_player" to listOf("off", "on", "idle", "playing", "paused"),
    "vacuum" to listOf("cleaning", "docked", "idle", "paused", "returning", "error"),
    "lawn_mower" to listOf("mowing", "docked", "idle", "paused", "returning", "error"),
    "sun" to listOf("above_horizon", "below_horizon"),
    "timer" to listOf("idle", "active", "paused"),
)

/**
 * The values to offer for [entity]'s state: what it is now, the options of a select, the modes of a
 * thermostat, the states its domain has (a person also the names of the zones in [all], which is
 * what HA shows while it is in one), and `unavailable`.
 */
internal fun stateChoices(entity: EntityState?, entityId: String, all: Collection<EntityState>): List<String> {
    val domain = entityId.substringBefore('.')
    val attributes = entity?.attributes
    val listed = sequence {
        entity?.state?.let { yield(it) }
        yieldAll(attributes?.strings("options").orEmpty())
        if (domain == "climate") yieldAll(attributes?.strings("hvac_modes").orEmpty())
        yieldAll(DOMAIN_STATES[domain].orEmpty())
        if (domain == "person" || domain == "device_tracker") {
            yieldAll(all.filter { it.domain == "zone" && it.entityId != "zone.home" }.map { it.friendlyName }.sorted())
        }
        yield("unavailable")
    }
    return listed.filter { it.isNotBlank() }.distinct().toList()
}

/** Attributes that say nothing about what the entity is doing, so not offered to show by. */
private val HIDDEN_ATTRIBUTES = setOf(
    "friendly_name", "icon", "entity_picture", "supported_features", "attribution", "device_class",
    "unit_of_measurement", "state_class", "options", "editable", "restored", "id", "user_id",
    "supported_color_modes", "min_color_temp_kelvin", "max_color_temp_kelvin", "min_mireds", "max_mireds",
    "entity_id",
)

/**
 * The attributes of [entity] a condition can look at, by name: not lists (what the entity can do,
 * like its modes), nor limits and steps of its settings, which don't change.
 */
internal fun attributeChoices(entity: EntityState?): List<String> {
    val attributes = entity?.attributes ?: return emptyList()
    return attributes.keys
        .filter { it !in HIDDEN_ATTRIBUTES && attributes[it] !is JsonArray }
        .filterNot { it.startsWith("min_") || it.startsWith("max_") || it.endsWith("_step") }
        .sorted()
}

/** Values attributes can have that the entity doesn't list, offered besides what it is now. */
private val ATTRIBUTE_VALUES = mapOf(
    "hvac_action" to listOf("off", "idle", "heating", "cooling", "drying", "fan", "preheating", "defrosting"),
)

/** The values to offer for [entity]'s [attribute]: what it is now and, for a mode, the modes it has. */
internal fun attributeValueChoices(entity: EntityState?, attribute: String): List<String> {
    val attributes = entity?.attributes ?: return emptyList()
    return listOfNotNull(attributes.valueText(attribute))
        .plus(attributes.strings(attribute.removeSuffix("_mode") + "_modes").orEmpty())
        .plus(attributes.strings(attribute + "s").orEmpty())
        .plus(ATTRIBUTE_VALUES[attribute].orEmpty())
        .filter { it.isNotBlank() }
        .distinct()
}

private fun kotlinx.serialization.json.JsonObject.strings(key: String): List<String>? =
    (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

/**
 * The entities to pick a condition's entity from, best first for [query]: people, zones' and
 * helpers' kinds of things matter more here than in the widget. Those whose state is only when
 * they were last used ([NO_CONDITION_DOMAINS]) aren't offered; a condition saved on one still works.
 */
internal fun conditionCandidates(
    all: Collection<EntityState>,
    query: String,
    registry: Registry = Registry(emptyMap()),
    limit: Int = Int.MAX_VALUE,
): List<EntityState> {
    val tokens = searchTokens(query)
    return searchEntries(all.filter { it.domain !in NO_CONDITION_DOMAINS }, registry).asSequence()
        .mapNotNull { entry -> matchRank(entry, tokens)?.let { entry.entity to it } }
        .sortedWith(
            compareBy(
                { (_, rank) -> byAreaOrType(rank) },
                { (entity, _) -> if (entity.domain in PREFERRED_CONDITION_DOMAINS) 0 else 1 },
                { (_, rank) -> rank },
                { (entity, _) -> entity.friendlyName.lowercase() },
            )
        )
        .map { it.first }
        .take(limit)
        .toList()
}

/**
 * Kinds of entity whose state is only the time they were last pressed, run or spoken through (a
 * button, a scene, an event, an image, a notification or AI service): nothing to show a widget by.
 * Scripts stay, theirs is whether they run; and dates and times, for conditions to come.
 */
private val NO_CONDITION_DOMAINS = setOf(
    "button", "input_button", "scene", "event", "notify", "image", "tts", "stt", "wake_word", "conversation",
    "ai_task",
)

/** What a widget is most often shown by: who is home, helpers, schedules, the alarm, the sun. */
private val PREFERRED_CONDITION_DOMAINS = setOf(
    "person", "input_boolean", "input_select", "schedule", "binary_sensor", "alarm_control_panel", "sun",
)
