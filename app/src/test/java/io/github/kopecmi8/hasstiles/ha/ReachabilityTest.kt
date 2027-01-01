package io.github.kopecmi8.hasstiles.ha

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.kopecmi8.hasstiles.data.ServerSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** What counts as Home Assistant being reachable. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ReachabilityTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val webSockets = AtomicInteger()

    /** Home Assistant is down, and the proxy in front of it says so. */
    @Volatile
    private var badGateway = false

    /** How it refuses the WebSocket. */
    @Volatile
    private var noWebSocket = "400 Bad Request"

    /** Answers every request with an empty list, but no WebSocket, like a proxy that doesn't pass them on. */
    private val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress()).also { server ->
        thread(isDaemon = true) {
            while (true) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                // An accept() already waiting when the socket is closed may still take one more connection.
                if (server.isClosed) {
                    s.close()
                    break
                }
                thread(isDaemon = true) {
                    s.use {
                        val path = s.getInputStream().bufferedReader().run {
                            readLine().orEmpty().also { while (!readLine().isNullOrEmpty()) Unit }
                        }
                        val status = if (badGateway) "502 Bad Gateway" else if ("websocket" in path) noWebSocket else "200 OK"
                        s.getOutputStream().write("HTTP/1.1 $status\r\nContent-Length: 2\r\nConnection: close\r\n\r\n[]".toByteArray())
                        if ("websocket" in path) webSockets.incrementAndGet()
                    }
                }
            }
        }
    }
    private val server = ServerSettings(homeUrl = "", remoteUrl = "http://127.0.0.1:${socket.localPort}", token = "reachable")

    @Before
    fun setUp() {
        HaEndpoint.init(app)
        HaEndpoint.invalidate()
        Reachability.init(app)
        LiveStatusHolder.status.value = LiveStatus.OFF
    }

    @After
    fun tearDown() {
        socket.close()
        Reachability.reached()
        LiveStatusHolder.status.value = LiveStatus.OFF
    }

    private fun callFails() = assertTrue(
        runCatching { runBlocking { HaRestClient(server).callService("light", "turn_on", JsonObject(emptyMap())) } }
            .exceptionOrNull() is IOException,
    )

    @Test
    fun `a call that worked ends offline, one that found nobody starts it`() {
        Reachability.lost()
        runBlocking { HaRestClient(server).callService("light", "turn_on", JsonObject(emptyMap())) }
        assertFalse(Reachability.offline.value)

        socket.close()
        callFails()
        assertTrue(Reachability.offline.value)
    }

    @Test
    fun `a proxy saying that Home Assistant is down is offline`() {
        runBlocking { HaRestClient(server).states() }
        assertFalse(Reachability.offline.value)
        badGateway = true
        callFails()
        assertTrue(Reachability.offline.value)
        // The address was dropped, so the next request probes it, and doesn't take the 502 for an answer.
        callFails()
        assertTrue(Reachability.offline.value)
    }

    @Test
    fun `an address that answers ends offline even when it refuses the WebSocket`() = runBlocking {
        Reachability.lost()
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        try {
            HaLiveConnection(scope).start(server, setOf("light.a"))
            withTimeout(10_000) { while (Reachability.offline.value) delay(50) }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `one failed call doesn't outweigh an open live connection`() {
        LiveStatusHolder.status.value = LiveStatus.CONNECTED
        socket.close()
        callFails()
        assertFalse(Reachability.offline.value)
    }

    @Test
    fun `offline survives the end of the process`() {
        Reachability.lost()
        Reachability.init(app)
        assertTrue(Reachability.offline.value)
    }

    @Test
    fun `a WebSocket refused by something that answers isn't offline`() = runBlocking {
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        try {
            HaLiveConnection(scope).start(server, setOf("light.a"))
            withTimeout(20_000) { while (webSockets.get() < 3) delay(50) }
            assertFalse(Reachability.offline.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `a WebSocket redirected elsewhere isn't blocked, the app says where it leads`() = runBlocking {
        noWebSocket = "301 Moved Permanently\r\nLocation: https://elsewhere.example/api/websocket"
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        try {
            HaLiveConnection(scope).start(server, setOf("light.a"))
            withTimeout(30_000) { while (webSockets.get() < 4) delay(50) }
            assertFalse(LiveStatusHolder.status.value == LiveStatus.BLOCKED)
        } finally {
            scope.cancel()
            HaEndpoint.settingsSaved()
        }
    }

    @Test
    fun `a proxy that refuses the WebSocket with 401 doesn't stop the rest of the app`() = runBlocking {
        noWebSocket = "401 Unauthorized"
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        try {
            HaLiveConnection(scope).start(server, setOf("light.a"))
            // It goes on trying: the token wasn't sent, so none of these is a failed login.
            withTimeout(20_000) { while (LiveStatusHolder.status.value != LiveStatus.BLOCKED) delay(50) }
            assertTrue(webSockets.get() >= 3)
            assertFalse(TokenRejection.isKnownRejected(server.token))
            HaRestClient(server).states()
            assertFalse(Reachability.offline.value)
        } finally {
            scope.cancel()
            TokenRejection.forget()
        }
    }
}
