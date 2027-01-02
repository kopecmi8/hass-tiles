package io.github.kopecmi8.hasstiles.fakeha

import io.github.kopecmi8.hasstiles.fakeha.home.FakeHome
import io.github.kopecmi8.hasstiles.fakeha.home.Scenario
import io.github.kopecmi8.hasstiles.fakeha.server.FakeHaServer
import io.github.kopecmi8.hasstiles.fakeha.server.builtInScenario
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.time.Duration
import java.time.Instant
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Checks the fake itself, over HTTP and WebSocket as the app talks to it. */
class FakeHaServerTest {
    private val out = ByteArrayOutputStream()
    private lateinit var home: FakeHome
    private lateinit var server: FakeHaServer
    private val client = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build()

    @Before
    fun start() {
        home = FakeHome(builtInScenario("home")!!, settle = Duration.ofMillis(300))
        server = FakeHaServer(home, FakeHaServer.Options(quiet = true, out = PrintStream(out, true))).start(port = 0)
    }

    @After
    fun stop() {
        server.close()
        home.close()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    private fun request(path: String, body: JsonElement? = null, method: String? = null, token: String? = TOKEN): Pair<Int, JsonElement?> {
        val builder = Request.Builder().url(server.url(path))
        token?.let { builder.header("Authorization", "Bearer $it") }
        val requestBody = body?.toString()?.toRequestBody("application/json".toMediaType())
        builder.method(method ?: if (body != null) "POST" else "GET", requestBody)
        client.newCall(builder.build()).execute().use { r ->
            val text = r.body.string()
            return r.code to text.takeIf { it.isNotEmpty() }?.let(Json::parseToJsonElement)
        }
    }

    private fun get(path: String): JsonElement = request(path).let { (code, body) ->
        assertEquals("GET $path", 200, code)
        body!!
    }

    private fun state(id: String) = get("/api/states/$id").jsonObject

    private val JsonElement.text get() = jsonPrimitive.content

    @Test
    fun `service calls fail when asked to, until asked not to`() {
        val light = buildJsonObject { put("entity_id", "light.kitchen") }
        request("/fake/fail-services", buildJsonObject { put("status", 502) })
        assertEquals(502, request("/api/services/light/toggle", light).first)
        assertEquals(emptyList<Any>(), home.calls())

        request("/fake/fail-services", buildJsonObject { put("status", JsonNull) })
        assertEquals(200, request("/api/services/light/toggle", light).first)
        assertEquals(1, home.calls().size)
    }

    @Test
    fun `signing in returns to the app with a code`() {
        assertEquals(1, request("/auth/providers", token = null).second!!.jsonObject.getValue("providers").jsonArray.size)
        val page = client.newCall(Request.Builder().url(server.url("/auth/authorize?redirect_uri=app://back&state=s1")).build())
            .execute().use { it.body.string() }
        assertTrue(page, Regex("""href="app://back\?code=[^&"]+&amp;state=s1"""").containsMatchIn(page))
        val session = request("/auth/token", body = JsonNull, token = null).second!!.jsonObject
        assertEquals("fake-session", session.getValue("access_token").text)
    }

    @Test
    fun acceptsAnyTokenButNone() {
        assertEquals("API running.", get("/api/").jsonObject["message"]!!.text)
        assertEquals(401, request("/api/", token = null).first)
        assertEquals(401, request("/api/", token = " ").first)
    }

    @Test
    fun statesAndConfig() {
        assertEquals("Fake Home", get("/api/config").jsonObject["location_name"]!!.text)
        val ids = get("/api/states").jsonArray.map { it.jsonObject["entity_id"]!!.text }
        assertTrue("vacuum.robot" in ids)
        assertEquals("closed", state("cover.garage_door")["state"]!!.text)
        assertEquals(404, request("/api/states/light.nope").first)
    }

    @Test
    fun serviceCallIsLoggedAndChangesState() {
        request("/fake/calls", method = "DELETE")
        val (_, changed) = request("/api/services/switch/toggle", buildJsonObject { put("entity_id", "switch.coffee_maker") })
        assertEquals("on", changed!!.jsonArray[0].jsonObject["state"]!!.text)

        val calls = get("/fake/calls").jsonArray.map { it.jsonObject }
        assertEquals(1, calls.size)
        assertEquals(listOf("switch", "toggle", "switch.coffee_maker"), calls[0].let { listOf(it["domain"]!!.text, it["service"]!!.text, it["entity_ids"]!!.jsonArray[0].text) })
        // The same call on stdout, one JSON line, for `grep -c` checks.
        val line = out.toString().lines().single { it.isNotBlank() }
        assertEquals("toggle", Json.parseToJsonElement(line).jsonObject["service"]!!.text)
    }

    @Test
    fun coverGoesThroughOpening() {
        request("/api/services/cover/open_cover", buildJsonObject { put("entity_id", "cover.bedroom_curtain") })
        assertEquals("opening", state("cover.bedroom_curtain")["state"]!!.text)
        Thread.sleep(700)
        val s = state("cover.bedroom_curtain")
        assertEquals("open", s["state"]!!.text)
        assertEquals("100", s["attributes"]!!.jsonObject["current_position"]!!.text)
    }

    @Test
    fun alarmWantsItsCode() {
        fun call(service: String, code: String?) = request("/api/services/alarm_control_panel/$service", buildJsonObject {
            put("entity_id", "alarm_control_panel.garage")
            code?.let { put("code", it) }
        }).first
        assertEquals(400, call("alarm_disarm", "0000"))
        assertEquals(400, call("alarm_disarm", null))
        assertEquals("armed_away", state("alarm_control_panel.garage")["state"]!!.text)
        assertEquals(200, call("alarm_disarm", "1234"))
        assertEquals("disarmed", state("alarm_control_panel.garage")["state"]!!.text)
        assertEquals(400, call("alarm_arm_home", null))
        assertEquals(200, call("alarm_arm_home", "1234"))
        assertEquals("arming", state("alarm_control_panel.garage")["state"]!!.text)
        Thread.sleep(700)
        assertEquals("armed_home", state("alarm_control_panel.garage")["state"]!!.text)
        // The refused calls are listed too, and the code is in no attribute (the times may have its digits by chance).
        assertEquals(5, get("/fake/calls").jsonArray.size)
        assertTrue("1234" !in state("alarm_control_panel.garage")["attributes"].toString())
    }

    @Test
    fun vacuumReturnsToItsDock() {
        request("/api/services/vacuum/start", buildJsonObject { put("entity_id", "vacuum.robot") })
        assertEquals("Cleaning", state("vacuum.robot")["attributes"]!!.jsonObject["status"]!!.text)
        request("/api/services/vacuum/return_to_base", buildJsonObject { putJsonArray("entity_id") { add(JsonPrimitive("vacuum.robot")) } })
        assertEquals("returning", state("vacuum.robot")["state"]!!.text)
        Thread.sleep(700)
        val s = state("vacuum.robot")
        assertEquals("docked", s["state"]!!.text)
        assertEquals("Charging", s["attributes"]!!.jsonObject["status"]!!.text)
    }

    @Test
    fun mowerReturnsToItsDock() {
        fun call(service: String) = request("/api/services/lawn_mower/$service", buildJsonObject { put("entity_id", "lawn_mower.garden") })
        call("start_mowing")
        assertEquals("mowing", state("lawn_mower.garden")["state"]!!.text)
        call("pause")
        assertEquals("paused", state("lawn_mower.garden")["state"]!!.text)
        call("dock")
        assertEquals("returning", state("lawn_mower.garden")["state"]!!.text)
        Thread.sleep(700)
        assertEquals("docked", state("lawn_mower.garden")["state"]!!.text)
    }

    @Test
    fun noSettleTimeStillEndsOpen() {
        FakeHome(builtInScenario("home")!!, settle = Duration.ZERO).use { quick ->
            repeat(20) {
                quick.callService("cover", "open_cover", buildJsonObject { put("entity_id", "cover.bedroom_curtain") })
                Thread.sleep(50)
                assertEquals("open", quick.state("cover.bedroom_curtain")!!.state)
                quick.callService("cover", "close_cover", buildJsonObject { put("entity_id", "cover.bedroom_curtain") })
                Thread.sleep(50)
                assertEquals("closed", quick.state("cover.bedroom_curtain")!!.state)
            }
        }
    }

    @Test
    fun lightOffClearsBrightnessAndOnBringsItBack() {
        val on = { id: String -> request("/api/services/light/turn_on", buildJsonObject { put("entity_id", id) }) }
        val off = { id: String -> request("/api/services/light/turn_off", buildJsonObject { put("entity_id", id) }) }
        off("light.living_room")
        val dark = state("light.living_room")["attributes"]!!.jsonObject
        assertEquals(JsonNull, dark["brightness"])
        assertEquals(JsonNull, dark["hs_color"])
        on("light.living_room")
        val lit = state("light.living_room")["attributes"]!!.jsonObject
        assertEquals("200", lit["brightness"]!!.text)
        assertEquals("hs", lit["color_mode"]!!.text)
        // No brightness key in the scenario, but dimmable: it comes on at full brightness.
        on("light.bedroom")
        assertEquals("255", state("light.bedroom")["attributes"]!!.jsonObject["brightness"]!!.text)
        // On/off only: no brightness.
        on("light.kitchen_strip")
        assertFalse("brightness" in state("light.kitchen_strip")["attributes"]!!.jsonObject)
    }

    @Test
    fun humidifierTakesItsTargetAndMode() {
        fun attributes() = state("humidifier.bedroom")["attributes"]!!.jsonObject
        request("/api/services/humidifier/set_humidity", buildJsonObject { put("entity_id", "humidifier.bedroom"); put("humidity", 60) })
        request("/api/services/humidifier/set_mode", buildJsonObject { put("entity_id", "humidifier.bedroom"); put("mode", "sleep") })
        assertEquals("60", attributes()["humidity"]!!.text)
        assertEquals("sleep", attributes()["mode"]!!.text)
    }

    @Test
    fun fanTurnsOnAtASpeed() {
        request("/api/services/fan/toggle", buildJsonObject { put("entity_id", "fan.kitchen_hood") })
        val s = state("fan.kitchen_hood")
        assertEquals("on", s["state"]!!.text)
        assertTrue(s["attributes"]!!.jsonObject["percentage"]!!.text.toDouble() > 0)
        request("/api/services/fan/turn_off", buildJsonObject { put("entity_id", "fan.kitchen_hood") })
        assertEquals("0", state("fan.kitchen_hood")["attributes"]!!.jsonObject["percentage"]!!.text)
    }

    @Test
    fun unrecordedEntityHasNoHistory() {
        val scenario = Scenario.parse("""{"entities": [{"entity_id": "sensor.x", "state": "5", "history": false, "attributes": {"state_class": "measurement"}}]}""")
        FakeHome(scenario).use { h ->
            val now = Instant.now()
            assertTrue(h.history("sensor.x", now.minus(Duration.ofDays(1)), now).isEmpty())
            assertTrue(h.statistics("sensor.x", now.minus(Duration.ofDays(1)), now).isEmpty())
        }
    }

    @Test
    fun historyEndsAtTheCurrentState() {
        val start = Instant.now().minus(Duration.ofDays(1)).toString()
        val h = get("/api/history/period/$start?filter_entity_id=sensor.outdoor_temperature&minimal_response").jsonArray
        val points = h[0].jsonArray
        assertTrue(points.size > 20)
        assertEquals("sensor.outdoor_temperature", points[0].jsonObject["entity_id"]!!.text)
        assertEquals("3.4", points.last().jsonObject["state"]!!.text)
    }

    @Test
    fun onOffSensorHasChanges() {
        val start = Instant.now().minus(Duration.ofDays(1)).toString()
        val states = get("/api/history/period/$start?filter_entity_id=binary_sensor.bedroom_window&minimal_response")
            .jsonArray[0].jsonArray.map { it.jsonObject["state"]!!.text }
        assertTrue(states.size > 10)
        assertEquals(setOf("on", "off"), states.toSet())
        assertEquals("off", states.last())
    }

    @Test
    fun groupMembersOfAnArea() {
        val members = get("/fake/areas/hallway").jsonObject["members"]!!.jsonArray.map { it.text }
        assertTrue("vacuum.robot" in members) // through its device
        assertFalse("sensor.robot_battery" in members) // hidden
        assertEquals(404, request("/fake/areas/attic").first)
    }

    @Test
    fun webSocket() {
        val ws = Client()
        assertEquals("auth_ok", ws.login()["type"]!!.text)

        val registry = ws.ask(1, "config/entity_registry/list_for_display")["result"]!!.jsonObject
        val byId = registry["entities"]!!.jsonArray.associateBy { it.jsonObject["ei"]!!.text }.mapValues { it.value.jsonObject }
        assertEquals("1", byId.getValue("sensor.thermostat_signal")["ec"]!!.text)
        assertEquals("true", byId.getValue("sensor.robot_battery")["hb"]!!.text)
        assertEquals("living_room", ws.ask(2, "config/area_registry/list")["result"]!!.jsonArray[0].jsonObject["area_id"]!!.text)
        assertEquals("true", ws.ask(3, "config/device_registry/list")["success"]!!.text)
        val entry = ws.ask(4, "config/entity_registry/get") { put("entity_id", "vacuum.robot") }["result"]!!.jsonObject
        assertEquals("2", entry["options"]!!.jsonObject["vacuum"]!!.jsonObject["area_mapping"]!!.jsonObject["kitchen"]!!.jsonArray[0].text)
        assertEquals("not_found", ws.ask(5, "config/entity_registry/get") { put("entity_id", "light.nope") }["error"]!!.jsonObject["code"]!!.text)
        val entries = ws.ask(7, "config/entity_registry/get_entries") {
            putJsonArray("entity_ids") { listOf("sensor.lawn_mower_battery", "light.nope").forEach { add(JsonPrimitive(it)) } }
        }["result"]!!.jsonObject
        assertEquals("battery", entries["sensor.lawn_mower_battery"]!!.jsonObject["original_device_class"]!!.text)
        assertEquals(JsonNull, entries["light.nope"])
        val stats = ws.ask(6, "recorder/statistics_during_period") {
            put("start_time", Instant.now().minus(Duration.ofDays(7)).toString())
            putJsonArray("statistic_ids") { add(JsonPrimitive("sensor.living_room_temperature")) }
            put("period", "hour")
        }["result"]!!.jsonObject
        assertNotNull(stats["sensor.living_room_temperature"]!!.jsonArray[0].jsonObject["mean"])

        val subscribed = ws.ask(7, "subscribe_entities") { putJsonArray("entity_ids") { add(JsonPrimitive("light.kitchen_strip")) } }
        assertEquals("true", subscribed["success"]!!.text)
        assertEquals(setOf("light.kitchen_strip"), ws.receive()["event"]!!.jsonObject["a"]!!.jsonObject.keys)
        request("/api/services/light/turn_on", buildJsonObject { put("entity_id", "light.kitchen_strip") })
        val change = ws.receive()
        assertEquals("7", change["id"]!!.text)
        assertEquals("on", change["event"]!!.jsonObject["c"]!!.jsonObject["light.kitchen_strip"]!!.jsonObject["+"]!!.jsonObject["s"]!!.text)
    }

    @Test
    fun webSocketRejectsAnEmptyToken() {
        val ws = Client()
        assertEquals("auth_required", ws.receive()["type"]!!.text)
        ws.send(buildJsonObject { put("type", "auth"); put("access_token", "") })
        assertEquals("auth_invalid", ws.receive()["type"]!!.text)
    }

    /** A WebSocket client of /api/websocket, as the app is. */
    private inner class Client {
        private val messages = LinkedBlockingQueue<JsonObject>()
        private val socket: WebSocket = client.newWebSocket(
            Request.Builder().url(server.url("/api/websocket")).build(),
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    messages += Json.parseToJsonElement(text).jsonObject
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = Unit
            },
        )

        fun receive(): JsonObject = messages.poll(5, TimeUnit.SECONDS) ?: error("no message in 5 s")

        fun send(message: JsonObject) = check(socket.send(message.toString()))

        fun login(): JsonObject {
            assertEquals("auth_required", receive()["type"]!!.text)
            send(buildJsonObject { put("type", "auth"); put("access_token", TOKEN) })
            return receive()
        }

        fun ask(id: Int, type: String, extra: JsonObjectBuilder.() -> Unit = {}): JsonObject {
            send(buildJsonObject { put("id", id); put("type", type); extra() })
            return receive()
        }
    }

    private companion object {
        const val TOKEN = "fake-token"
    }
}
