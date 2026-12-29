package io.github.kopecmi8.hasstiles.ha

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.kopecmi8.hasstiles.data.ServerSettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.coroutines.CoroutineContext

/** Redirects and reused connections, against a minimal HTTP/1.1 server that checks the token like HA. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HaRedirectTest {

    /** Redirects paths in [redirects] to the given Location; elsewhere answers 200, or 401 without a token. */
    private class Server(redirects: Map<String, String> = emptyMap()) {
        private val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        /** Can be changed later, like a proxy's configuration. */
        @Volatile
        var redirects = redirects
        val requests = CopyOnWriteArrayList<String>()
        val connections = AtomicInteger()
        val url get() = "http://127.0.0.1:${socket.localPort}"

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val s = runCatching { socket.accept() }.getOrNull() ?: break
                    connections.incrementAndGet()
                    thread(isDaemon = true) { runCatching { serve(s) } }
                }
            }
        }

        private fun serve(s: Socket) {
            val reader = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            while (true) {
                val requestLine = reader.readLine() ?: return
                val headers = generateSequence { reader.readLine()?.ifEmpty { null } }.toList()
                val length = headers.firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                    ?.substringAfter(':')?.trim()?.toInt() ?: 0
                repeat(length) { reader.read() }
                requests += requestLine
                val target = redirects[requestLine.split(' ')[1]]
                val hasToken = headers.any { it.equals("Authorization: Bearer t", ignoreCase = true) }
                val (status, extra) = when {
                    target != null -> "307 Temporary Redirect" to "Location: $target\r\n"
                    hasToken -> "200 OK" to ""
                    else -> "401 Unauthorized" to ""
                }
                val body = """{"location_name":"Home"}"""
                s.getOutputStream().write("HTTP/1.1 $status\r\n${extra}Content-Length: ${body.length}\r\n\r\n$body".toByteArray())
                s.getOutputStream().flush()
            }
        }

        fun close() = socket.close()
    }

    private val servers = mutableListOf<Server>()

    private fun server(redirects: Map<String, String> = emptyMap()) = Server(redirects).also { servers += it }

    private fun client(server: Server) =
        HaRestClient(ServerSettings(homeUrl = server.url, token = "t"), fixedBaseUrl = server.url)

    private fun redirectOf(block: suspend () -> Unit): HaException.Redirected {
        try {
            runBlocking { block() }
        } catch (e: HaException.Redirected) {
            return e
        }
        fail("Not reported as a redirect")
        error("unreachable")
    }

    @After
    fun tearDown() {
        servers.forEach(Server::close)
        HaHttp.dropIdleConnections()
        HaEndpoint.invalidate()
        TokenRejection.forget()
        ConnectionPlace.record(null)
    }

    @Test
    fun `a home address that answers later is used again, and items for home show`() = runBlocking {
        val away = server()
        val home = server(mapOf("/api/" to "${away.url}/api/"))
        val settings = ServerSettings(homeUrl = home.url, remoteUrl = away.url, token = "t")
        HaEndpoint.init(ApplicationProvider.getApplicationContext())
        assertEquals(away.url, HaEndpoint.resolve(settings))
        assertEquals(false, ConnectionPlace.home.value)

        assertTrue("home doesn't answer yet: try again", HaEndpoint.recheckHome(settings))
        assertEquals(HaEndpoint.Kind.REMOTE, HaEndpoint.active.value?.kind)

        home.redirects = emptyMap()
        assertFalse(HaEndpoint.recheckHome(settings))
        assertEquals(home.url, HaEndpoint.resolve(settings))
        assertEquals(true, ConnectionPlace.home.value)
    }

    @Test
    fun `a redirect to another address is not a rejected token and never reaches it`() {
        val target = server()
        val old = server(mapOf("/api/config" to "${target.url}/api/config?secret=1"))
        val e = redirectOf { client(old).check() }
        assertEquals(old.url, e.from)
        // Without the path and query.
        assertEquals(target.url, e.to)
        assertEquals(HaFailure.REDIRECTED, TokenRules.of(e))
        assertFalse(TokenRejection.isKnownRejected("t"))
        // Without the token it would be a failed login there.
        assertTrue(target.requests.isEmpty())
    }

    @Test
    fun `a service call is not redirected to another address either`() {
        val target = server()
        val old = server(mapOf("/api/services/light/toggle" to "${target.url}/api/services/light/toggle"))
        redirectOf { client(old).callService("light", "toggle", JsonObject(emptyMap())) }
        assertTrue(target.requests.isEmpty())
        assertEquals(1, old.requests.size)
    }

    @Test
    fun `a redirect from http to https on the same host is reported with the address to use`() {
        val old = server(mapOf("/api/config" to "https://127.0.0.1/api/config"))
        assertEquals("https://127.0.0.1", redirectOf { client(old).check() }.to)
    }

    @Test
    fun `a redirect within the same address is followed with the token`() {
        val s = server(mapOf("/api/config" to "/ha/api/config"))
        assertEquals("Home", runBlocking { client(s).check() })
        assertEquals(listOf("GET /api/config HTTP/1.1", "GET /ha/api/config HTTP/1.1"), s.requests)
    }

    @Test
    fun `choosing an address reports a redirect until one works`() {
        HaEndpoint.init(ApplicationProvider.getApplicationContext())
        val target = server()
        val old = server(mapOf("/api/" to "${target.url}/api/"))
        val closed = server().also { it.close() }
        // The redirect says more than the other address not answering.
        val settings = ServerSettings(homeUrl = old.url, remoteUrl = closed.url, token = "t")
        redirectOf { HaEndpoint.resolve(settings) }
        assertEquals(target.url, HaEndpoint.redirected.value?.to)
        assertTrue(target.requests.isEmpty())

        // The other address works: nothing to report.
        assertEquals(target.url, runBlocking { HaEndpoint.resolve(settings.copy(remoteUrl = target.url)) })
        assertNull(HaEndpoint.redirected.value)
    }

    @Test
    fun `a caller whose thread ends while an address is tried doesn't keep others from getting one`() {
        HaEndpoint.init(ApplicationProvider.getApplicationContext())
        // Runs what is given to it until it is over, as the main thread of a test does.
        val main = Executors.newSingleThreadExecutor()
        val over = AtomicBoolean()
        val dispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                if (!over.get()) main.execute(block)
            }
        }
        // Takes the connection and doesn't answer.
        val silent = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val caller = CoroutineScope(dispatcher).launch {
            HaEndpoint.resolve(ServerSettings(homeUrl = "http://127.0.0.1:${silent.localPort}", token = "t"))
        }
        val asked = silent.accept()
        over.set(true)
        caller.cancel()
        asked.close()
        silent.close()

        val s = server()
        val url = runBlocking { withTimeoutOrNull(10_000) { HaEndpoint.resolve(ServerSettings(homeUrl = s.url, token = "t")) } }

        assertEquals(s.url, url)
        main.shutdown()
    }

    @Test
    fun `an address in use that starts to redirect gives way to the other one, or is reported`() {
        HaEndpoint.init(ApplicationProvider.getApplicationContext())
        val target = server()
        val old = server()
        val other = server()
        val settings = ServerSettings(homeUrl = old.url, remoteUrl = other.url, token = "t")
        runBlocking { HaRestClient(settings).check() }
        val inUse = if (HaEndpoint.active.value?.url == old.url) old else other
        val spare = if (inUse === old) other else old

        inUse.redirects = mapOf("/api/" to "${target.url}/api/", "/api/config" to "${target.url}/api/config")
        assertEquals("Home", runBlocking { HaRestClient(settings).check() })
        assertEquals(spare.url, HaEndpoint.active.value?.url)
        assertNull(HaEndpoint.redirected.value)

        spare.redirects = inUse.redirects
        redirectOf { HaRestClient(settings).check() }
        assertEquals(target.url, HaEndpoint.redirected.value?.to)
        assertTrue(target.requests.isEmpty())
    }

    @Test
    fun `a WebSocket is not redirected to another address, which would ask for the token`() {
        val target = server()
        val old = server(mapOf("/api/websocket" to "${target.url}/api/websocket"))
        val failure = CompletableFuture<Response?>()
        HaHttp.openWebSocket(old.url, object : WebSocketListener() {
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                failure.complete(response)
            }
        })
        val response = failure.get(10, TimeUnit.SECONDS)
        assertEquals(target.url, response?.let(HaHttp::redirectElsewhere)?.to)
        assertTrue(target.requests.isEmpty())
    }

    @Test
    fun `a kept connection is reused until the network changes`() {
        val s = server()
        runBlocking {
            client(s).check()
            client(s).check()
            assertEquals(1, s.connections.get())
            HaHttp.dropIdleConnections()
            client(s).check()
        }
        assertEquals(2, s.connections.get())
    }
}
