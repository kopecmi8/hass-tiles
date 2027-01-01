package io.github.kopecmi8.hasstiles.ha

import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.string
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** One command's answer over the WebSocket: its result, or Home Assistant's error code and [message]. */
internal data class Answer(val result: JsonElement?, val error: String? = null, val message: String? = null)

/**
 * Signs in to Home Assistant's WebSocket with [token] and tells when it is over and why: what every
 * connection to it has in common. https://developers.home-assistant.io/docs/api/websocket
 */
internal abstract class HaSocket(private val token: String) : WebSocketListener() {

    /** Why a connection is over. */
    sealed interface End {
        /** For the log. */
        val message: String? get() = when (this) {
            is Rejected -> refusal?.message ?: reason
            is Lost -> cause.message
        }

        /** The token was rejected, with Home Assistant's [reason]; or by a proxy in front of it, which [refusal] then is. */
        class Rejected(val reason: String?, val refusal: IOException? = null) : End

        /**
         * It was closed or broke, or never came about; [HaException.Redirected] if the address redirects
         * elsewhere. [refusedWith] is the HTTP status that came instead of a WebSocket.
         */
        class Lost(val cause: IOException, val refusedWith: Int? = null) : End
    }

    /** Whether anything answered at the address, even if it refused the WebSocket. */
    @Volatile
    var answered = false
        private set

    private val over = AtomicBoolean()

    /** Home Assistant says what [version] it is, before it checks the token. */
    protected open fun onVersion(version: String) = Unit

    /** The token is good: commands may be sent. */
    protected abstract fun onSignedIn(webSocket: WebSocket)

    /** An answer or an event, [type], after signing in. */
    protected abstract fun onMessage(type: String?, message: JsonObject)

    /** Called once, whatever comes after it. */
    protected abstract fun onEnd(end: End)

    private fun end(end: End) {
        if (over.compareAndSet(false, true)) onEnd(end)
    }

    final override fun onOpen(webSocket: WebSocket, response: Response) {
        answered = true
    }

    final override fun onMessage(webSocket: WebSocket, text: String) {
        val message = runCatching { HaJson.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return
        val type = message.string("type")
        // In "auth_required" already, so it is known also when the token is rejected.
        message.string("ha_version")?.let(::onVersion)
        when {
            type == "auth_required" -> webSocket.send(buildJsonObject {
                put("type", "auth")
                put("access_token", token)
            }.toString())
            type == "auth_ok" -> onSignedIn(webSocket)
            TokenRules.isRejection(type) -> {
                webSocket.close(1000, null)
                // Decided now: whatever holds the socket open after this changes nothing.
                end(End.Rejected(message.string("message")))
            }
            else -> onMessage(type, message)
        }
    }

    // Home Assistant ends the connection, as when it restarts or a token deletes itself. OkHttp reads
    // nothing after this, and reports onClosed only once this side has closed too.
    final override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
        webSocket.close(1000, null)
        end(End.Lost(IOException("Home Assistant closed the connection")))
    }

    final override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
        if (response != null) answered = true
        val cause = response?.let(HaHttp::redirectElsewhere) ?: t as? IOException ?: IOException(t)
        end(if (TokenRules.isRejectedHandshake(response?.code)) End.Rejected(null, refusal = cause) else End.Lost(cause, response?.code))
    }

    /** What [ask] got: [answers] in the order of its commands, null for one that got none; then [end] says why. */
    class Asked(val answers: List<Answer?>, val end: End?)

    companion object {
        /**
         * Sends [commands] to Home Assistant at [baseUrl] over a connection of its own and waits for all
         * the answers, or the end of the connection. What had come by then is kept. Has no time limit.
         *
         * [onRejected] runs when Home Assistant itself rejects the token, even if whoever asked no longer
         * waits: that was a failed login, and the next one mustn't follow. Not when a proxy refuses the
         * handshake: the token isn't in it yet, so that says nothing about it.
         */
        suspend fun ask(baseUrl: String, token: String, commands: List<JsonObject>, onRejected: () -> Unit = {}): Asked {
            if (commands.isEmpty()) return Asked(emptyList(), null)
            val answers = arrayOfNulls<Answer>(commands.size)
            val done = CompletableDeferred<End?>()
            val socket = HaHttp.openWebSocket(baseUrl, object : HaSocket(token) {
                override fun onSignedIn(webSocket: WebSocket) = commands.forEachIndexed { index, command ->
                    webSocket.send(JsonObject(command + ("id" to JsonPrimitive(index + 1))).toString())
                }

                override fun onMessage(type: String?, message: JsonObject) {
                    val index = ((message["id"] as? JsonPrimitive)?.intOrNull ?: return) - 1
                    if (type != "result" || index !in answers.indices) return
                    // An error answer counts as answered, with its code instead of a result.
                    val error = message["error"] as? JsonObject
                    val all = synchronized(answers) {
                        answers[index] =
                            if ((message["success"] as? JsonPrimitive)?.booleanOrNull == true) Answer(message["result"])
                            else Answer(null, error?.string("code") ?: "", error?.string("message"))
                        null !in answers
                    }
                    if (all) done.complete(null)
                }

                override fun onEnd(end: End) {
                    if (end is End.Rejected && end.refusal == null) onRejected()
                    done.complete(end)
                }
            })
            return try {
                val end = done.await()
                Asked(synchronized(answers) { answers.toList() }, end)
            } finally {
                socket.close(1000, null)
            }
        }
    }
}
