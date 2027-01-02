package io.github.kopecmi8.hasstiles.fakeha.api

import io.github.kopecmi8.hasstiles.fakeha.home.EntityState
import io.github.kopecmi8.hasstiles.fakeha.home.FakeHome
import io.github.kopecmi8.hasstiles.fakeha.home.ServiceRefused
import io.github.kopecmi8.hasstiles.fakeha.home.StateChange
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * A [FakeHome] as Home Assistant's REST and WebSocket APIs give it, the parts the app uses. Whoever has it
 * carries the requests and messages: a server in tools/fake-ha, the app itself in its demo.
 * Any non-empty token is accepted over the WebSocket, none with [rejectToken]. [callService] does the service calls.
 */
class FakeHaApi(
    private val home: FakeHome,
    private val rejectToken: Boolean = false,
    private val callService: (domain: String, service: String, data: JsonObject) -> List<EntityState> =
        { domain, service, data -> home.callService(domain, service, data) },
) {
    /** An answer over REST: the HTTP status and the JSON. */
    data class Reply(val code: Int, val body: JsonElement)

    // ---- REST ----

    /** Answers a request for [path], without the leading `api`; [query] gives a parameter's values. */
    fun rest(method: String, path: List<String>, query: (String) -> List<String?>, body: String): Reply = when (method) {
        "GET" -> when {
            path == listOf("") || path.isEmpty() -> Reply(200, HaJson.message("API running."))
            path == listOf("config") -> Reply(200, home.config)
            path == listOf("states") -> Reply(200, HaJson.states(home.states()))
            path.size == 2 && path[0] == "states" ->
                home.state(path[1])?.let { Reply(200, HaJson.state(it)) } ?: Reply(404, HaJson.message("Entity not found."))
            path.size >= 2 && path[0] == "history" && path[1] == "period" -> {
                val end = query("end_time").firstOrNull()?.let(::parseTime) ?: Instant.now()
                val start = path.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let(::parseTime) ?: end.minus(Duration.ofDays(1))
                val ids = query("filter_entity_id").filterNotNull().flatMap { it.split(',') }.filter { it.isNotBlank() }
                Reply(200, JsonArray(ids.map { home.history(it, start, end) }.zip(ids).filter { it.first.isNotEmpty() }.map { (points, id) -> HaJson.history(id, points) }))
            }
            else -> notFound()
        }
        "POST" -> if (path.size == 3 && path[0] == "services") service(path[1], path[2], body) else notFound()
        else -> notFound()
    }

    private fun service(domain: String, service: String, body: String): Reply {
        val data = runCatching { Json.parseToJsonElement(body.ifBlank { "{}" }) }.getOrNull() as? JsonObject
            ?: return Reply(400, HaJson.message("Invalid JSON specified."))
        return try {
            Reply(200, HaJson.states(callService(domain, service, data)))
        } catch (e: ServiceRefused) {
            Reply(400, HaJson.message(e.message.orEmpty()))
        }
    }

    private fun notFound() = Reply(404, HaJson.message("Not found"))

    // ---- WebSocket API ----

    /**
     * A client connected to the WebSocket: it hears from Home Assistant through [send] at once, and [close]
     * ends the connection from Home Assistant's side. [onCommand] is told each command's type.
     */
    fun connect(send: (String) -> Unit, close: () -> Unit, onCommand: (String?) -> Unit = {}): Session =
        Session(send, close, onCommand).also { it.hello() }

    /** One client: auth first, then commands. */
    inner class Session internal constructor(
        private val sendText: (String) -> Unit,
        private val hangUp: () -> Unit,
        private val onCommand: (String?) -> Unit,
    ) : AutoCloseable {
        @Volatile private var authed = false
        private var listening: AutoCloseable? = null
        /** Subscription id -> the entities it wants; empty for all. */
        private val subscriptions = ConcurrentHashMap<Int, Set<String>>()

        internal fun hello() = send(buildJsonObject { put("type", "auth_required"); put("ha_version", version()) })

        /** A message from the client. */
        fun receive(text: String) {
            val msg = runCatching { Json.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return
            val type = msg.string("type")
            if (!authed) {
                if (rejectToken || type != "auth" || msg.string("access_token").isNullOrEmpty()) {
                    send(buildJsonObject { put("type", "auth_invalid"); put("message", "Invalid access token or password") })
                    hangUp()
                    return
                }
                authed = true
                listening = home.listen(::onChanges)
                send(buildJsonObject { put("type", "auth_ok"); put("ha_version", version()) })
                return
            }
            onCommand(type)
            command(msg, type)
        }

        /** The connection is over: nothing more is sent. */
        override fun close() {
            listening?.close()
            listening = null
        }

        private fun send(message: JsonObject) = sendText(message.toString())

        private fun onChanges(changes: List<StateChange>) = synchronized(this) {
            for ((id, wanted) in subscriptions) {
                val c = changes.filter { wanted.isEmpty() || it.new.entityId in wanted }
                if (c.isEmpty()) continue
                send(buildJsonObject {
                    put("id", id)
                    put("type", "event")
                    putJsonObject("event") { putJsonObject("c") { c.forEach { put(it.new.entityId, HaJson.diff(it)) } } }
                })
            }
        }

        private fun command(msg: JsonObject, type: String?) {
            val id = (msg["id"] as? JsonPrimitive)?.intOrNull
            fun ok(result: JsonElement = JsonNull) = send(buildJsonObject {
                put("id", id); put("type", "result"); put("success", true); put("result", result)
            })
            fun error(code: String, message: String) = send(buildJsonObject {
                put("id", id); put("type", "result"); put("success", false)
                putJsonObject("error") { put("code", code); put("message", message) }
            })

            when (type) {
                "ping" -> send(buildJsonObject { put("id", id); put("type", "pong") })
                "subscribe_entities" -> synchronized(this) {
                    val wanted = (msg["entity_ids"] as? JsonArray)?.map { it.jsonPrimitive.content }?.toSet().orEmpty()
                    ok()
                    val states = home.states().filter { wanted.isEmpty() || it.entityId in wanted }
                    send(buildJsonObject {
                        put("id", id); put("type", "event")
                        putJsonObject("event") { putJsonObject("a") { states.forEach { put(it.entityId, HaJson.compressed(it)) } } }
                    })
                    if (id != null) subscriptions[id] = wanted
                }
                "unsubscribe_events" -> {
                    (msg["subscription"] as? JsonPrimitive)?.intOrNull?.let { subscriptions.remove(it) }
                    ok()
                }
                "get_states" -> ok(HaJson.states(home.states()))
                "get_config" -> ok(home.config)
                "auth/long_lived_access_token" -> ok(JsonPrimitive(newToken()))
                "auth/delete_refresh_token" -> ok(JsonObject(emptyMap()))
                "config/entity_registry/list_for_display" -> ok(HaJson.entityRegistryForDisplay(home.registry()))
                "config/device_registry/list" -> ok(JsonArray(home.devices.map(HaJson::device)))
                "config/area_registry/list" -> ok(JsonArray(home.areas.map(HaJson::areaRegistryEntry)))
                "config/entity_registry/get" -> {
                    val entityId = msg.string("entity_id").orEmpty()
                    home.registryEntry(entityId)?.let { ok(HaJson.entityRegistryEntry(entityId, it)) }
                        ?: error("not_found", "Entity not found")
                }
                "config/entity_registry/get_entries" -> ok(buildJsonObject {
                    (msg["entity_ids"] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty().forEach { entityId ->
                        val deviceClass = home.state(entityId)?.attributes?.get("device_class")
                        put(entityId, home.registryEntry(entityId)?.let {
                            JsonObject(HaJson.entityRegistryEntry(entityId, it) + ("original_device_class" to (deviceClass ?: JsonNull)))
                        } ?: JsonNull)
                    }
                })
                "recorder/statistics_during_period" -> {
                    val start = msg.string("start_time")?.let(::parseTime) ?: Instant.now()
                    val end = msg.string("end_time")?.let(::parseTime) ?: Instant.now()
                    val ids = (msg["statistic_ids"] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()
                    ok(buildJsonObject {
                        ids.forEach { e -> home.statistics(e, start, end).takeIf { it.isNotEmpty() }?.let { put(e, HaJson.statistics(it)) } }
                    })
                }
                "call_service" -> {
                    val data = (msg["service_data"] as? JsonObject).orEmpty().toMutableMap()
                    (msg["target"] as? JsonObject)?.get("entity_id")?.let { data["entity_id"] = it }
                    try {
                        callService(msg.string("domain").orEmpty(), msg.string("service").orEmpty(), JsonObject(data))
                    } catch (e: ServiceRefused) {
                        error("service_validation_error", e.message.orEmpty())
                        return
                    }
                    ok(buildJsonObject { putJsonObject("context") { put("id", "fake") } })
                }
                else -> error("unknown_command", "Unknown command: $type")
            }
        }
    }

    private fun version() = home.config.string("version") ?: "2026.12.0"

    /** Shaped like a real one, which carries its id as the issuer. */
    private fun newToken(): String {
        fun part(json: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
        return listOf(part("""{"alg":"HS256"}"""), part("""{"iss":"${UUID.randomUUID()}"}"""), "fake").joinToString(".")
    }
}

/** A time as the app sends it; a "+" a query turned into a space is put back. */
fun parseTime(text: String): Instant? = runCatching { OffsetDateTime.parse(text.trim().replace(' ', '+')).toInstant() }
    .recoverCatching { Instant.parse(text.trim()) }.getOrNull()

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

private fun JsonObject?.orEmpty(): JsonObject = this ?: JsonObject(emptyMap())
