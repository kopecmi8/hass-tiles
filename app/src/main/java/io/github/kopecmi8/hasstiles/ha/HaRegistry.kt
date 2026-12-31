package io.github.kopecmi8.hasstiles.ha

import android.util.Log
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.string
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * What the entity registry says about an entity beyond its state: whether Home Assistant files it
 * under configuration or diagnostics, or hides it. HA's own UI puts those out of the way; so does
 * the entity picker. [areaId] is the entity's area, its own or else its device's; [deviceId] its device.
 */
data class RegistryInfo(val category: String?, val hidden: Boolean, val areaId: String? = null, val deviceId: String? = null) {
    /** A config or diagnostic entity, or a hidden one. */
    val secondary: Boolean get() = category != null || hidden
}

/** An area (room) as Home Assistant has it, in the order HA lists them. */
data class Area(
    val id: String,
    val name: String,
    val icon: String? = null,
    /** The sensors the area's settings in Home Assistant pick for its temperature and humidity. */
    val temperatureSensor: String? = null,
    val humiditySensor: String? = null,
)

/** What [HaRegistry.load] found. Areas may be empty when HA didn't give them; entities never are. */
data class Registry(val entities: Map<String, RegistryInfo>, val areas: List<Area> = emptyList()) {
    /** The entities in [areaId]: those set to it and those whose device is. */
    fun entitiesIn(areaId: String): List<String> = entities.filterValues { it.areaId == areaId }.keys.toList()

    /** The other entities of [entityId]'s device; none for one without a device. */
    fun sameDevice(entityId: String): List<String> {
        val device = entities[entityId]?.deviceId ?: return emptyList()
        return entities.filter { (id, info) -> info.deviceId == device && id != entityId }.keys.toList()
    }
}

/**
 * The areas a vacuum can clean ([VacuumAreas.mapped]), in the order Home Assistant lists areas.
 * [configured] is false when the vacuum supports cleaning by area but nobody has matched its
 * segments to areas in Home Assistant yet: there is nothing to pick then.
 */
data class VacuumAreas(val mapped: List<Area>, val configured: Boolean)

/** A robot's battery: the sensor with its level and the one that is on while it charges, if there are such. */
data class BatteryEntities(val level: String?, val charging: String?)

/** One command's answer over the WebSocket: its result, or Home Assistant's error code. */
internal data class Answer(val result: JsonElement?, val error: String? = null)

object HaRegistry {
    private const val TAG = "HaRegistry"

    /**
     * Reads the registries over the WebSocket API: entities (`config/entity_registry/list_for_display`),
     * devices and areas, which non-admin users may all call too. Returns null if the entities can't
     * be read; callers then do without. Devices and areas are only for groups, so without them there
     * are just no areas.
     */
    suspend fun load(server: ServerSettings): Registry? {
        val results = ask(
            server,
            listOf("config/entity_registry/list_for_display", "config/device_registry/list", "config/area_registry/list")
                .map { type -> buildJsonObject { put("type", type) } },
        ) ?: return null
        val (entities, devices, areas) = results.map { it?.result }
        return (entities as? JsonObject)?.let { parse(it, devices as? JsonArray, areas as? JsonArray) }?.also { registry ->
            val infos = registry.entities.values
            Log.i(TAG, "Registry: ${infos.size} entities, ${infos.count { it.secondary }} config, diagnostic or hidden, ${registry.areas.size} areas")
        }
    }

    /** The states of all entities (`get_states`), for [HaRestClient.states]; null if they can't be read. */
    internal suspend fun states(server: ServerSettings): JsonArray? =
        // All of them at once can be megabytes, so they get longer.
        ask(server, listOf(buildJsonObject { put("type", "get_states") }), timeoutMs = 30_000)?.firstOrNull()?.result as? JsonArray

    /**
     * The areas [entityId], a vacuum, can clean: its entity registry entry (`config/entity_registry/get`,
     * open to non-admin users too) keeps which of its segments are in which area, under
     * `options.vacuum.area_mapping`, and the area registry has their names. Null if either can't
     * be read; a vacuum missing from the entity registry just has no mapping.
     */
    suspend fun vacuumAreas(server: ServerSettings, entityId: String): VacuumAreas? {
        val results = ask(
            server,
            listOf(
                buildJsonObject {
                    put("type", "config/entity_registry/get")
                    put("entity_id", entityId)
                },
                buildJsonObject { put("type", "config/area_registry/list") },
            ),
        ) ?: return null
        val (entry, areas) = results
        return vacuumAreasFrom(entry, areas)
    }

    /** [vacuumAreas] from the answers to its two commands. */
    internal fun vacuumAreasFrom(entry: Answer?, areas: Answer?): VacuumAreas? {
        val areaList = areas?.result as? JsonArray ?: return null
        val entryObject = entry?.result as? JsonObject
            ?: if (entry?.error == "not_found") JsonObject(emptyMap()) else return null
        return parseVacuumAreas(entryObject, areaList)
    }

    /**
     * The battery sensors of [entityId]'s device, found as Home Assistant's own dialogs do: by the
     * device and the sensors' class. Null if they can't be read; neither for one without a device.
     */
    suspend fun batteryEntities(server: ServerSettings, entityId: String): BatteryEntities? {
        val list = ask(server, listOf(buildJsonObject { put("type", "config/entity_registry/list_for_display") }))
            ?.firstOrNull()?.result as? JsonObject ?: return null
        val sensors = parse(list, null, null).sameDevice(entityId)
            .filter { it.startsWith("sensor.") || it.startsWith("binary_sensor.") }
        if (sensors.isEmpty()) return BatteryEntities(null, null)
        // The list doesn't say their class; their full entries do, and they are open to non-admin users too.
        val entries = ask(server, listOf(buildJsonObject {
            put("type", "config/entity_registry/get_entries")
            putJsonArray("entity_ids") { sensors.forEach { add(JsonPrimitive(it)) } }
        }))?.firstOrNull()?.result as? JsonObject ?: return null
        return parseBatteryEntities(entries)
    }

    /** [entries]: {entity_id: its extended registry entry, or null}. A class the user picked goes before the integration's. */
    internal fun parseBatteryEntities(entries: JsonObject): BatteryEntities {
        fun find(domain: String, deviceClass: String) = entries.entries.firstOrNull { (id, entry) ->
            id.startsWith("$domain.") &&
                (entry as? JsonObject)?.let { it.string("device_class") ?: it.string("original_device_class") } == deviceClass
        }?.key
        return BatteryEntities(find("sensor", "battery"), find("binary_sensor", "battery_charging"))
    }

    /**
     * Whether [entityId], an alarm, has a default code set in Home Assistant, which then uses it for
     * calls without one. The code itself stays there. Null if it can't be read.
     */
    suspend fun alarmHasDefaultCode(server: ServerSettings, entityId: String): Boolean? {
        val command = buildJsonObject {
            put("type", "config/entity_registry/get")
            put("entity_id", entityId)
        }
        return hasDefaultCode(ask(server, listOf(command))?.firstOrNull())
    }

    /** [alarmHasDefaultCode] from the answer; an alarm missing from the entity registry can't have one. */
    internal fun hasDefaultCode(entry: Answer?): Boolean? {
        val entity = entry?.result as? JsonObject ?: return if (entry?.error == "not_found") false else null
        val options = (entity["options"] as? JsonObject)?.get("alarm_control_panel") as? JsonObject
        return !options?.string("default_code").isNullOrEmpty()
    }

    /**
     * Sends [commands] over a WebSocket of its own and returns their answers in the same order;
     * null for one that got none, as when the connection drops partway (what did come is kept)
     * or the login fails (nothing came). Null in all when there's no address or it takes over [timeoutMs].
     */
    private suspend fun ask(
        server: ServerSettings,
        commands: List<JsonObject>,
        timeoutMs: Long = 10_000,
    ): List<Answer?>? = withTimeoutOrNull(timeoutMs) {
        if (commands.isEmpty()) return@withTimeoutOrNull emptyList()
        if (server.tokenRejected) return@withTimeoutOrNull null
        val baseUrl = runCatching { HaEndpoint.resolve(server) }.getOrNull() ?: return@withTimeoutOrNull null
        val results = mutableMapOf<Int, Answer>()
        val done = CompletableDeferred<Boolean>()
        val listener = object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val msg = runCatching { HaJson.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return
                when (msg.string("type")) {
                    "auth_required" -> webSocket.send(buildJsonObject {
                        put("type", "auth")
                        put("access_token", server.token)
                    }.toString())
                    "auth_ok" -> commands.forEachIndexed { index, command ->
                        webSocket.send(JsonObject(command + ("id" to JsonPrimitive(index + 1))).toString())
                    }
                    "auth_invalid" -> {
                        TokenRejection.report(server)
                        done.complete(false)
                    }
                    "result" -> {
                        val id = (msg["id"] as? JsonPrimitive)?.intOrNull ?: return
                        // An error answer counts as answered, with its code instead of a result.
                        val ok = (msg["success"] as? JsonPrimitive)?.booleanOrNull == true
                        val answer = if (ok) Answer(msg["result"]) else Answer(null, (msg["error"] as? JsonObject)?.string("code") ?: "")
                        synchronized(results) {
                            results[id] = answer
                            if (results.size == commands.size) done.complete(true)
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.i(TAG, "Registry not loaded: ${t.message}")
                done.complete(false)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                done.complete(false)
            }
        }
        val socket = HaHttp.openWebSocket(baseUrl, listener)
        try {
            done.await()
            synchronized(results) { commands.indices.map { results[it + 1] } }
        } finally {
            socket.close(1000, null)
        }
    }

    /**
     * [entry] is the vacuum's extended registry entry: {"options": {"vacuum": {"area_mapping":
     * {area_id: [segment ids], ...}}}}. Areas mapped to no segment, or since removed from Home
     * Assistant, are left out.
     */
    internal fun parseVacuumAreas(entry: JsonObject, areas: JsonArray): VacuumAreas {
        val mapping = ((entry["options"] as? JsonObject)?.get("vacuum") as? JsonObject)?.get("area_mapping") as? JsonObject
            ?: return VacuumAreas(emptyList(), configured = false)
        val withSegments = mapping.filterValues { (it as? JsonArray)?.isNotEmpty() == true }.keys
        val all = parseAreas(areas)
        return VacuumAreas(all.filter { it.id in withSegments }, configured = true)
    }

    /**
     * [entities] in the compact format: {"entity_categories": {"0": "config", ...}, "entities":
     * [{"ei": id, "ec": category index, "hb": hidden, "ai": area, "di": device}, ...]}. An entity
     * without an area of its own is in its device's, from [devices]: [{"id", "area_id",
     * "parent_device_id"}, ...]. A part of another device (Home Assistant 2026.9 and later) without
     * an area of its own is in that one's.
     */
    internal fun parse(entities: JsonObject, devices: JsonArray?, areas: JsonArray?): Registry {
        val categories = (entities["entity_categories"] as? JsonObject)
            ?.mapValues { (it.value as? JsonPrimitive)?.contentOrNull }
            .orEmpty()
        val devicesById = devices.orEmpty().mapNotNull { element ->
            (element as? JsonObject)?.let { device -> device.string("id")?.let { it to device } }
        }.toMap()
        fun deviceArea(id: String): String? {
            val device = devicesById[id] ?: return null
            return device.string("area_id") ?: device.string("parent_device_id")?.let(devicesById::get)?.string("area_id")
        }
        val infos = (entities["entities"] as? JsonArray).orEmpty().mapNotNull { element ->
            val entity = element as? JsonObject ?: return@mapNotNull null
            val id = entity.string("ei") ?: return@mapNotNull null
            val category = (entity["ec"] as? JsonPrimitive)?.intOrNull?.let { categories[it.toString()] }
            val hidden = (entity["hb"] as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.contentOrNull != null) } ?: false
            val device = entity.string("di")
            val area = entity.string("ai") ?: device?.let(::deviceArea)
            id to RegistryInfo(category, hidden, area, device)
        }.toMap()
        return Registry(infos, parseAreas(areas))
    }

    private fun parseAreas(areas: JsonArray?): List<Area> = areas.orEmpty().mapNotNull { element ->
        val area = element as? JsonObject ?: return@mapNotNull null
        val id = area.string("area_id") ?: return@mapNotNull null
        Area(
            id,
            area.string("name") ?: id,
            area.string("icon")?.takeIf { it.startsWith("mdi:") },
            temperatureSensor = area.string("temperature_entity_id"),
            humiditySensor = area.string("humidity_entity_id"),
        )
    }
}
