package io.github.kopecmi8.hasstiles.testing

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The part of Home Assistant a sign-in talks to; it also answers REST calls with [token]. */
class FakeLogin : AutoCloseable {

    /** The token it creates, with its id inside as in a real one. */
    val token = listOf("""{"alg":"HS256"}""", """{"iss":"token-id","iat":1}""", "signature")
        .joinToString(".") { Base64.getUrlEncoder().withoutPadding().encodeToString(it.toByteArray()) }

    var refuseCode = false
    var refuseToken = false

    /** Answers like Home Assistant up to 2024.1. */
    var oldProviders = false

    /** Holds back a created token until it is counted down. */
    var holdToken: CountDownLatch? = null

    /** Answers REST calls with 401 whatever the token. */
    var rejectAll = false

    /** REST calls that got through with [token]. */
    val checks = AtomicInteger()

    /** Forms posted: the path and the fields. */
    val forms = CopyOnWriteArrayList<Pair<String, Map<String, String?>>>()

    /** The names of the tokens created. */
    val created = CopyOnWriteArrayList<String>()

    /** Tokens deleted: the token it was done with, and the id. */
    val deleted = CopyOnWriteArrayList<Pair<String, String>>()

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = answer(request)
        }
        start()
    }

    val url: String = "http://127.0.0.1:${server.port}"

    private fun answer(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        if (request.method == "POST") {
            val form = "http://x/?${request.body?.utf8()}".toHttpUrl()
            forms += path to form.queryParameterNames.associateWith(form::queryParameter)
        }
        return when (path) {
            "/api/websocket" -> MockResponse.Builder().webSocketUpgrade(Socket()).build()
            "/auth/providers" -> json(200, """[{"type":"homeassistant"}]""".let { if (oldProviders) it else """{"providers":$it}""" })
            "/auth/token" ->
                if (refuseCode) json(403, """{"error":"access_denied","error_description":"User cannot authenticate remotely"}""")
                else json(200, """{"access_token":"session","refresh_token":"refresh","expires_in":1800}""")
            "/auth/revoke" -> MockResponse(200)
            else ->
                if (!rejectAll && request.headers["Authorization"] == "Bearer $token") json(200, """{"location_name":"Home"}""").also { checks.incrementAndGet() }
                else json(401, "{}")
        }
    }

    private fun json(code: Int, body: String) = MockResponse(code = code, body = body)

    private inner class Socket : WebSocketListener() {
        private var auth = ""

        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send("""{"type":"auth_required"}""")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            fun field(name: String) = Regex(""""$name":"([^"]*)"""").find(text)?.groupValues?.get(1).orEmpty()
            when (field("type")) {
                "auth" -> {
                    auth = field("access_token")
                    webSocket.send("""{"type":"auth_ok"}""")
                }
                "auth/long_lived_access_token" -> if (refuseToken) {
                    webSocket.send("""{"id":1,"type":"result","success":false,"error":{"code":"unknown_error","message":"Unknown error"}}""")
                } else {
                    created += field("client_name")
                    holdToken?.await(10, TimeUnit.SECONDS)
                    webSocket.send("""{"id":1,"type":"result","success":true,"result":"$token"}""")
                }
                "auth/delete_refresh_token" -> {
                    deleted += auth to field("refresh_token_id")
                    webSocket.send("""{"id":1,"type":"result","success":true,"result":{}}""")
                }
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }
    }

    override fun close() = server.close()
}
