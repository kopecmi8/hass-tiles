package io.github.kopecmi8.hasstiles.ha

import android.util.Log
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.string
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.WebSocket
import java.io.IOException
import kotlin.math.min

/**
 * Keeps one WebSocket open to Home Assistant and subscribes to the given entities with
 * `subscribe_entities`, which pushes a compact diff on every state change.
 * https://developers.home-assistant.io/docs/api/websocket
 */
class HaLiveConnection(private val scope: CoroutineScope, private val awayCheckMs: Long = AWAY_CHECK_MS) {

    private enum class Outcome { CLOSED_AFTER_CONNECT, FAILED, REDIRECTED, NO_ANSWER, AUTH_FAILED, ONLY_AT_HOME }

    private var job: Job? = null
    private var socket: WebSocket? = null

    fun start(server: ServerSettings, entityIds: Set<String>) {
        stop()
        job = scope.launch { runLoop(server, entityIds) }
    }

    fun stop() {
        job?.cancel()
        job = null
        socket?.close(1000, null)
        socket = null
    }

    private suspend fun runLoop(server: ServerSettings, entityIds: Set<String>) {
        var backoff = INITIAL_BACKOFF
        var failures = 0
        // How many times in a row something answered, but not with a WebSocket.
        var refusals = 0
        // When the last connection that worked ended.
        var lostAt: Long? = null
        while (scope.isActive) {
            LiveStatusHolder.status.value = when {
                refusals >= REFUSALS_UNTIL_BLOCKED -> LiveStatus.BLOCKED
                backoff == INITIAL_BACKOFF -> LiveStatus.CONNECTING
                else -> LiveStatus.RECONNECTING
            }
            val outcome = connectOnce(server, entityIds)
            refusals = if (outcome == Outcome.FAILED) refusals + 1 else 0
            when (outcome) {
                Outcome.AUTH_FAILED -> {
                    // Stop here, and remember it: LiveUpdateService then doesn't connect again on
                    // the next screen-on or network change, each of which would be another failed login.
                    LiveStatusHolder.status.value = LiveStatus.AUTH_FAILED
                    TokenRejection.record(server)
                    return
                }
                Outcome.ONLY_AT_HOME -> {
                    // Trying again changes nothing here; LiveUpdateService connects again when the
                    // phone changes network or the settings do. Only the phone's own hotspot or USB
                    // tethering opens a way that Android doesn't report as a change of network.
                    // Looking for it sends nothing.
                    LiveStatusHolder.status.value = LiveStatus.AWAY
                    Reachability.lost()
                    do delay(awayCheckMs) while (HaEndpoint.noWayFromHere(server))
                    backoff = INITIAL_BACKOFF
                    failures = 0
                    continue
                }
                Outcome.CLOSED_AFTER_CONNECT -> {
                    lostAt = System.nanoTime()
                    backoff = INITIAL_BACKOFF
                    failures = 0
                }
                // One failure is common while the phone switches networks: no reason to grey out the widgets.
                Outcome.NO_ANSWER -> if (++failures >= FAILURES_UNTIL_OFFLINE) Reachability.lost()
                // Something answered, only the WebSocket didn't work (a proxy that doesn't pass it on).
                Outcome.FAILED, Outcome.REDIRECTED -> {
                    failures = 0
                    Reachability.reached()
                }
            }
            // The address may no longer be the right one (left home, VPN off): choose again.
            HaEndpoint.invalidate()
            LiveStatusHolder.status.value =
                if (refusals >= REFUSALS_UNTIL_BLOCKED) LiveStatus.BLOCKED else LiveStatus.RECONNECTING
            delay(backoff)
            val sinceLost = lostAt?.let { (System.nanoTime() - it) / 1_000_000 }
            backoff = nextBackoff(backoff, sinceLost, blocked = refusals >= REFUSALS_UNTIL_BLOCKED)
        }
    }

    /** Opens the socket and suspends until it closes. */
    private suspend fun connectOnce(server: ServerSettings, entityIds: Set<String>): Outcome {
        val baseUrl = try {
            HaEndpoint.resolve(server)
        } catch (e: HaException.Unauthorized) {
            return Outcome.AUTH_FAILED
        } catch (e: HaEndpoint.OnlyAtHome) {
            Log.i(TAG, "Waiting for another network: ${e.message}")
            return Outcome.ONLY_AT_HOME
        } catch (e: IOException) {
            Log.i(TAG, "No address reachable: ${e.message}")
            return Outcome.NO_ANSWER
        }
        val done = CompletableDeferred<Outcome>()
        var connected = false

        val listener = object : HaSocket(server.token) {
            override fun onVersion(version: String) {
                LiveStatusHolder.haVersion = version
            }

            override fun onSignedIn(webSocket: WebSocket) {
                connected = true
                LiveStatusHolder.status.value = LiveStatus.CONNECTED
                Reachability.reached()
                webSocket.send(buildJsonObject {
                    put("id", SUBSCRIPTION_ID)
                    put("type", "subscribe_entities")
                    put("entity_ids", buildJsonArray { entityIds.forEach { add(JsonPrimitive(it)) } })
                }.toString())
                // For the thermostats, whose states don't say what unit their temperatures are in.
                if (entityIds.any { it.startsWith("climate.") }) webSocket.send(buildJsonObject {
                    put("id", CONFIG_ID)
                    put("type", "get_config")
                }.toString())
            }

            override fun onMessage(type: String?, message: JsonObject) {
                val id = (message["id"] as? JsonPrimitive)?.intOrNull
                when (type) {
                    "event" -> if (id == SUBSCRIPTION_ID) (message["event"] as? JsonObject)?.let(::applyEntityEvent)

                    "result" -> if ((message["success"] as? JsonPrimitive)?.contentOrNull == "false") {
                        Log.w(TAG, "Command failed: $message")
                    } else if (id == CONFIG_ID) {
                        temperatureUnit(message["result"] as? JsonObject)?.let(StateRepository::setTemperatureUnit)
                    }
                }
            }

            override fun onEnd(end: End) {
                // Here already, for when the connection is being stopped and nobody gets the outcome.
                if (end is End.Rejected) TokenRejection.report(server)
                if (end is End.Lost) {
                    Log.i(TAG, "WebSocket ended: ${end.cause.message}")
                    (end.cause as? HaException.Redirected)?.let(HaEndpoint::reportRedirect)
                }
                done.complete(
                    when {
                        end is End.Rejected -> Outcome.AUTH_FAILED
                        connected -> Outcome.CLOSED_AFTER_CONNECT
                        // The app says by itself where it leads: nothing is blocked.
                        end is End.Lost && end.cause is HaException.Redirected -> Outcome.REDIRECTED
                        answered -> Outcome.FAILED
                        else -> Outcome.NO_ANSWER
                    }
                )
            }
        }

        val ws = HaHttp.openWebSocket(baseUrl, listener)
        socket = ws
        return try {
            done.await()
        } finally {
            ws.cancel()
        }
    }

    /**
     * subscribe_entities events carry
     *  "a": entities added (full state, compressed keys: s = state, a = attributes, lc = last changed),
     *  "c": changes ("+" = new values, "-" = removed attribute keys),
     *  "r": entities removed.
     */
    private fun applyEntityEvent(event: JsonObject) {
        (event["a"] as? JsonObject)?.let { added ->
            StateRepository.upsertAll(added.mapNotNull { (id, value) ->
                val o = value as? JsonObject ?: return@mapNotNull null
                EntityState(
                    entityId = id,
                    state = o.string("s") ?: "unknown",
                    attributes = o["a"] as? JsonObject ?: JsonObject(emptyMap()),
                    lastChanged = o.primitive("lc"),
                )
            })
        }

        (event["c"] as? JsonObject)?.forEach { (id, value) ->
            val diff = value as? JsonObject ?: return@forEach
            StateRepository.change(id) { old ->
                if (old == null) return@change null
                var next: EntityState = old
                val plus = diff["+"] as? JsonObject
                if (plus != null) {
                    val changedAttributes = plus["a"] as? JsonObject
                    next = next.copy(
                        state = plus.string("s") ?: next.state,
                        attributes = if (changedAttributes != null) {
                            JsonObject(next.attributes + changedAttributes)
                        } else {
                            next.attributes
                        },
                        lastChanged = plus.primitive("lc") ?: next.lastChanged,
                    )
                }
                val removed = (diff["-"] as? JsonObject)?.get("a") as? JsonArray
                if (removed != null) {
                    val keys = removed.map { it.jsonPrimitive.content }.toSet()
                    next = next.copy(attributes = JsonObject(next.attributes - keys))
                }
                next
            }
        }

        (event["r"] as? JsonArray)?.forEach { StateRepository.remove(it.jsonPrimitive.content) }
    }

    private fun JsonObject.primitive(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    internal companion object {
        /**
         * How long to wait after a wait of [backoff], [sinceLostMs] after a connection that worked ended
         * (null: there was none). Home Assistant takes a minute or two to restart: waits that kept
         * doubling would by then be so long that the widgets came back well after it.
         *
         * While [blocked], the waits get longer still: a proxy may ban the phone for too many requests
         * that it refused, and then nothing would work. The next screen-on starts from short ones again.
         */
        fun nextBackoff(backoff: Long, sinceLostMs: Long?, blocked: Boolean = false): Long = min(
            backoff * 2,
            when {
                sinceLostMs != null && sinceLostMs < RESTART_MS -> RESTART_BACKOFF
                blocked -> BLOCKED_BACKOFF
                else -> MAX_BACKOFF
            },
        )

        const val RESTART_MS = 5 * 60_000L
        const val RESTART_BACKOFF = 10_000L
        const val TAG = "HaLiveConnection"
        const val SUBSCRIPTION_ID = 1
        const val CONFIG_ID = 2
        const val FAILURES_UNTIL_OFFLINE = 2
        const val REFUSALS_UNTIL_BLOCKED = 3
        const val INITIAL_BACKOFF = 2_000L
        const val MAX_BACKOFF = 60_000L
        const val BLOCKED_BACKOFF = 5 * 60_000L
        const val AWAY_CHECK_MS = 15_000L
    }
}
