package io.github.kopecmi8.hasstiles.ha

import android.content.Context
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.fakeha.api.FakeHaApi
import io.github.kopecmi8.hasstiles.fakeha.home.FakeHome
import io.github.kopecmi8.hasstiles.fakeha.home.Scenario
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.Buffer
import okio.ByteString
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The demo's made-up home. It answers in place of a Home Assistant at [URL], for which [HaHttp] asks here
 * instead of the network; everything else in the app works with it as with a real one. It lasts
 * as long as the process, then starts again from `res/raw/demo_home.json`.
 */
object DemoHome {
    /** No address on the internet can end so (RFC 2606), so nothing could ever be sent there by mistake. */
    const val URL = "https://demo.invalid"
    private const val HOST = "demo.invalid"

    private lateinit var app: Context
    private var home: FakeHome? = null
    private var api: FakeHaApi? = null

    /** Carries the WebSocket's messages one after another, as the network would. */
    private val wire = Executors.newSingleThreadExecutor { Thread(it, "demo-home").apply { isDaemon = true } }

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** Forgets what was done in the home: the next request finds it as it was at first. */
    @Synchronized
    fun reset() {
        home?.close()
        home = null
        api = null
    }

    @Synchronized
    private fun api(): FakeHaApi = api ?: FakeHome(scenario(app)).let { made ->
        home = made
        FakeHaApi(made).also { api = it }
    }

    /** The home in the phone's language. */
    internal fun scenario(context: Context): Scenario {
        fun read(id: Int) = context.resources.openRawResource(id).use { it.readBytes().decodeToString() }
        val names = HaJson.decodeFromString<Map<String, String>>(read(R.raw.demo_names))
        return Scenario.parse(read(R.raw.demo_home)).renamed { names[it] ?: it }
    }

    /** Answers requests for [URL]; others go on to the network. */
    internal fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != HOST) return chain.proceed(request)
        val body = request.body?.let { Buffer().also(it::writeTo).readUtf8() }.orEmpty()
        val reply = api().rest(request.method, request.url.pathSegments.drop(1), request.url::queryParameterValues, body)
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(reply.code)
            .message("")
            .body(reply.body.toString().toResponseBody("application/json".toMediaType()))
            .build()
    }

    /** The home's WebSocket, open at once. */
    internal fun openWebSocket(listener: WebSocketListener): WebSocket = Socket(listener).also(Socket::open)

    private class Socket(private val listener: WebSocketListener) : WebSocket {
        private val request = Request.Builder().url("$URL/api/websocket").build()
        private val over = AtomicBoolean()

        // Only on the wire.
        private var session: FakeHaApi.Session? = null

        private fun onWire(block: () -> Unit) = wire.execute { if (!over.get()) block() }

        fun open() = onWire {
            listener.onOpen(this, Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(101).message("").build())
            session = api().connect(
                send = { text -> onWire { listener.onMessage(this, text) } },
                close = { onWire { listener.onClosing(this, 1000, "") } },
            )
        }

        override fun request(): Request = request

        override fun queueSize(): Long = 0

        override fun send(text: String): Boolean {
            if (over.get()) return false
            onWire { session?.receive(text) }
            return true
        }

        override fun send(bytes: ByteString): Boolean = false

        override fun close(code: Int, reason: String?): Boolean {
            if (!over.compareAndSet(false, true)) return false
            wire.execute { session?.close() }
            return true
        }

        override fun cancel() {
            close(1000, null)
        }
    }
}
