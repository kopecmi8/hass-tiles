package io.github.kopecmi8.hasstiles.ha

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.kopecmi8.hasstiles.data.ServerSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/** Commands over a WebSocket of their own, and the ways the connection can end before they are answered. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HaSocketTest {

    /** What Home Assistant does with each message after `auth_required`. */
    private var onMessage: (WebSocket, String) -> Unit = { _, _ -> }

    /** What it still sends when the app closes the connection. */
    private var beforeClosing: (WebSocket) -> Unit = {}

    /** How the handshake is refused; null when it isn't. */
    private var refusal: MockResponse? = null
    private val received = CopyOnWriteArrayList<String>()

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.url.encodedPath != "/api/websocket") MockResponse(body = "{}")
                else refusal ?: MockResponse.Builder().webSocketUpgrade(Socket()).build()
        }
    }

    private inner class Socket : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send("""{"type":"auth_required"}""")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            received += text
            onMessage.invoke(webSocket, text)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            beforeClosing(webSocket)
            webSocket.close(code, reason)
        }
    }

    private val url get() = "http://127.0.0.1:${server.port}"
    private val settings get() = ServerSettings(homeUrl = url, token = "socket-token")

    @Before
    fun setUp() {
        HaEndpoint.init(ApplicationProvider.getApplicationContext<Application>())
        HaEndpoint.invalidate()
        TokenRejection.forget()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
        HaEndpoint.invalidate()
        TokenRejection.forget()
        Reachability.reached()
    }

    private fun ask(vararg types: String) =
        runBlocking { HaSocket.ask(url, "socket-token", types.map { buildJsonObject { put("type", it) } }) }

    private fun signIn(then: (WebSocket, String) -> Unit) {
        onMessage = { socket, text -> if ("\"auth\"" in text) socket.send("""{"type":"auth_ok"}""") else then(socket, text) }
    }

    @Test
    fun `answers come in the order of the commands, an error with what Home Assistant says`() {
        signIn { socket, text ->
            // The second first.
            if ("\"b\"" in text) {
                socket.send("""{"id":2,"type":"result","success":false,"error":{"code":"not_found","message":"No b"}}""")
                socket.send("""{"id":1,"type":"result","success":true,"result":"A"}""")
            }
        }
        val asked = ask("a", "b")
        assertEquals(listOf(Answer(JsonPrimitive("A")), Answer(null, "not_found", "No b")), asked.answers)
        assertEquals(null, asked.end)
        assertEquals("""{"type":"auth","access_token":"socket-token"}""", received.first())
    }

    @Test
    fun `when Home Assistant closes the connection partway, what came is kept and nothing waits`() {
        signIn { socket, text ->
            if ("\"b\"" in text) {
                socket.send("""{"id":1,"type":"result","success":true,"result":"A"}""")
                socket.close(1001, "Restarting")
            }
        }
        val asked = ask("a", "b")
        assertEquals(listOf(Answer(JsonPrimitive("A")), null), asked.answers)
        assertTrue(asked.end is HaSocket.End.Lost)
    }

    @Test
    fun `a sensor's statistics and the areas don't wait when Home Assistant closes the connection`() {
        signIn { socket, _ -> socket.close(1001, "Restarting") }
        val start = System.nanoTime()
        runBlocking {
            assertEquals(null, HaHistory.statistics(settings, "sensor.a", Instant.EPOCH, Instant.EPOCH.plusSeconds(60)))
            assertEquals(null, HaRegistry.load(settings))
        }
        // They gave up only after 15 and 10 s.
        assertTrue((System.nanoTime() - start) / 1_000_000 < 8_000)
    }

    @Test
    fun `a rejected token is told apart, and not used again`() {
        onMessage = { socket, _ -> socket.send("""{"type":"auth_invalid","message":"Invalid access token"}""") }
        assertEquals("Invalid access token", (ask("a").end as HaSocket.End.Rejected).reason)

        runBlocking { assertEquals(null, HaRegistry.load(settings)) }
        assertTrue(TokenRejection.isKnownRejected("socket-token"))
        // Sent by the two above, and no more once it is known.
        runBlocking { assertEquals(null, HaRegistry.load(settings)) }
        assertEquals(2, received.size)
        TokenRejection.forget()
        assertThrows(HaException.Unauthorized::class.java) {
            runBlocking { HaHistory.statistics(settings, "sensor.a", Instant.EPOCH, Instant.EPOCH.plusSeconds(60)) }
        }
        assertTrue(TokenRejection.isKnownRejected("socket-token"))
        assertEquals(3, received.size)
    }

    @Test
    fun `a token rejected after nobody waits any more is still not used again`() {
        beforeClosing = { it.send("""{"type":"auth_invalid","message":"Invalid access token"}""") }
        runBlocking {
            val asking = launch(Dispatchers.Default) { HaRegistry.load(settings) }
            withTimeout(10_000) { while (received.isEmpty()) delay(10) }
            asking.cancel()
            withTimeout(5_000) { while (!TokenRejection.isKnownRejected("socket-token")) delay(10) }
        }
    }

    @Test
    fun `a proxy that refuses only the WebSocket doesn't make the token rejected`() {
        refusal = MockResponse(code = 401)
        runBlocking {
            assertEquals(null, HaHistory.statistics(settings, "sensor.a", Instant.EPOCH, Instant.EPOCH.plusSeconds(60)))
            assertEquals(null, HaRegistry.load(settings))
        }
        assertEquals(false, TokenRejection.isKnownRejected("socket-token"))
    }

    @Test
    fun `a handshake refused with 401 is a rejection, a redirect names the other address`() {
        refusal = MockResponse(code = 401)
        assertTrue((ask("a").end as HaSocket.End.Rejected).refusal != null)

        refusal = MockResponse.Builder().code(302).addHeader("Location", "https://ha.example.com/api/websocket").build()
        val lost = ask("a").end as HaSocket.End.Lost
        assertEquals("https://ha.example.com", (lost.cause as HaException.Redirected).to)
    }
}
