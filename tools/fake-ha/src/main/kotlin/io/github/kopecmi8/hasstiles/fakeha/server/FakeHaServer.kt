package io.github.kopecmi8.hasstiles.fakeha.server

import io.github.kopecmi8.hasstiles.fakeha.api.FakeHaApi
import io.github.kopecmi8.hasstiles.fakeha.api.HaJson
import io.github.kopecmi8.hasstiles.fakeha.home.EntityState
import io.github.kopecmi8.hasstiles.fakeha.home.FakeHome
import io.github.kopecmi8.hasstiles.fakeha.home.ServiceCall
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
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
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID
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

    private val api = FakeHaApi(home, options.rejectToken, ::callService)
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
            return MockResponse.Builder().webSocketUpgrade(Socket()).build()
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

    private fun api(request: RecordedRequest, path: List<String>, url: HttpUrl): MockResponse {
        if (request.method == "POST" && path.firstOrNull() == "services") failServices?.let { return json(it, HaJson.message("Failing, as asked")) }
        val reply = api.rest(request.method, path, url::queryParameterValues, request.body?.utf8().orEmpty())
        return json(reply.code, reply.body)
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

    /** One client of /api/websocket. */
    private inner class Socket : WebSocketListener() {
        private var session: FakeHaApi.Session? = null

        override fun onOpen(webSocket: WebSocket, response: Response) {
            session = api.connect(
                send = { webSocket.send(it) },
                close = { webSocket.close(1000, null) },
                onCommand = { log("WS $it") },
            )
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            session?.receive(text)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            stop()
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = stop()

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = stop()

        private fun stop() {
            session?.close()
            session = null
        }
    }

    // ---- plumbing ----

    private fun json(code: Int, body: JsonElement) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body.toString()).build()

    private fun text(body: String) =
        MockResponse.Builder().code(200).addHeader("Content-Type", "text/plain; charset=utf-8").body(body).build()

    private fun notFound() = json(404, HaJson.message("Not found"))

    private fun log(line: String) {
        if (!options.quiet) options.log.println("${LocalTime.now().format(CLOCK)} $line")
    }

    private companion object {
        val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

        // MockWebServer logs each request at INFO; the fake logs its own lines instead. Held here because
        // java.util.logging forgets the level of a logger nobody references.
        val MOCK_WEB_SERVER_LOG: Logger = Logger.getLogger(MockWebServer::class.java.name).apply { level = Level.WARNING }
    }
}
