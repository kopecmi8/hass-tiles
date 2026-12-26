package io.github.kopecmi8.hasstiles.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/** The state of one Home Assistant entity, as the widget needs it. */
@Serializable
data class EntityState(
    val entityId: String,
    val state: String,
    val attributes: JsonObject = JsonObject(emptyMap()),
    val lastChanged: String? = null,
    /**
     * What a thermostat's temperatures are in ("°C"). Home Assistant doesn't say so in its state, only
     * in its own settings; [StateRepository] fills it in.
     */
    val temperatureUnit: String? = null,
) {
    val domain: String get() = entityId.substringBefore('.')
    val friendlyName: String get() = attributes.string("friendly_name") ?: entityId
    val deviceClass: String? get() = attributes.string("device_class")
}

val HaJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }
fun JsonObject.intList(key: String): List<Int>? =
    (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.let { p -> p.intOrNull ?: p.doubleOrNull?.toInt() } }
