package io.github.kopecmi8.hasstiles.ha

import android.util.Log
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.string
import io.github.kopecmi8.hasstiles.data.webSocketUrl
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
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * What the entity registry says about an entity beyond its state: whether Home Assistant files it
 * under configuration or diagnostics, or hides it. HA's own UI puts those out of the way; so does
 * the entity picker. [areaId] is the entity's area, its own or else its device's.
 */
data class RegistryInfo(val category: String?, val hidden: Boolean, val areaId: String? = null) {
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
}

object HaRegistry {
    private const val TAG = "HaRegistry"

    private const val ENTITIES = 1
    private const val DEVICES = 2
    private const val AREAS = 3

    /**
     * Reads the registries over the WebSocket API: entities (`config/entity_registry/list_for_display`),
     * devices and areas, which non-admin users may all call too. Returns null if the entities can't
     * be read; callers then do without. Devices and areas are only for rooms, so without them there
     * are just no areas.
     */
    suspend fun load(server: ServerSettings): Registry? = withTimeoutOrNull(10_000) {
        if (server.tokenRejected) return@withTimeoutOrNull null
        val baseUrl = runCatching { HaEndpoint.resolve(server) }.getOrNull() ?: return@withTimeoutOrNull null
        val results = mutableMapOf<Int, JsonElement?>()
        val done = CompletableDeferred<Boolean>()
        val listener = object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val msg = runCatching { HaJson.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return
                when (msg.string("type")) {
                    "auth_required" -> webSocket.send(buildJsonObject {
                        put("type", "auth")
                        put("access_token", server.token)
                    }.toString())
                    "auth_ok" -> {
                        mapOf(
                            ENTITIES to "config/entity_registry/list_for_display",
                            DEVICES to "config/device_registry/list",
                            AREAS to "config/area_registry/list",
                        ).forEach { (id, type) ->
                            webSocket.send(buildJsonObject {
                                put("id", id)
                                put("type", type)
                            }.toString())
                        }
                    }
                    "auth_invalid" -> {
                        TokenRejection.report(server)
                        done.complete(false)
                    }
                    "result" -> {
                        val id = (msg["id"] as? JsonPrimitive)?.intOrNull ?: return
                        // An error answer counts as answered, with nothing in it.
                        val ok = (msg["success"] as? JsonPrimitive)?.booleanOrNull == true
                        synchronized(results) {
                            results[id] = if (ok) msg["result"] else null
                            if (results.size == 3) done.complete(true)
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
        val socket = HaHttp.client.newWebSocket(Request.Builder().url(webSocketUrl(baseUrl)).build(), listener)
        try {
            done.await()
            val (entities, devices, areas) = synchronized(results) {
                Triple(results[ENTITIES] as? JsonObject, results[DEVICES] as? JsonArray, results[AREAS] as? JsonArray)
            }
            entities?.let { parse(it, devices, areas) }?.also { registry ->
                val infos = registry.entities.values
                Log.i(TAG, "Registry: ${infos.size} entities, ${infos.count { it.secondary }} config, diagnostic or hidden, ${registry.areas.size} areas")
            }
        } finally {
            socket.close(1000, null)
        }
    }

    /**
     * [entities] in the compact format: {"entity_categories": {"0": "config", ...}, "entities":
     * [{"ei": id, "ec": category index, "hb": hidden, "ai": area, "di": device}, ...]}. An entity
     * without an area of its own is in its device's, from [devices]: [{"id", "area_id"}, ...].
     */
    internal fun parse(entities: JsonObject, devices: JsonArray?, areas: JsonArray?): Registry {
        val categories = (entities["entity_categories"] as? JsonObject)
            ?.mapValues { (it.value as? JsonPrimitive)?.contentOrNull }
            .orEmpty()
        val deviceAreas = devices.orEmpty().mapNotNull { element ->
            val device = element as? JsonObject ?: return@mapNotNull null
            val id = device.string("id") ?: return@mapNotNull null
            device.string("area_id")?.let { id to it }
        }.toMap()
        val infos = (entities["entities"] as? JsonArray).orEmpty().mapNotNull { element ->
            val entity = element as? JsonObject ?: return@mapNotNull null
            val id = entity.string("ei") ?: return@mapNotNull null
            val category = (entity["ec"] as? JsonPrimitive)?.intOrNull?.let { categories[it.toString()] }
            val hidden = (entity["hb"] as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.contentOrNull != null) } ?: false
            val area = entity.string("ai") ?: entity.string("di")?.let(deviceAreas::get)
            id to RegistryInfo(category, hidden, area)
        }.toMap()
        val areaList = areas.orEmpty().mapNotNull { element ->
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
        return Registry(infos, areaList)
    }
}
