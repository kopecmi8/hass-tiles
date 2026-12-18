package io.github.kopecmi8.hasstiles.ha

import android.util.Log
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.string
import io.github.kopecmi8.hasstiles.data.webSocketUrl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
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
 * the entity picker.
 */
data class RegistryInfo(val category: String?, val hidden: Boolean) {
    /** A config or diagnostic entity, or a hidden one. */
    val secondary: Boolean get() = category != null || hidden
}

object HaRegistry {
    private const val TAG = "HaRegistry"

    /**
     * Reads the registry over the WebSocket API (`config/entity_registry/list_for_display`, which
     * non-admin users may call too). Returns null if that doesn't work; callers then do without.
     */
    suspend fun load(server: ServerSettings): Map<String, RegistryInfo>? = withTimeoutOrNull(10_000) {
        if (server.tokenRejected) return@withTimeoutOrNull null
        val baseUrl = runCatching { HaEndpoint.resolve(server) }.getOrNull() ?: return@withTimeoutOrNull null
        val result = CompletableDeferred<JsonObject?>()
        val listener = object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val msg = runCatching { HaJson.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return
                when (msg.string("type")) {
                    "auth_required" -> webSocket.send(buildJsonObject {
                        put("type", "auth")
                        put("access_token", server.token)
                    }.toString())
                    "auth_ok" -> webSocket.send(buildJsonObject {
                        put("id", 1)
                        put("type", "config/entity_registry/list_for_display")
                    }.toString())
                    "auth_invalid" -> {
                        TokenRejection.report(server)
                        result.complete(null)
                    }
                    "result" -> result.complete(msg["result"] as? JsonObject)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.i(TAG, "Registry not loaded: ${t.message}")
                result.complete(null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                result.complete(null)
            }
        }
        val socket = HaHttp.client.newWebSocket(Request.Builder().url(webSocketUrl(baseUrl)).build(), listener)
        try {
            result.await()?.let(::parse)
        } finally {
            socket.close(1000, null)
        }
    }

    /**
     * The compact format: {"entity_categories": {"0": "config", ...}, "entities": [{"ei": id,
     * "ec": category index, "hb": hidden}, ...]}.
     */
    private fun parse(result: JsonObject): Map<String, RegistryInfo> {
        val categories = (result["entity_categories"] as? JsonObject)
            ?.mapValues { (it.value as? JsonPrimitive)?.contentOrNull }
            .orEmpty()
        return (result["entities"] as? JsonArray).orEmpty().mapNotNull { element ->
            val entity = element as? JsonObject ?: return@mapNotNull null
            val id = entity.string("ei") ?: return@mapNotNull null
            val category = (entity["ec"] as? JsonPrimitive)?.intOrNull?.let { categories[it.toString()] }
            val hidden = (entity["hb"] as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.contentOrNull != null) } ?: false
            id to RegistryInfo(category, hidden)
        }.toMap().also { map ->
            Log.i(TAG, "Registry: ${map.size} entities, ${map.values.count { it.secondary }} config, diagnostic or hidden")
        }
    }
}
