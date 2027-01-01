package io.github.kopecmi8.hasstiles.ha

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.string
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** What Home Assistant pushes over the WebSocket ends up in [StateRepository], which the widgets show. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LiveUpdatesTest {

    /** What the app sent, over all its connections. */
    private val received = LinkedBlockingQueue<String>()
    /** The server's end of each connection the app opened. */
    private val connections = LinkedBlockingQueue<WebSocket>()

    private val refused = AtomicInteger()

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.url.encodedPath == "/api/websocket") {
                    refusal?.also { refused.incrementAndGet() } ?: MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            connections += webSocket
                            webSocket.send("""{"type":"auth_required","ha_version":"2026.12.3"}""")
                        }

                        override fun onMessage(webSocket: WebSocket, text: String) {
                            received += text
                        }

                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            webSocket.close(code, reason)
                        }
                    }).build()
                } else {
                    MockResponse.Builder().body("{}").build()
                }
        }
    }
    /** How the WebSocket is refused; null when it isn't. */
    @Volatile
    private var refusal: MockResponse? = null
    private val scope = CoroutineScope(Job() + Dispatchers.Default)

    @Before
    fun setUp() {
        HaEndpoint.init(ApplicationProvider.getApplicationContext<Application>())
        HaEndpoint.invalidate()
        forget()
        server.start()
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
        forget()
        HaEndpoint.invalidate()
        Reachability.reached()
        LiveStatusHolder.status.value = LiveStatus.OFF
        LiveStatusHolder.haVersion = null
    }

    // Removed, and then no longer known as missing either.
    private fun forget() = listOf(LIGHT, SENSOR, THERMOSTAT).forEach {
        StateRepository.upsert(EntityState(it, "forgotten"))
        StateRepository.change(it) { null }
    }

    private fun next(): String = checkNotNull(received.poll(10, TimeUnit.SECONDS)) { "the app sent nothing" }

    /** Lets the app in and sends it the states it asked for. */
    private fun accept(light: String): WebSocket {
        val socket = checkNotNull(connections.poll(15, TimeUnit.SECONDS)) { "the app didn't connect" }
        val auth = next()
        assertTrue(auth, "\"auth\"" in auth && "\"live-token\"" in auth)
        socket.send("""{"type":"auth_ok","ha_version":"2026.12.3"}""")
        val subscribe = next()
        assertTrue(subscribe, "\"subscribe_entities\"" in subscribe && LIGHT in subscribe && SENSOR in subscribe)
        socket.send("""{"id":1,"type":"result","success":true,"result":null}""")
        socket.event(
            """{"a":{
                "$LIGHT":{"s":"$light","a":{"friendly_name":"Desk lamp","brightness":120,"effect":"rainbow"},"c":"01","lc":100.5},
                "$SENSOR":{"s":"20.1","a":{"unit_of_measurement":"°C"},"c":"02","lc":100.5}}}""",
        )
        return socket
    }

    private fun WebSocket.event(event: String) = send("""{"id":1,"type":"event","event":$event}""")

    private fun connect(): WebSocket {
        HaLiveConnection(scope).start(
            ServerSettings(homeUrl = "", remoteUrl = server.url("/").toString().trimEnd('/'), token = "live-token"),
            setOf(LIGHT, SENSOR),
        )
        return accept(light = "on")
    }

    private fun states(until: (Map<String, EntityState>) -> Boolean): Map<String, EntityState> =
        runBlocking { withTimeout(10_000) { StateRepository.states.first(until) } }

    @Test
    fun `the states sent on connecting are taken in`() {
        connect()
        val states = states { LIGHT in it && SENSOR in it }
        assertEquals("on", states.getValue(LIGHT).state)
        assertEquals("Desk lamp", states.getValue(LIGHT).friendlyName)
        assertEquals("100.5", states.getValue(LIGHT).lastChanged)
        assertEquals("20.1", states.getValue(SENSOR).state)
        assertEquals(LiveStatus.CONNECTED, LiveStatusHolder.status.value)
        assertEquals("2026.12.3", LiveStatusHolder.haVersion)
    }

    @Test
    fun `a change updates only what it names`() {
        val ha = connect()
        states { SENSOR in it }
        ha.event("""{"c":{"$LIGHT":{"+":{"s":"off","lc":200.5,"a":{"brightness":null}},"-":{"a":["effect"]}}}}""")

        val states = states { it[LIGHT]?.state == "off" }
        val light = states.getValue(LIGHT)
        assertEquals("Desk lamp", light.friendlyName)
        assertEquals(null, light.attributes.string("brightness"))
        assertFalse("effect" in light.attributes)
        assertEquals("200.5", light.lastChanged)
        assertEquals("20.1", states.getValue(SENSOR).state)
    }

    @Test
    fun `a change of an attribute alone keeps the state`() {
        val ha = connect()
        states { SENSOR in it }
        ha.event("""{"c":{"$LIGHT":{"+":{"a":{"brightness":30},"lu":201.5}}}}""")

        val light = states { it[LIGHT]?.attributes?.string("brightness") == "30" }.getValue(LIGHT)
        assertEquals("on", light.state)
        assertEquals("rainbow", light.attributes.string("effect"))
        assertEquals("100.5", light.lastChanged)
    }

    @Test
    fun `an entity removed in Home Assistant is missing`() {
        val ha = connect()
        states { SENSOR in it }
        ha.event("""{"r":["$SENSOR"]}""")

        val states = states { SENSOR !in it }
        assertTrue(LIGHT in states)
        runBlocking { withTimeout(10_000) { StateRepository.missing.first { SENSOR in it } } }
    }

    @Test
    fun `with a thermostat it asks what unit its temperatures are in`() {
        HaLiveConnection(scope).start(
            ServerSettings(homeUrl = "", remoteUrl = server.url("/").toString().trimEnd('/'), token = "live-token"),
            setOf(LIGHT, SENSOR, THERMOSTAT),
        )
        val ha = accept(light = "on")
        val ask = next()
        assertTrue(ask, "\"get_config\"" in ask && "\"id\":2" in ask)
        ha.event("""{"a":{"$THERMOSTAT":{"s":"heat","a":{"current_temperature":21.5},"c":"03","lc":100.5}}}""")
        ha.send("""{"id":2,"type":"result","success":true,"result":{"unit_system":{"temperature":"°F"}}}""")

        states { it[THERMOSTAT]?.temperatureUnit == "°F" }
        ha.event("""{"c":{"$THERMOSTAT":{"+":{"a":{"current_temperature":22}}}}}""")
        val changed = states { it[THERMOSTAT]?.attributes?.string("current_temperature") == "22" }
        assertEquals("°F", changed.getValue(THERMOSTAT).temperatureUnit)
    }

    @Test
    fun `after the connection drops it comes back with what changed meanwhile`() {
        val ha = connect()
        states { it[LIGHT]?.state == "on" }
        ha.close(1001, "Home Assistant is restarting")

        val again = accept(light = "off")
        states { it[LIGHT]?.state == "off" }
        again.event("""{"c":{"$LIGHT":{"+":{"s":"on","lc":300.5}}}}""")
        states { it[LIGHT]?.state == "on" }
    }

    @Test
    fun `while Home Assistant restarts it is tried often, later and without a connection before less so`() {
        fun waits(sinceLostMs: Long?) = generateSequence(2_000L) { HaLiveConnection.nextBackoff(it, sinceLostMs) }.take(7).toList()
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 10_000L, 10_000L, 10_000L, 10_000L), waits(sinceLostMs = 60_000))
        val slower = listOf(2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L)
        assertEquals(slower, waits(sinceLostMs = 10 * 60_000))
        assertEquals(slower, waits(sinceLostMs = null))
    }

    private fun start() = HaLiveConnection(scope).start(
        ServerSettings(homeUrl = "", remoteUrl = server.url("/").toString().trimEnd('/'), token = "live-token"),
        setOf(LIGHT, SENSOR),
    )

    @Test
    fun `a proxy that doesn't pass the WebSocket on is told apart after a few tries, until it does`() {
        refusal = MockResponse(code = 400)
        start()
        runBlocking { withTimeout(20_000) { LiveStatusHolder.status.first { it == LiveStatus.WEBSOCKET_BLOCKED } } }
        assertEquals(3, refused.get())
        assertFalse(Reachability.offline.value)

        // Not "connecting" in between: the message would come and go with each try.
        val next = scope.async { LiveStatusHolder.status.first { it != LiveStatus.WEBSOCKET_BLOCKED } }
        refusal = null
        accept(light = "on")
        assertEquals(LiveStatus.CONNECTED, runBlocking { withTimeout(10_000) { next.await() } })
    }

    @Test
    fun `a restarting Home Assistant behind a proxy, or a redirect, isn't taken for a blocked WebSocket`() {
        fun lost(cause: IOException, status: Int?) = HaLiveConnection.isNotPassed(HaSocket.End.Lost(cause, status))
        assertFalse(lost(IOException("Bad gateway"), 502))
        assertFalse(lost(HaException.Redirected("http://ha.example.com", "https://ha.example.com"), 301))
        assertTrue(lost(IOException("Bad request"), 400))
        // Let in, and then closed before signing in.
        assertTrue(lost(IOException("closed"), null))
    }

    private companion object {
        const val LIGHT = "light.desk"
        const val THERMOSTAT = "climate.room"
        const val SENSOR = "sensor.room_temperature"
    }
}
