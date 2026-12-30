package io.github.kopecmi8.hasstiles.ha

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.kopecmi8.hasstiles.data.ServerSettings
import kotlinx.coroutines.runBlocking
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
import java.util.concurrent.atomic.AtomicInteger

/** One entity Home Assistant can't turn into JSON breaks its REST list of states, but not the WebSocket's. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class StatesFallbackTest {

    private var status = 500
    private var getStates = """"success":true,"result":[{"entity_id":"light.desk","state":"on","attributes":{"friendly_name":"Desk"}}]"""
    private val sockets = AtomicInteger()

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/api/websocket" -> MockResponse.Builder().webSocketUpgrade(Socket()).build()
                "/api/states" -> MockResponse(code = status, body = if (status == 200) "[]" else "500 Internal Server Error")
                else -> MockResponse(body = "{}")
            }
        }
    }

    private inner class Socket : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            sockets.incrementAndGet()
            webSocket.send("""{"type":"auth_required"}""")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if ("\"auth\"" in text) webSocket.send("""{"type":"auth_ok"}""")
            if ("\"get_states\"" in text) webSocket.send("""{"id":1,"type":"result",$getStates}""")
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, reason)
        }
    }

    @Before
    fun setUp() {
        HaEndpoint.init(ApplicationProvider.getApplicationContext<Application>())
        HaEndpoint.invalidate()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
        HaEndpoint.invalidate()
        Reachability.reached()
    }

    private fun load() = runBlocking {
        runCatching { HaRestClient(ServerSettings(homeUrl = "http://127.0.0.1:${server.port}", token = "states-token")).states() }
    }

    @Test
    fun `a 500 loads the states over the WebSocket, not as a complete list`() {
        val loaded = load().getOrThrow()
        assertEquals(listOf("light.desk"), loaded.all.map { it.entityId })
        assertEquals("on", loaded.all.single().state)
        assertFalse(loaded.complete)
    }

    @Test
    fun `when the WebSocket fails too, the 500 is what went wrong`() {
        getStates = """"success":false,"error":{"code":"unknown_error"}"""
        assertEquals(500, (load().exceptionOrNull() as HaException.Http).code)
    }

    @Test
    fun `a list that loads, and another error, need no WebSocket`() {
        status = 200
        assertTrue(load().getOrThrow().complete)
        status = 404
        assertEquals(404, (load().exceptionOrNull() as HaException.Http).code)
        assertEquals(0, sockets.get())
    }
}
