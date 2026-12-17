package io.github.kopecmi8.hasstiles.ha

import io.github.kopecmi8.hasstiles.data.ServerSettings
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import kotlin.concurrent.thread

/** HaRestClient against a minimal HTTP/1.1 server on localhost, no new dependencies. */
class HaRestClientTest {

    /** Answers every request with [answer]; a POST [breakOnPost] gets its connection reset instead. */
    private class Server(private val breakOnPost: Boolean) {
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
                if (breakOnPost && requestLine.startsWith("POST")) {
                    // HA ran the service, then the connection died before its answer.
                    s.setSoLinger(true, 0)
                    s.close()
                    return
                }
                val body = if (requestLine.startsWith("POST")) "[]" else """{"entity_id":"light.x","state":"on"}"""
                s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
                s.getOutputStream().flush()
            }
        }

        fun close() = socket.close()
    }

    private val servers = mutableListOf<Server>()

    @After
    fun tearDown() = servers.forEach(Server::close)

    private fun client(server: Server) =
        HaRestClient(ServerSettings(homeUrl = server.url, token = "t"), fixedBaseUrl = server.url)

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
    fun `a service call that gets its answer is sent once`() {
        val server = Server(breakOnPost = false).also { servers += it }
        val changed = runBlocking { client(server).callService("light", "toggle", JsonObject(emptyMap())) }
        assertEquals(emptyList<Any>(), changed)
        assertEquals(listOf("POST /api/services/light/toggle HTTP/1.1"), server.requests)
    }
}
