package io.github.kopecmi8.hasstiles.fakeha.home

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** An area as the area registry has it; [temperatureEntityId] and [humidityEntityId] feed group headers. */
data class Area(
    val id: String,
    val name: String,
    val icon: String? = null,
    val floorId: String? = null,
    val temperatureEntityId: String? = null,
    val humidityEntityId: String? = null,
)

/** A device; its [areaId] is the area of its entities that have none of their own. [extra] keys are passed through. */
data class Device(val id: String, val name: String, val areaId: String?, val extra: JsonObject = JsonObject(emptyMap()))

/** What the entity registry knows of an entity. [options] holds e.g. the vacuum's area mapping. */
data class RegistryEntry(
    val areaId: String? = null,
    val deviceId: String? = null,
    val entityCategory: String? = null,
    val hidden: Boolean = false,
    val options: JsonObject? = null,
)

/** How an entity's history is drawn: a daily wave [amplitude] either side, or no history when [recorded] is false. */
data class HistoryShape(val recorded: Boolean = true, val amplitude: Double? = null)

data class ScenarioEntity(
    val entityId: String,
    val state: String,
    val attributes: JsonObject,
    val registry: RegistryEntry,
    val history: HistoryShape,
    /** The code an alarm wants. Home Assistant never tells it, so it is in no answer of the fake. */
    val alarmCode: String? = null,
)

/** The home a fake starts with: config, areas, devices and entities. See tools/fake-ha/README.md for the file format. */
data class Scenario(
    val config: JsonObject,
    val areas: List<Area>,
    val devices: List<Device>,
    val entities: List<ScenarioEntity>,
) {
    /** This home with its areas, devices, entities and what is playing called as [name] gives it, e.g. in another language. */
    fun renamed(name: (String) -> String): Scenario = copy(
        areas = areas.map { it.copy(name = name(it.name)) },
        devices = devices.map { it.copy(name = name(it.name)) },
        entities = entities.map { e ->
            val texts = listOf("friendly_name", "media_title").mapNotNull { key -> e.attributes.string(key)?.let { key to JsonPrimitive(name(it)) } }
            e.copy(attributes = JsonObject(e.attributes + texts))
        },
    )

    companion object {
        fun parse(text: String): Scenario {
            val root = Json.parseToJsonElement(text).jsonObject
            return Scenario(
                config = root.obj("config") ?: JsonObject(emptyMap()),
                areas = root.list("areas").map { a ->
                    Area(
                        id = a.string("area_id") ?: error("an area without area_id"),
                        name = a.string("name") ?: a.string("area_id")!!,
                        icon = a.string("icon"),
                        floorId = a.string("floor_id"),
                        temperatureEntityId = a.string("temperature_entity_id"),
                        humidityEntityId = a.string("humidity_entity_id"),
                    )
                },
                devices = root.list("devices").map { d ->
                    val id = d.string("id") ?: error("a device without id")
                    Device(id, d.string("name") ?: id, d.string("area_id"), JsonObject(d - setOf("id", "name", "area_id")))
                },
                entities = root.list("entities").map { e ->
                    val history = e["history"]
                    ScenarioEntity(
                        entityId = e.string("entity_id") ?: error("an entity without entity_id"),
                        state = (e["state"] as? JsonPrimitive)?.contentOrNull ?: "unknown",
                        attributes = e.obj("attributes") ?: JsonObject(emptyMap()),
                        registry = RegistryEntry(
                            areaId = e.string("area_id"),
                            deviceId = e.string("device_id"),
                            entityCategory = e.string("entity_category"),
                            hidden = (e["hidden"] as? JsonPrimitive)?.booleanOrNull == true,
                            options = e.obj("options"),
                        ),
                        history = when {
                            history is JsonPrimitive && history.booleanOrNull == false -> HistoryShape(recorded = false)
                            history is JsonObject -> HistoryShape(amplitude = history.number("amplitude"))
                            else -> HistoryShape()
                        },
                        alarmCode = e.string("alarm_code"),
                    )
                },
            )
        }
    }
}

internal fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonObject.number(key: String): Double? = this[key].number()

internal fun JsonElement?.number(): Double? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull && !it.isString }?.content?.toDoubleOrNull()

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.list(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().map { it.jsonObject }
