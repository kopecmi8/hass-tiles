package io.github.kopecmi8.hasstiles.ha

import android.util.Log
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.string
import io.github.kopecmi8.hasstiles.data.webSocketUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.Instant
import java.util.concurrent.TimeUnit

object HaHttp {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .pingInterval(30, TimeUnit.SECONDS)
            // Never follow an https address to plain http, where the token would travel unencrypted.
            .followSslRedirects(false)
            .addInterceptor(DemoHome::intercept)
            .addNetworkInterceptor(::refuseRedirectElsewhere)
            .build()
    }

    /**
     * OkHttp follows a redirect to another host, port or scheme without the Authorization header.
     * Home Assistant there would answer 401 and count a failed login, which looks just like a
     * rejected token. So such a redirect is an error of its own; one within the same address is
     * followed as usual. WebSockets skip network interceptors; [openWebSocket] covers them.
     */
    private fun refuseRedirectElsewhere(chain: Interceptor.Chain): Response {
        // Network interceptors run once there is a connection to send the request on.
        chain.request().tag(Sent::class.java)?.sent = true
        val response = chain.proceed(chain.request())
        val redirected = redirectElsewhere(response) ?: return response
        response.close()
        throw redirected
    }

    /** A tag on a request, to tell one that timed out while connecting from one that went out. */
    internal class Sent {
        @Volatile
        var sent = false
    }

    /** Where [response] redirects, if that is another host, port or scheme. */
    fun redirectElsewhere(response: Response): HaException.Redirected? {
        val from = response.request.url
        val to = response.takeIf { it.isRedirect }?.header("Location")?.let(from::resolve) ?: return null
        if (from.scheme == to.scheme && from.host == to.host && from.port == to.port) return null
        return HaException.Redirected(from.origin(), to.origin())
    }

    /**
     * Follows no redirect at all: whoever answers a WebSocket asks for the token, and would get it
     * on another host too.
     */
    private val webSocketClient: OkHttpClient by lazy { client.newBuilder().followRedirects(false).build() }

    /** Opens Home Assistant's WebSocket at [baseUrl]; the token goes there in a message. */
    fun openWebSocket(baseUrl: String, listener: WebSocketListener): WebSocket =
        if (baseUrl == DemoHome.URL) DemoHome.openWebSocket(listener)
        else webSocketClient.newWebSocket(Request.Builder().url(webSocketUrl(baseUrl)).build(), listener)

    /** Without the path and query, which may hold something private and don't belong in an address. */
    private fun HttpUrl.origin(): String =
        HttpUrl.Builder().scheme(scheme).host(host).port(port).build().toString().trimEnd('/')

    /**
     * Closes the connections kept for reuse. One opened over the previous network can outlive the
     * switch (Android keeps mobile data up for a while after Wi-Fi connects), and requests on it
     * would still reach Home Assistant from the old network's address.
     */
    fun dropIdleConnections() = client.connectionPool.evictAll()

    /**
     * For service calls: OkHttp by default sends a request again on a new connection when the old
     * one breaks, even after the request went out, and HA may have run the service already.
     *
     * An address that doesn't answer fails soon enough for the widget to say so, which it can only
     * while the tap's broadcast lasts (ServiceAction, ErrorToast). The probe gives it no longer either.
     */
    val serviceClient: OkHttpClient by lazy {
        client.newBuilder().retryOnConnectionFailure(false).connectTimeout(4, TimeUnit.SECONDS).build()
    }
}

sealed class HaException(message: String) : IOException(message) {
    class Unauthorized : HaException("Unauthorized")
    class Http(val code: Int) : HaException("HTTP $code") {
        /** Home Assistant didn't answer; the proxy or tunnel in front of it says so (52x and 530 are Cloudflare's). */
        val isFromGateway: Boolean get() = code in 502..504 || code in 520..530
    }

    /** The address [from] redirects to [to], where the token isn't sent. */
    class Redirected(val from: String, val to: String) : HaException("$from redirects to $to")
}

/**
 * A service call went out, and no answer came in time. Home Assistant answers only once the service
 * is done, so it may well be there and still running it (a script with delays).
 */
class ServiceStillRunning(cause: SocketTimeoutException) : IOException(cause.message, cause)

/**
 * Home Assistant REST API: https://developers.home-assistant.io/docs/api/rest
 *
 * Talks to whichever address [HaEndpoint] picks, or always to [fixedBaseUrl] when it is given
 * (used to test each address on its own). [recordsRejection]: a 401 marks the token as rejected; not
 * for an address that may not be Home Assistant at all.
 */
class HaRestClient(
    private val server: ServerSettings,
    private val fixedBaseUrl: String? = null,
    private val recordsRejection: Boolean = true,
    private val serviceClient: OkHttpClient = HaHttp.serviceClient,
) {

    private suspend fun <T> execute(
        path: String,
        build: Request.Builder.() -> Unit = {},
        idempotent: Boolean = true,
        parse: (String) -> T,
    ): T {
        // Not even the address probe: each request with a rejected token is a failed login to HA.
        // (A check of one fixed address, as when saving the settings, is the user's own try.)
        if (server.tokenRejected) throw HaException.Unauthorized()
        if (fixedBaseUrl == null && TokenRejection.isKnownRejected(server.token)) throw HaException.Unauthorized()
        suspend fun run(baseUrl: String): T = withContext(Dispatchers.IO) {
            val sent = HaHttp.Sent()
            val request = Request.Builder()
                .url(baseUrl + path)
                .header("Authorization", "Bearer ${server.token}")
                .apply(build)
                .tag(HaHttp.Sent::class.java, sent)
                .build()
            val client = if (idempotent) HaHttp.client else serviceClient
            try {
                client.newCall(request).execute().use { response ->
                    when (TokenRules.ofHttp(response.code)) {
                        null -> parse(response.body.string())
                        HaFailure.TOKEN_REJECTED -> {
                            if (recordsRejection) TokenRejection.record(server)
                            throw HaException.Unauthorized()
                        }
                        else -> throw HaException.Http(response.code)
                    }
                }
            } catch (e: SocketTimeoutException) {
                throw if (!idempotent && sent.sent) ServiceStillRunning(e) else e
            }
        }
        if (fixedBaseUrl != null) return run(fixedBaseUrl)
        return try {
            HaEndpoint.call(server, idempotent, ::run).also { Reachability.reached() }
        } catch (e: HaException) {
            if (e is HaException.Http) {
                if (e.isFromGateway) Reachability.requestFailed() else Reachability.reached()
            }
            throw e
        } catch (e: IOException) {
            if (e !is ServiceStillRunning) Reachability.requestFailed()
            throw e
        }
    }

    /** Checks the URL and token; returns the name of the Home Assistant instance. */
    suspend fun check(): String = execute("/api/config") { body ->
        HaJson.parseToJsonElement(body).jsonObject.string("location_name") ?: "Home Assistant"
    }

    /** Home Assistant's version, "2026.12.3". */
    suspend fun version(): String? = execute("/api/config") { body ->
        (HaJson.parseToJsonElement(body) as? JsonObject)?.string("version")
    }

    /**
     * Asks Home Assistant what unit its temperatures are in, for the thermostats, whose states don't
     * say. When it fails, they keep the last known one.
     */
    suspend fun loadTemperatureUnit() {
        try {
            execute("/api/config") { body -> temperatureUnit(HaJson.parseToJsonElement(body) as? JsonObject) }
                ?.let(StateRepository::setTemperatureUnit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.i("HaRestClient", "Temperature unit not loaded: ${e.message}")
        }
    }

    /**
     * The states of all entities. When an integration gives one entity data Home Assistant can't turn
     * into JSON, its REST API answers the whole request with a 500. Its WebSocket API leaves out just
     * that entity, so then they are read there.
     */
    suspend fun states(): LoadedStates {
        val since = StateRepository.loadStarts()
        return try {
            LoadedStates(execute("/api/states") { body -> HaJson.parseToJsonElement(body).toEntityStates() }, complete = true, since)
        } catch (e: HaException.Http) {
            val states = if (e.code == 500) HaRegistry.states(server) else null
            LoadedStates(states?.toEntityStates() ?: throw e, complete = false, since)
        }
    }

    private fun JsonElement.toEntityStates() = (this as JsonArray).mapNotNull { (it as? JsonObject)?.toEntityState() }

    /** One entity's current state, or null when Home Assistant doesn't know it. */
    suspend fun state(entityId: String): EntityState? = try {
        execute("/api/states/$entityId") { body -> (HaJson.parseToJsonElement(body) as? JsonObject)?.toEntityState() }
    } catch (e: HaException.Http) {
        if (e.code == 404) null else throw e
    }

    /**
     * One entity's recorded states between [start] and [end], without attributes. The first one is
     * the state at [start], whenever it began.
     */
    suspend fun history(entityId: String, start: Instant, end: Instant): JsonArray =
        execute("/api/history/period/$start?filter_entity_id=$entityId&end_time=$end&minimal_response&no_attributes") { body ->
            ((HaJson.parseToJsonElement(body) as? JsonArray)?.firstOrNull() as? JsonArray) ?: JsonArray(emptyList())
        }

    /**
     * Calls a service and returns the states it changed (HA reports them right away). Not repeated
     * after a timeout: HA may have run it already.
     */
    suspend fun callService(domain: String, service: String, data: JsonObject): List<EntityState> {
        val body = HaJson.encodeToString(JsonObject.serializer(), data)
            .toRequestBody("application/json".toMediaType())
        return execute("/api/services/$domain/$service", build = { post(body) }, idempotent = false) { response ->
            (runCatching { HaJson.parseToJsonElement(response) }.getOrNull() as? JsonArray)
                ?.mapNotNull { (it as? JsonObject)?.toEntityState() }
                .orEmpty()
        }
    }
}

/**
 * What [HaRestClient.states] loaded, asked for at [since] ([StateRepository.loadStarts]); not [complete]
 * when Home Assistant may have left out an entity it does have.
 */
class LoadedStates(val all: List<EntityState>, val complete: Boolean, private val since: Long) {
    /**
     * Gives the states to [StateRepository], only those of [entityIds] if given, and tells it which
     * of the widgets' entities, [onWidgets], Home Assistant doesn't have.
     */
    fun store(onWidgets: Set<String>, entityIds: Set<String>? = null) {
        if (complete) StateRepository.loadedAll(onWidgets, all.mapTo(mutableSetOf()) { it.entityId }, since)
        val wanted = if (entityIds == null) all else all.filter { it.entityId in entityIds }
        StateRepository.upsertLoaded(HaCommands.withoutCallsInFlight(wanted), since)
    }
}

/** The unit of temperature in Home Assistant's [config], as both of its APIs send it. */
internal fun temperatureUnit(config: JsonObject?): String? =
    (config?.get("unit_system") as? JsonObject)?.string("temperature")?.takeIf { it.isNotBlank() }

private fun JsonObject.toEntityState(): EntityState? {
    val id = string("entity_id") ?: return null
    return EntityState(
        entityId = id,
        state = string("state") ?: "unknown",
        attributes = this["attributes"] as? JsonObject ?: JsonObject(emptyMap()),
        lastChanged = string("last_changed"),
    )
}
