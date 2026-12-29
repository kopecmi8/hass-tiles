package io.github.kopecmi8.hasstiles.ha

import android.os.Build
import android.util.Log
import androidx.core.net.toUri
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.string
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64

/**
 * Signing in on Home Assistant's own page in the browser, instead of pasting a token:
 * https://developers.home-assistant.io/docs/auth_api
 *
 * The page returns a one-time code. The app exchanges it for a session of 30 minutes, creates a
 * long-lived token with that, and ends the session. From then on everything works as with a pasted
 * token: a session would have to be renewed all the time, and Home Assistant drops one that wasn't
 * used for 90 days.
 */
object HaSignIn {

    /**
     * The app's web page, by which Home Assistant knows it and which it shows when signing in. Home
     * Assistant reads there which address it may return to (docs/android/index.html), so both change together.
     */
    const val CLIENT_ID = "https://hasstiles.app/android/"

    private const val TAG = "HaSignIn"
    private const val CALLBACK_HOST = "auth-callback"
    private const val TIMEOUT_MS = 20_000L

    /** Where the browser returns to; the scheme is the application ID, so a debug build has its own. */
    fun redirectUri(packageName: String): String = "$packageName://$CALLBACK_HOST"

    /** One sign-in under way at [baseUrl]. [verifier] proves that whoever has the code also asked for it (PKCE). */
    class Attempt(val baseUrl: String, val redirectUri: String, val state: String = random(), val verifier: String = random()) {

        val pageUrl: String
            get() = "$baseUrl/auth/authorize".toHttpUrlOrNull()!!.newBuilder()
                .addQueryParameter("response_type", "code")
                .addQueryParameter("client_id", CLIENT_ID)
                .addQueryParameter("redirect_uri", redirectUri)
                .addQueryParameter("state", state)
                .addQueryParameter("code_challenge", challenge(verifier))
                .addQueryParameter("code_challenge_method", "S256")
                .build().toString()

        /** The code in the address the browser returned to, or null when it isn't an answer to this sign-in. */
        fun codeFrom(returned: String): String? {
            val uri = returned.toUri()
            if (!returned.startsWith(redirectUri) || uri.getQueryParameter("state") != state) return null
            return uri.getQueryParameter("code")?.takeIf { it.isNotBlank() }
        }
    }

    /** Home Assistant refused the sign-in, with [reason] in its own words if it gave any. */
    class Refused(val reason: String?) : IOException(reason ?: "Sign-in refused")

    /**
     * The first of [urls] where Home Assistant offers its login. Sends nothing secret. Https first, as
     * the password then travels encrypted. Throws what went wrong when there is none.
     */
    suspend fun findLogin(urls: List<String>): String {
        var redirected: HaException.Redirected? = null
        var failure: IOException? = null
        for (url in urls.sortedByDescending { it.startsWith("https://", ignoreCase = true) }) {
            try {
                val answer = send(Request.Builder().url("$url/auth/providers").build(), HaEndpoint.probeClient)
                // Just the list up to Home Assistant 2024.1.
                val providers = (answer.json as? JsonObject)?.get("providers") ?: answer.json
                if (providers is JsonArray) return url
                failure = IOException("Not Home Assistant: HTTP ${answer.code}")
            } catch (e: HaException.Redirected) {
                redirected = e
            } catch (e: IOException) {
                failure = e
            } catch (e: IllegalArgumentException) {
                // Not an address at all, such as a port of 81234.
                failure = IOException(e.message, e)
            }
        }
        throw redirected ?: failure ?: IOException("No Home Assistant address set")
    }

    /** Exchanges the [code] from the login page for a new long-lived token. */
    suspend fun createToken(attempt: Attempt, code: String, name: String = tokenName()): String {
        val answer = post(
            "${attempt.baseUrl}/auth/token",
            "grant_type" to "authorization_code",
            "code" to code,
            "client_id" to CLIENT_ID,
            "code_verifier" to attempt.verifier,
        )
        val session = answer.json as? JsonObject
        val access = session?.string("access_token")
            ?: throw Refused(session?.string("error_description") ?: session?.string("error") ?: "HTTP ${answer.code}")
        try {
            val result = command(attempt.baseUrl, access, buildJsonObject {
                put("type", "auth/long_lived_access_token")
                put("client_name", name)
                put("lifespan", LIFESPAN_DAYS)
            })
            return (result as? JsonPrimitive)?.contentOrNull ?: throw Refused(null)
        } finally {
            // Its access isn't needed any more, whether it made a token or not.
            session.string("refresh_token")?.let { refresh ->
                withContext(NonCancellable) { quietly("Session not ended") { post("${attempt.baseUrl}/auth/revoke", "token" to refresh) } }
            }
        }
    }

    /**
     * Deletes [token], one the app created itself, from Home Assistant at [baseUrl]. [signedInWith]: the
     * token to do it with, of the same user. Best effort: at worst it stays listed in the user's profile.
     */
    suspend fun deleteToken(baseUrl: String, token: String, signedInWith: String = token) {
        val id = tokenId(token) ?: return
        quietly("Token not deleted") {
            command(baseUrl, signedInWith, buildJsonObject {
                put("type", "auth/delete_refresh_token")
                put("refresh_token_id", id)
            })
        }
    }

    /** Home Assistant's id of a token, which the token itself carries as its issuer. */
    internal fun tokenId(token: String): String? = runCatching {
        val payload = String(Base64.getUrlDecoder().decode(token.split('.')[1]))
        (HaJson.parseToJsonElement(payload) as JsonObject).string("iss")
    }.getOrNull()

    /** How the token is listed in the user's profile. Home Assistant refuses a name it already has, hence the time. */
    internal fun tokenName(now: LocalDateTime = LocalDateTime.now()): String =
        "Hass Tiles (${Build.MODEL}), ${now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))}"

    private class Answer(val code: Int, val json: JsonElement?)

    private suspend fun post(url: String, vararg fields: Pair<String, String>): Answer {
        val body = FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }.build()
        // Not sent twice: a code works only once.
        return send(Request.Builder().url(url).post(body).build(), HaHttp.serviceClient)
    }

    private suspend fun send(request: Request, client: OkHttpClient): Answer = withContext(Dispatchers.IO) {
        client.newCall(request).execute().use { response ->
            Answer(response.code, runCatching { HaJson.parseToJsonElement(response.body.string()) }.getOrNull())
        }
    }

    /** Runs one WebSocket [command] with [accessToken] and returns its result. */
    private suspend fun command(baseUrl: String, accessToken: String, command: JsonObject): JsonElement? {
        val done = CompletableDeferred<JsonElement?>()
        val socket = HaHttp.openWebSocket(baseUrl, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val msg = runCatching { HaJson.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return
                when (msg.string("type")) {
                    "auth_required" -> webSocket.send(buildJsonObject {
                        put("type", "auth")
                        put("access_token", accessToken)
                    }.toString())
                    "auth_ok" -> webSocket.send(JsonObject(command + ("id" to JsonPrimitive(1))).toString())
                    "auth_invalid" -> done.completeExceptionally(Refused(msg.string("message")))
                    "result" -> if ((msg["success"] as? JsonPrimitive)?.booleanOrNull == true) {
                        done.complete(msg["result"])
                    } else {
                        done.completeExceptionally(Refused((msg["error"] as? JsonObject)?.string("message")))
                    }
                }
            }

            // Also how Home Assistant answers a token that deletes itself.
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                done.completeExceptionally(IOException("Home Assistant closed the connection"))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                done.completeExceptionally(response?.let(HaHttp::redirectElsewhere) ?: t as? IOException ?: IOException(t))
            }
        })
        return try {
            withTimeout(TIMEOUT_MS) { done.await() }
        } catch (e: TimeoutCancellationException) {
            throw IOException("Home Assistant didn't answer", e)
        } finally {
            socket.close(1000, null)
        }
    }

    private suspend fun quietly(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.i(TAG, "$what: ${e.message}")
        }
    }

    /** As long as a token made by hand in the profile lasts. */
    private const val LIFESPAN_DAYS = 3650

    /** RFC 7636, S256. */
    internal fun challenge(verifier: String): String =
        encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    private fun random(): String = encode(ByteArray(32).also(SecureRandom()::nextBytes))

    private fun encode(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
