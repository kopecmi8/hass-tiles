package io.github.kopecmi8.hasstiles.ha

import android.util.Log
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.double
import io.github.kopecmi8.hasstiles.data.string
import io.github.kopecmi8.hasstiles.data.webSocketUrl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime

/** One point of a sensor's history: its value at [time] (epoch ms), or a period's mean with its range. */
data class HistoryPoint(val time: Long, val value: Double, val min: Double? = null, val max: Double? = null)

/**
 * A numeric sensor's past, the way Home Assistant's own graphs get it: recorded states for short
 * periods, long-term statistics (hourly mean, min and max) for longer ones. Statistics are much
 * smaller, but only sensors with a state_class have them.
 */
object HaHistory {
    private const val TAG = "HaHistory"

    /** Recorded states between [start] and [end], non-numeric ones (unavailable, unknown) left out. */
    suspend fun states(server: ServerSettings, entityId: String, start: Instant, end: Instant): List<HistoryPoint> =
        HaRestClient(server).history(entityId, start, end).mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            val value = o.string("state")?.toDoubleOrNull() ?: return@mapNotNull null
            val time = o.string("last_changed")?.let(::parseTime) ?: return@mapNotNull null
            HistoryPoint(time.coerceAtLeast(start.toEpochMilli()), value)
        }

    /**
     * Hourly statistics between [start] and [end]; empty when the sensor has none, null when they
     * couldn't be fetched. Throws [HaException.Unauthorized] when HA rejected the token.
     */
    suspend fun statistics(server: ServerSettings, entityId: String, start: Instant, end: Instant): List<HistoryPoint>? {
        val result = request(server, buildJsonObject {
            put("type", "recorder/statistics_during_period")
            put("start_time", start.toString())
            put("end_time", end.toString())
            putJsonArray("statistic_ids") { add(entityId) }
            put("period", "hour")
            putJsonArray("types") { add("mean"); add("min"); add("max") }
        }) as? JsonObject ?: return null
        return (result[entityId] as? JsonArray).orEmpty().mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            // "start" is epoch ms since HA 2023.3, an ISO time before that.
            val time = (o["start"] as? JsonPrimitive)?.let { it.longOrNull ?: it.content.let(::parseTime) }
                ?: return@mapNotNull null
            val mean = o.double("mean") ?: return@mapNotNull null
            HistoryPoint(time, mean, o.double("min"), o.double("max"))
        }
    }

    private fun parseTime(iso: String): Long? = runCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrNull()

    /**
     * Sends one command over a short-lived WebSocket and returns its result, or null on any
     * failure but a rejected token, which throws [HaException.Unauthorized].
     */
    private suspend fun request(server: ServerSettings, command: JsonObject): JsonElement? = withTimeoutOrNull(15_000) {
        if (server.tokenRejected) throw HaException.Unauthorized()
        val baseUrl = try {
            HaEndpoint.resolve(server)
        } catch (e: HaException.Unauthorized) {
            throw e
        } catch (e: IOException) {
            return@withTimeoutOrNull null
        }
        val result = CompletableDeferred<JsonElement?>()
        var rejected = false
        val listener = object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val msg = runCatching { HaJson.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return
                when (msg.string("type")) {
                    "auth_required" -> webSocket.send(buildJsonObject {
                        put("type", "auth")
                        put("access_token", server.token)
                    }.toString())
                    "auth_ok" -> webSocket.send(JsonObject(command + ("id" to JsonPrimitive(1))).toString())
                    "auth_invalid" -> {
                        rejected = true
                        result.complete(null)
                    }
                    "result" -> {
                        val ok = (msg["success"] as? JsonPrimitive)?.booleanOrNull == true
                        if (!ok) Log.i(TAG, "${command.string("type")} failed: ${msg["error"]}")
                        result.complete(if (ok) msg["result"] else null)
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.i(TAG, "WebSocket failed: ${t.message}")
                result.complete(null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                result.complete(null)
            }
        }
        val socket = HaHttp.client.newWebSocket(Request.Builder().url(webSocketUrl(baseUrl)).build(), listener)
        val answer = try {
            result.await()
        } finally {
            socket.close(1000, null)
        }
        if (rejected) {
            // Thrown, not null: falling back to the REST history would try the token once more.
            TokenRejection.record(server)
            throw HaException.Unauthorized()
        }
        answer
    }
}
