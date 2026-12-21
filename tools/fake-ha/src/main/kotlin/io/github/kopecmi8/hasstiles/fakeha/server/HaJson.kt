package io.github.kopecmi8.hasstiles.fakeha.server

import io.github.kopecmi8.hasstiles.fakeha.home.Area
import io.github.kopecmi8.hasstiles.fakeha.home.AreaMembers
import io.github.kopecmi8.hasstiles.fakeha.home.Device
import io.github.kopecmi8.hasstiles.fakeha.home.EntityState
import io.github.kopecmi8.hasstiles.fakeha.home.HistoryPoint
import io.github.kopecmi8.hasstiles.fakeha.home.RegistryEntry
import io.github.kopecmi8.hasstiles.fakeha.home.ServiceCall
import io.github.kopecmi8.hasstiles.fakeha.home.StateChange
import io.github.kopecmi8.hasstiles.fakeha.home.StatisticsRow
import io.github.kopecmi8.hasstiles.fakeha.home.isoTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Instant

/** The home's objects in the JSON shapes of Home Assistant's REST and WebSocket APIs. */
internal object HaJson {
    fun state(s: EntityState) = buildJsonObject {
        put("entity_id", s.entityId)
        put("state", s.state)
        put("attributes", s.attributes)
        put("last_changed", isoTime(s.lastChanged))
        put("last_updated", isoTime(s.lastUpdated))
        putJsonObject("context") {
            put("id", "fake")
            put("parent_id", JsonNull)
            put("user_id", JsonNull)
        }
    }

    fun states(states: List<EntityState>) = JsonArray(states.map(::state))

    /** A state the way subscribe_entities sends it: s = state, a = attributes, lc/lu = epoch seconds. */
    fun compressed(s: EntityState) = buildJsonObject {
        put("s", s.state)
        put("a", s.attributes)
        put("c", "fake")
        put("lc", seconds(s.lastChanged))
        put("lu", seconds(s.lastUpdated))
    }

    /** A change the way subscribe_entities sends it: "+" what is new, "-" the attributes that are gone. */
    fun diff(change: StateChange) = buildJsonObject {
        val (old, new) = change
        putJsonObject("+") {
            if (old.state != new.state) {
                put("s", new.state)
                put("lc", seconds(new.lastChanged))
            }
            val changed = new.attributes.filter { (k, v) -> old.attributes[k] != v }
            if (changed.isNotEmpty()) put("a", JsonObject(changed))
            put("lu", seconds(new.lastUpdated))
        }
        val removed = old.attributes.keys - new.attributes.keys
        if (removed.isNotEmpty()) putJsonObject("-") { putJsonArray("a") { removed.forEach { add(JsonPrimitive(it)) } } }
    }

    fun call(c: ServiceCall) = buildJsonObject {
        put("time", isoTime(c.time))
        put("domain", c.domain)
        put("service", c.service)
        putJsonArray("entity_ids") { c.entityIds.forEach { add(JsonPrimitive(it)) } }
        put("data", c.data)
    }

    fun history(entityId: String, points: List<HistoryPoint>) = buildJsonArray {
        points.forEachIndexed { i, p ->
            add(buildJsonObject {
                if (i == 0) put("entity_id", entityId)
                put("state", p.state)
                put("last_changed", isoTime(p.lastChanged))
            })
        }
    }

    fun statistics(rows: List<StatisticsRow>) = buildJsonArray {
        rows.forEach { r ->
            add(buildJsonObject {
                put("start", r.start.toEpochMilli())
                put("end", r.end.toEpochMilli())
                put("mean", r.mean)
                put("min", r.min)
                put("max", r.max)
            })
        }
    }

    private val CATEGORIES = listOf("config", "diagnostic")

    /** config/entity_registry/list_for_display: short keys, categories as indexes. */
    fun entityRegistryForDisplay(registry: Map<String, RegistryEntry>) = buildJsonObject {
        putJsonObject("entity_categories") { CATEGORIES.forEachIndexed { i, c -> put(i.toString(), c) } }
        putJsonArray("entities") {
            registry.forEach { (id, r) ->
                add(buildJsonObject {
                    put("ei", id)
                    r.areaId?.let { put("ai", it) }
                    r.deviceId?.let { put("di", it) }
                    CATEGORIES.indexOf(r.entityCategory).takeIf { it >= 0 }?.let { put("ec", it) }
                    if (r.hidden) put("hb", true)
                })
            }
        }
    }

    fun entityRegistryEntry(id: String, r: RegistryEntry) = buildJsonObject {
        put("entity_id", id)
        put("area_id", r.areaId)
        put("device_id", r.deviceId)
        put("entity_category", r.entityCategory)
        put("hidden_by", if (r.hidden) "user" else null)
        put("options", r.options ?: JsonObject(emptyMap()))
        put("platform", "fake")
        put("name", JsonNull)
    }

    fun device(d: Device) = JsonObject(
        mapOf("id" to JsonPrimitive(d.id), "name" to JsonPrimitive(d.name), "area_id" to (d.areaId?.let(::JsonPrimitive) ?: JsonNull)) + d.extra,
    )

    fun area(a: Area) = buildJsonObject { areaFields(a) }

    /** An area for config/area_registry/list. */
    fun areaRegistryEntry(a: Area) = buildJsonObject {
        areaFields(a)
        put("aliases", JsonArray(emptyList()))
        put("labels", JsonArray(emptyList()))
        put("picture", JsonNull)
    }

    fun areaMembers(a: AreaMembers) = buildJsonObject {
        areaFields(a.area)
        putJsonArray("members") { a.members.forEach { add(JsonPrimitive(it)) } }
    }

    private fun JsonObjectBuilder.areaFields(a: Area) {
        put("area_id", a.id)
        put("name", a.name)
        put("icon", a.icon)
        put("floor_id", a.floorId)
        put("temperature_entity_id", a.temperatureEntityId)
        put("humidity_entity_id", a.humidityEntityId)
    }

    private fun seconds(at: Instant) = at.toEpochMilli() / 1000.0

    fun message(text: String): JsonElement = buildJsonObject { put("message", text) }
}
