package io.github.kopecmi8.hasstiles.fakeha.server

import io.github.kopecmi8.hasstiles.fakeha.home.EntityState
import io.github.kopecmi8.hasstiles.fakeha.home.FakeHome
import io.github.kopecmi8.hasstiles.fakeha.home.ServiceCall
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
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.File
import java.io.PrintStream
import java.net.InetAddress
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Serves a [FakeHome] over the parts of Home Assistant's REST and WebSocket APIs the app uses, plus
 * `/fake/` paths for checks (see README.md). Any non-empty bearer token is accepted. Each service call
 * goes to [Options.out] as one JSON line, and to [Options.calls] when set.
 */
class FakeHaServer(private val home: FakeHome, private val options: Options = Options()) : AutoCloseable {
    data class Options(
        /** Answer as if the token were revoked: 401 and auth_invalid. */
        val rejectToken: Boolean = false,
        /** How long each service call takes, to see the app's busy state. */
        val delay: Duration = Duration.ZERO,
        /** A file to append each service call to, as one JSON line. */
        val calls: File? = null,
        /** No request log. */
        val quiet: Boolean = false,
        val out: PrintStream = System.out,
        val log: PrintStream = System.err,
    )

    private val server = MockWebServer()
    private val callsLock = Any()

    /** The HTTP status every service call gets instead of being done, or null. */
    @Volatile
    private var failServices: Int? = null

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = try {
                handle(request)
            } catch (e: Exception) {
                log("${request.method} ${request.url.encodedPath} failed: $e")
                json(500, HaJson.message(e.toString()))
            }
        }
    }

    val port: Int get() = server.port

    fun url(path: String): HttpUrl = server.url(path)

    fun start(address: InetAddress = InetAddress.getLoopbackAddress(), port: Int = 8765): FakeHaServer {
        server.start(address, port)
        // MockWebServer keeps every request for takeRequest(); nothing here needs them, so let them go.
        Thread({
            try {
                while (true) server.takeRequest()
            } catch (_: InterruptedException) {
            }
        }, "fake-ha-drain").apply { isDaemon = true }.start()
        return this
    }

    override fun close() = server.close()

    // ---- REST ----

    private fun handle(request: RecordedRequest): MockResponse {
        val url = request.url
        val path = url.pathSegments
        if (path == listOf("api", "websocket") && request.headers["Upgrade"].equals("websocket", ignoreCase = true)) {
            log("WS open")
            return MockResponse.Builder().webSocketUpgrade(Session()).build()
        }
        val response = when {
            path.firstOrNull() == "fake" -> fake(request, path.drop(1))
            path.firstOrNull() == "auth" -> auth(request, path.drop(1))
            !authorized(request) -> json(401, HaJson.message("Invalid authentication"))
            path.firstOrNull() == "api" -> api(request, path.drop(1), url)
            else -> notFound()
        }
        log("${request.method} ${url.encodedPath}${url.encodedQuery?.let { "?$it" } ?: ""} ${response.code}")
        return response
    }

    private fun authorized(request: RecordedRequest): Boolean {
        val auth = request.headers["Authorization"].orEmpty()
        return !options.rejectToken && auth.startsWith("Bearer ") && auth.removePrefix("Bearer ").isNotBlank()
    }

    // ---- Signing in. The login page has only a button: like any token, any user will do. ----

    private fun auth(request: RecordedRequest, path: List<String>): MockResponse = when {
        path == listOf("providers") && request.method == "GET" ->
            json(200, Json.parseToJsonElement("""{"providers":[{"name":"Fake","id":null,"type":"homeassistant"}],"preselect_remember_me":true}"""))
        path == listOf("authorize") && request.method == "GET" -> {
            val redirect = request.url.queryParameter("redirect_uri").orEmpty()
            val query = "http://fake/".toHttpUrl().newBuilder()
                .addQueryParameter("code", UUID.randomUUID().toString())
                .addQueryParameter("state", request.url.queryParameter("state"))
                .build().encodedQuery
            val back = "$redirect?$query".replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")
            MockResponse.Builder().code(200).addHeader("Content-Type", "text/html; charset=utf-8")
                .body("""<!DOCTYPE html><meta name="viewport" content="width=device-width"><h1>Fake Home Assistant</h1><p><a href="$back">Log in</a></p>""")
                .build()
        }
        path == listOf("token") && request.method == "POST" -> json(
            200,
            buildJsonObject {
                put("access_token", "fake-session")
                put("token_type", "Bearer")
                put("refresh_token", "fake-refresh")
                put("expires_in", 1800)
            },
        )
        path == listOf("revoke") && request.method == "POST" -> text("")
        else -> notFound()
    }

    /** Shaped like a real one, which carries its id as the issuer. */
    private fun newToken(): String {
        fun part(json: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
        return listOf(part("""{"alg":"HS256"}"""), part("""{"iss":"${UUID.randomUUID()}"}"""), "fake").joinToString(".")
    }

    private fun api(request: RecordedRequest, path: List<String>, url: HttpUrl): MockResponse = when {
        request.method == "GET" -> when {
            path == listOf("") || path.isEmpty() -> json(200, HaJson.message("API running."))
            path == listOf("config") -> json(200, home.config)
            path == listOf("states") -> json(200, HaJson.states(home.states()))
            path.size == 2 && path[0] == "states" ->
                home.state(path[1])?.let { json(200, HaJson.state(it)) } ?: json(404, HaJson.message("Entity not found."))
            path.size >= 2 && path[0] == "history" && path[1] == "period" -> {
                val end = url.queryParameter("end_time")?.let(::parseTime) ?: Instant.now()
                val start = path.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let(::parseTime) ?: end.minus(Duration.ofDays(1))
                val ids = url.queryParameterValues("filter_entity_id").filterNotNull().flatMap { it.split(',') }.filter { it.isNotBlank() }
                json(200, JsonArray(ids.map { home.history(it, start, end) }.zip(ids).filter { it.first.isNotEmpty() }.map { (points, id) -> HaJson.history(id, points) }))
            }
            else -> notFound()
        }
        request.method == "POST" && path.size == 3 && path[0] == "services" -> failServices?.let { json(it, HaJson.message("Failing, as asked")) } ?: run {
            val data = runCatching { Json.parseToJsonElement(request.body?.utf8()?.ifBlank { "{}" } ?: "{}") }.getOrNull()
            if (data !is JsonObject) {
                json(400, HaJson.message("Invalid JSON specified."))
            } else {
                try {
                    json(200, HaJson.states(callService(path[1], path[2], data)))
                } catch (e: ServiceRefused) {
                    json(400, HaJson.message(e.message.orEmpty()))
                }
            }
        }
        else -> notFound()
    }

    private fun callService(domain: String, service: String, data: JsonObject): List<EntityState> {
        if (!options.delay.isZero) Thread.sleep(options.delay.toMillis())
        return home.callService(domain, service, data, ::record)
    }

    private fun record(call: ServiceCall) {
        val line = HaJson.call(call).toString()
        synchronized(callsLock) {
            options.out.println(line)
            options.out.flush()
            options.calls?.appendText(line + "\n")
        }
    }

    // ---- /fake/: checks and changes from outside the app. No token: by default the fake only listens on
    // localhost, and Main warns when --bind opens it to the network. ----

    private fun fake(request: RecordedRequest, path: List<String>): MockResponse = when {
        path == listOf("calls") && request.method == "GET" -> json(200, JsonArray(home.calls().map(HaJson::call)))
        path == listOf("calls") && request.method == "DELETE" -> {
            home.clearCalls()
            json(200, JsonArray(emptyList()))
        }
        path == listOf("fail-services") && request.method == "POST" -> {
            failServices = request.body?.utf8()?.let(Json::parseToJsonElement)?.jsonObject?.get("status")?.jsonPrimitive?.intOrNull
            json(200, HaJson.message("Service calls ${failServices?.let { "fail with $it" } ?: "work"}"))
        }
        path == listOf("areas") && request.method == "GET" ->
            json(200, JsonArray(home.areas.mapNotNull { home.area(it.id) }.map(HaJson::areaMembers)))
        path.size == 2 && path[0] == "areas" && request.method == "GET" -> {
            val area = home.area(path[1])
            when {
                area == null -> json(404, HaJson.message("No such area"))
                // For shell scripts: key=value lines, a member= line for each member.
                request.url.queryParameter("format") == "text" -> text(
                    buildString {
                        appendLine("area_id=${area.area.id}")
                        appendLine("name=${area.area.name}")
                        appendLine("icon=${area.area.icon.orEmpty()}")
                        area.members.forEach { appendLine("member=$it") }
                    },
                )
                else -> json(200, HaJson.areaMembers(area))
            }
        }
        path.size == 2 && path[0] == "states" && request.method == "POST" -> {
            val body = runCatching { Json.parseToJsonElement(request.body?.utf8().orEmpty()) as? JsonObject }.getOrNull()
            val state = (body?.get("state") as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
            val attributes = body?.get("attributes") as? JsonObject ?: JsonObject(emptyMap())
            json(200, HaJson.state(home.setState(path[1], state, attributes)))
        }
        else -> notFound()
    }

    // ---- WebSocket API ----

    /** One client of /api/websocket: auth first, then commands. */
    private inner class Session : WebSocketListener() {
        @Volatile private var authed = false
        private var listening: AutoCloseable? = null
        /** Subscription id -> the entities it wants; empty for all. */
        private val subscriptions = ConcurrentHashMap<Int, Set<String>>()

        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(buildJsonObject { put("type", "auth_required"); put("ha_version", version()) })
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val msg = runCatching { Json.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return
            val type = msg.string("type")
            if (!authed) {
                if (options.rejectToken || type != "auth" || msg.string("access_token").isNullOrEmpty()) {
                    webSocket.send(buildJsonObject { put("type", "auth_invalid"); put("message", "Invalid access token or password") })
                    webSocket.close(1000, null)
                    return
                }
                authed = true
                listening = home.listen { changes -> onChanges(webSocket, changes) }
                webSocket.send(buildJsonObject { put("type", "auth_ok"); put("ha_version", version()) })
                return
            }
            log("WS $type")
            command(webSocket, msg, type)
        }

        private fun onChanges(webSocket: WebSocket, changes: List<StateChange>) = synchronized(this) {
            for ((id, wanted) in subscriptions) {
                val c = changes.filter { wanted.isEmpty() || it.new.entityId in wanted }
                if (c.isEmpty()) continue
                webSocket.send(buildJsonObject {
                    put("id", id)
                    put("type", "event")
                    putJsonObject("event") { putJsonObject("c") { c.forEach { put(it.new.entityId, HaJson.diff(it)) } } }
                })
            }
        }

        private fun command(webSocket: WebSocket, msg: JsonObject, type: String?) {
            val id = (msg["id"] as? JsonPrimitive)?.intOrNull
            fun ok(result: JsonElement = JsonNull) = webSocket.send(buildJsonObject {
                put("id", id); put("type", "result"); put("success", true); put("result", result)
            })
            fun error(code: String, message: String) = webSocket.send(buildJsonObject {
                put("id", id); put("type", "result"); put("success", false)
                putJsonObject("error") { put("code", code); put("message", message) }
            })

            when (type) {
                "ping" -> webSocket.send(buildJsonObject { put("id", id); put("type", "pong") })
                "subscribe_entities" -> synchronized(this) {
                    val wanted = (msg["entity_ids"] as? JsonArray)?.map { it.jsonPrimitive.content }?.toSet().orEmpty()
                    ok()
                    val states = home.states().filter { wanted.isEmpty() || it.entityId in wanted }
                    webSocket.send(buildJsonObject {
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

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            stop()
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = stop()

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = stop()

        private fun stop() {
            listening?.close()
            listening = null
        }
    }

    // ---- plumbing ----

    private fun version() = home.config.string("version") ?: "2026.12.0"

    private fun json(code: Int, body: JsonElement) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body.toString()).build()

    private fun text(body: String) =
        MockResponse.Builder().code(200).addHeader("Content-Type", "text/plain; charset=utf-8").body(body).build()

    private fun notFound() = json(404, HaJson.message("Not found"))

    private fun log(line: String) {
        if (!options.quiet) options.log.println("${LocalTime.now().format(CLOCK)} $line")
    }

    private fun WebSocket.send(message: JsonObject) = send(message.toString())

    private companion object {
        val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

        // MockWebServer logs each request at INFO; the fake logs its own lines instead. Held here because
        // java.util.logging forgets the level of a logger nobody references.
        val MOCK_WEB_SERVER_LOG: Logger = Logger.getLogger(MockWebServer::class.java.name).apply { level = Level.WARNING }
    }
}

/** A time as the app sends it; a "+" a query turned into a space is put back. */
internal fun parseTime(text: String): Instant? = runCatching { OffsetDateTime.parse(text.trim().replace(' ', '+')).toInstant() }
    .recoverCatching { Instant.parse(text.trim()) }.getOrNull()

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

private fun JsonObject?.orEmpty(): JsonObject = this ?: JsonObject(emptyMap())
