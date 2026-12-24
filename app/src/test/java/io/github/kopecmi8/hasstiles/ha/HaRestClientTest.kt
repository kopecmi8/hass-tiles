package io.github.kopecmi8.hasstiles.ha

import android.app.Application
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.StateRepository
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** HaRestClient against a minimal HTTP/1.1 server on localhost, no new dependencies. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HaRestClientTest {

    /**
     * Answers every request, with [status] (a body like HA's for errors); a POST [breakOnPost] gets
     * its connection reset instead, and a POST [silentOnPost] no answer for a long time.
     */
    private class Server(private val breakOnPost: Boolean, private val status: Int = 200, private val silentOnPost: Boolean = false) {
        private val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val url get() = "http://127.0.0.1:${socket.localPort}"

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val s = runCatching { socket.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { runCatching { serve(s) } }
                }
            }
        }

        private fun InputStream.line(): String? {
            val out = StringBuilder()
            while (true) {
                val c = read()
                if (c == -1) return if (out.isEmpty()) null else out.toString()
                if (c == '\n'.code) return out.toString().trimEnd('\r')
                out.append(c.toChar())
            }
        }

        private fun serve(s: Socket) {
            val input = s.getInputStream()
            while (true) {
                val requestLine = input.line() ?: return
                var length = 0
                while (true) {
                    val header = input.line() ?: return
                    if (header.isEmpty()) break
                    if (header.startsWith("Content-Length:", ignoreCase = true)) length = header.substringAfter(':').trim().toInt()
                }
                repeat(length) { input.read() }
                requests += requestLine
                if (silentOnPost && requestLine.startsWith("POST")) return Thread.sleep(5_000)
                if (breakOnPost && requestLine.startsWith("POST")) {
                    // HA ran the service, then the connection died before its answer.
                    s.setSoLinger(true, 0)
                    s.close()
                    return
                }
                val body = when {
                    status != 200 -> "$status: Error"
                    requestLine.startsWith("POST") -> "[]"
                    "/api/config" in requestLine -> """{"unit_system":{"temperature":"K"}}"""
                    else -> """{"entity_id":"light.x","state":"on"}"""
                }
                s.getOutputStream().write("HTTP/1.1 $status X\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
                s.getOutputStream().flush()
            }
        }

        fun close() = socket.close()
    }

    private val servers = mutableListOf<Server>()

    @After
    fun tearDown() {
        servers.forEach(Server::close)
        TokenRejection.forget()
    }

    private fun client(server: Server, tokenRejected: Boolean = false) =
        HaRestClient(ServerSettings(homeUrl = server.url, token = "t", tokenRejected = tokenRejected), fixedBaseUrl = server.url)

    @Test
    fun `401 is a rejected token`() {
        val server = Server(breakOnPost = false, status = 401).also { servers += it }
        val result = runBlocking { runCatching { client(server).states() } }
        assertTrue("$result", result.exceptionOrNull() is HaException.Unauthorized)
    }

    @Test
    fun `a 401 from an address that may not be Home Assistant doesn't mark the token`() {
        val server = Server(breakOnPost = false, status = 401).also { servers += it }
        val settings = ServerSettings(homeUrl = server.url, token = "t")
        fun check(records: Boolean) = runBlocking {
            runCatching { HaRestClient(settings, fixedBaseUrl = server.url, recordsRejection = records).check() }.exceptionOrNull()
        }
        assertTrue(check(records = false) is HaException.Unauthorized)
        assertFalse(TokenRejection.isKnownRejected("t"))
        assertTrue(check(records = true) is HaException.Unauthorized)
        assertTrue(TokenRejection.isKnownRejected("t"))
    }

    @Test
    fun `thermostats get the unit of temperature from Home Assistant's settings, and keep it when that fails`() {
        StateRepository.upsert(EntityState("climate.x", "heat"))
        fun load(status: Int): String? {
            val server = Server(breakOnPost = false, status = status).also { servers += it }
            runBlocking { client(server).loadTemperatureUnit() }
            return StateRepository.states.value.getValue("climate.x").temperatureUnit
        }
        assertEquals("K", load(200))
        assertEquals("K", load(500))
        StateRepository.change("climate.x") { null }
    }

    @Test
    fun `403 and 5xx are not a rejected token`() {
        for (status in listOf(403, 500, 502, 503)) {
            val server = Server(breakOnPost = false, status = status).also { servers += it }
            val error = runBlocking { runCatching { client(server).states() } }.exceptionOrNull()
            assertTrue("$status: $error", error is HaException.Http && error.code == status)
        }
    }

    @Test
    fun `a rejected token is not sent at all`() {
        val server = Server(breakOnPost = false).also { servers += it }
        val client = client(server, tokenRejected = true)
        runBlocking {
            assertTrue(runCatching { client.states() }.exceptionOrNull() is HaException.Unauthorized)
            assertTrue(runCatching { client.callService("light", "toggle", JsonObject(emptyMap())) }.exceptionOrNull() is HaException.Unauthorized)
        }
        assertEquals(emptyList<String>(), server.requests)
    }

    @Test
    fun `a token rejected in this process is not sent, even before the settings say so`() {
        val server = Server(breakOnPost = false).also { servers += it }
        TokenRejection.remember("t")
        // Settings read before the rejection was written: tokenRejected is still false.
        val viaLookup = HaRestClient(ServerSettings(homeUrl = server.url, token = "t"))
        runBlocking { assertTrue(runCatching { viaLookup.states() }.exceptionOrNull() is HaException.Unauthorized) }
        assertEquals(emptyList<String>(), server.requests)
    }

    @Test
    fun `a service call whose connection broke after sending is not sent again`() {
        val server = Server(breakOnPost = true).also { servers += it }
        val client = client(server)
        runBlocking {
            // A read first, so the service call goes out on a pooled connection: that is when
            // OkHttp would quietly send it again on a new one.
            client.state("light.x")
            val result = runCatching { client.callService("cover", "toggle", JsonObject(emptyMap())) }
            assertTrue("$result", result.exceptionOrNull() is IOException)
        }
        assertEquals(1, server.requests.count { it.startsWith("POST /api/services/cover/toggle ") })
    }

    @Test
    fun `a service call without an answer in time may still be running, a read is an outage`() {
        val server = Server(breakOnPost = false, silentOnPost = true).also { servers += it }
        val settings = ServerSettings(homeUrl = server.url, token = "t")
        val impatient = HaHttp.serviceClient.newBuilder().readTimeout(200, TimeUnit.MILLISECONDS).build()
        val client = HaRestClient(settings, fixedBaseUrl = server.url, serviceClient = impatient)
        val result = runBlocking { runCatching { client.callService("script", "turn_on", JsonObject(emptyMap())) } }
        assertTrue("$result", result.exceptionOrNull() is ServiceStillRunning)
        assertEquals(1, server.requests.size)
    }

    @Test
    fun `a service call that gets its answer is sent once`() {
        val server = Server(breakOnPost = false).also { servers += it }
        val changed = runBlocking { client(server).callService("light", "toggle", JsonObject(emptyMap())) }
        assertEquals(emptyList<Any>(), changed)
        assertEquals(listOf("POST /api/services/light/toggle HTTP/1.1"), server.requests)
    }
}
