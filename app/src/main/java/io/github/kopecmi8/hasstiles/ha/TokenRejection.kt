package io.github.kopecmi8.hasstiles.ha

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why talking to Home Assistant failed, as far as the user and the retry logic care. */
enum class HaFailure {
    /** HA says the token is no good: deleted, revoked or mistyped. Trying it again can't help. */
    TOKEN_REJECTED,

    /** No answer: no network, wrong address, timeout. Worth trying again later. */
    UNREACHABLE,

    /** HA (or a proxy in front of it) answered with an error other than 401. */
    SERVER_ERROR,

    /** The address redirects to another one, where the token isn't sent: the address is wrong. */
    REDIRECTED,
}

/**
 * Which failures mean the token was rejected, and what may still be sent with it. Kept free of
 * Android calls, so it can be unit tested.
 *
 * Every request with a rejected token counts as a failed login in Home Assistant; with `ip_ban`
 * set up, a few of those block the phone's IP address. So once HA rejected the token, the app
 * sends nothing with it (no request, no WebSocket, no address probe) until the user saves a new
 * one or asks to try again.
 */
object TokenRules {

    /**
     * An HTTP status. Only 401 says the token is bad; 403 is a banned IP or a call that needs an
     * admin, 5xx a failing HA or proxy, and those may well pass later.
     */
    fun ofHttp(code: Int): HaFailure? = when {
        code in 200..299 -> null
        code == HTTP_UNAUTHORIZED -> HaFailure.TOKEN_REJECTED
        else -> HaFailure.SERVER_ERROR
    }

    fun of(e: Throwable): HaFailure = when (e) {
        is HaException.Unauthorized -> HaFailure.TOKEN_REJECTED
        is HaException.Redirected -> HaFailure.REDIRECTED
        is HaException.Http -> ofHttp(e.code) ?: HaFailure.SERVER_ERROR
        else -> HaFailure.UNREACHABLE
    }

    /**
     * Whether a WebSocket message means the token was rejected. Home Assistant answers `auth`
     * with `auth_invalid` and closes the socket.
     */
    fun isRejection(messageType: String?): Boolean = messageType == "auth_invalid"

    /**
     * Whether a failed WebSocket handshake means the token was rejected: a proxy in front of HA
     * that checks the token itself answers the upgrade with 401. HA's own endpoint never does.
     */
    fun isRejectedHandshake(responseCode: Int?): Boolean = responseCode == HTTP_UNAUTHORIZED

    /**
     * Whether the stored token is the one Home Assistant rejected. [rejectedFor] is the stored,
     * encrypted token as it was at the rejection: each save encrypts with a fresh IV, so saving a
     * token (a new one, or the same one after a manual retry) clears the mark by itself, and the
     * mark holds nothing that isn't stored already.
     */
    fun isRejected(storedToken: String?, rejectedFor: String?): Boolean =
        storedToken != null && rejectedFor != null && storedToken == rejectedFor

    /** What the live updates service should do with the settings as they are. */
    enum class LiveAction { STOP, BLOCKED, PAUSE, CONNECT }

    fun liveAction(server: ServerSettings, enabled: Boolean, hasEntities: Boolean, screenOn: Boolean): LiveAction = when {
        !enabled || !server.isConfigured || !hasEntities -> LiveAction.STOP
        // Not on the next screen-on or network change either: only a new token or a manual retry.
        server.tokenRejected -> LiveAction.BLOCKED
        !screenOn -> LiveAction.PAUSE
        else -> LiveAction.CONNECT
    }

    private const val HTTP_UNAUTHORIZED = 401
}

/** Records in the settings that Home Assistant rejected the stored token. */
object TokenRejection {
    private const val TAG = "TokenRejection"
    // The application context, which lives as long as the process anyway.
    @SuppressLint("StaticFieldLeak")
    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * The token HA rejected in this process, known at once: requests that started together with
     * the rejected one (a refresh while live updates connect) still carry settings read before
     * the mark was written, and would each be one more failed login.
     */
    @Volatile
    private var rejectedToken: String? = null

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** Whether HA rejected [token] in this process, even if the settings don't say so yet. */
    fun isKnownRejected(token: String): Boolean = token.isNotEmpty() && token == rejectedToken

    internal fun remember(token: String) {
        rejectedToken = token
    }

    /** A new token was saved, or the user asks to try this one again. */
    fun forget() {
        rejectedToken = null
    }

    /**
     * Marks [server]'s token as rejected, if it is still the stored one: a reply to the old token
     * arriving after the user saved a new one must not block the new one.
     */
    suspend fun record(server: ServerSettings) {
        remember(server.token)
        if (!::app.isInitialized) return
        Log.w(TAG, "Home Assistant rejected the token; not using it again until it is replaced")
        // Not dropped when the caller goes away right now (screen off, sheet closed): without the
        // mark, the next screen-on or network change would send the rejected token once more.
        withContext(NonCancellable) { Settings.markTokenRejected(app, server.token) }
    }

    /** [record] from a callback that can't suspend (a WebSocket listener). */
    fun report(server: ServerSettings) {
        scope.launch { record(server) }
    }

    /** A toast after a tap that failed on the token (the widget then says so too) or the address. */
    fun tellUser(context: Context, @StringRes text: Int = R.string.toast_token_rejected) {
        val app = context.applicationContext
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(app, text, Toast.LENGTH_LONG).show()
        }
    }
}
