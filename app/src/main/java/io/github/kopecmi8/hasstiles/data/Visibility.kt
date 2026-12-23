package io.github.kopecmi8.hasstiles.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

/**
 * When an item (or a group's member) shows: every condition of its list has to hold, as with Home
 * Assistant's card visibility; an empty list shows it always. Only what a widget can follow live
 * is here: an entity's state and whether the app reaches Home Assistant at home. Anything more (a
 * time, OR, a template) is a helper in Home Assistant whose state a [StateCondition] looks at.
 *
 * Saved in Home Assistant's shape, the kind under `condition`. A kind this version doesn't know
 * (saved by a newer one, before a downgrade) is kept as it was ([UnknownCondition]) and holds, so
 * the item shows rather than goes missing, and saving the widget here doesn't lose the condition.
 */
@Serializable(with = VisibilityConditionSerializer::class)
sealed interface VisibilityCondition {
    /** The entities whose state this condition looks at: the live connection has to follow them. */
    val entityIds: List<String> get() = emptyList()

    /**
     * Whether this holds, with the entities' [states] as last known and [home] whether Home
     * Assistant is reached at its home address (null while not known). What isn't known yet holds:
     * a widget shows everything rather than nothing before its first states arrive.
     */
    fun isMet(states: Map<String, EntityState>, home: Boolean?): Boolean
}

/**
 * [entity] (or its [attribute]) is one of [state], and none of [stateNot]; an empty list doesn't
 * count. Values are compared regardless of case ([sameValue]). `unavailable` and `unknown` are states like any other, as in Home Assistant: "is on"
 * doesn't hold for them, "is not off" does. An attribute the entity doesn't have is no value: it
 * is none of [state], and none of [stateNot] either.
 */
@Serializable
data class StateCondition(
    val entity: String,
    val attribute: String? = null,
    val state: List<String> = emptyList(),
    val stateNot: List<String> = emptyList(),
) : VisibilityCondition {
    override val entityIds: List<String> get() = listOf(entity)

    override fun isMet(states: Map<String, EntityState>, home: Boolean?): Boolean {
        val known = states[entity] ?: return true
        val value = if (attribute == null) known.state else known.attributes.valueText(attribute)
        if (state.isNotEmpty() && state.none { sameValue(it, value) }) return false
        if (stateNot.any { sameValue(it, value) }) return false
        return true
    }
}

/** The app reaches Home Assistant at its home address ([home]), or at the away one. */
@Serializable
data class ConnectionCondition(val home: Boolean) : VisibilityCondition {
    override fun isMet(states: Map<String, EntityState>, home: Boolean?): Boolean = home == null || home == this.home
}

/** A condition of a kind this version doesn't know, kept as it was saved; it always holds. */
data class UnknownCondition(val saved: JsonObject) : VisibilityCondition {
    override fun isMet(states: Map<String, EntityState>, home: Boolean?): Boolean = true
}

/** Whether every condition of this list holds; see [VisibilityCondition.isMet]. */
fun List<VisibilityCondition>.allMet(states: Map<String, EntityState>, home: Boolean?): Boolean =
    all { it.isMet(states, home) }

/**
 * An attribute's value as text, as it is compared and offered: a string or number as such (a whole
 * number without ".0"), a list or object as its JSON; null when the entity has no such attribute.
 */
fun JsonObject.valueText(key: String): String? {
    val value = this[key] ?: return null
    if (value !is JsonPrimitive) return value.toString()
    val number = if (value.isString) null else value.doubleOrNull
    return when {
        number != null && number % 1.0 == 0.0 && kotlin.math.abs(number) < 1e15 -> number.toLong().toString()
        else -> value.contentOrNull
    }
}

/**
 * Whether [value] is [wanted]: regardless of case, since the app shows states translated and
 * capitalized ("Idle" for `idle`) and a value typed from that should match; "21" and "21.0" are the
 * same number.
 */
internal fun sameValue(wanted: String, value: String?): Boolean {
    if (value == null) return false
    if (wanted.equals(value, ignoreCase = true)) return true
    val a = wanted.toDoubleOrNull() ?: return false
    val b = value.toDoubleOrNull() ?: return false
    return a == b
}

private const val KIND = "condition"

/** Reads and writes a [VisibilityCondition] with its kind under [KIND], as Home Assistant does. */
internal object VisibilityConditionSerializer : KSerializer<VisibilityCondition> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("VisibilityCondition")

    override fun deserialize(decoder: Decoder): VisibilityCondition {
        val input = decoder as? JsonDecoder ?: throw SerializationException("Visibility conditions are saved as JSON")
        val saved = input.decodeJsonElement().jsonObject
        val kind = (saved[KIND] as? JsonPrimitive)?.contentOrNull
        val withoutKind = JsonObject(saved - KIND)
        return runCatching {
            when (kind) {
                "state" -> input.json.decodeFromJsonElement(StateCondition.serializer(), withoutKind)
                "connection" -> input.json.decodeFromJsonElement(ConnectionCondition.serializer(), withoutKind)
                else -> null
            }
        }.getOrNull() ?: UnknownCondition(saved)
    }

    override fun serialize(encoder: Encoder, value: VisibilityCondition) {
        val output = encoder as? JsonEncoder ?: throw SerializationException("Visibility conditions are saved as JSON")
        val element = when (value) {
            is StateCondition -> withKind("state", output.json.encodeToJsonElement(StateCondition.serializer(), value).jsonObject)
            is ConnectionCondition -> withKind("connection", output.json.encodeToJsonElement(ConnectionCondition.serializer(), value).jsonObject)
            is UnknownCondition -> value.saved
        }
        output.encodeJsonElement(element)
    }

    private fun withKind(kind: String, fields: JsonObject) = JsonObject(mapOf(KIND to JsonPrimitive(kind)) + fields)
}
