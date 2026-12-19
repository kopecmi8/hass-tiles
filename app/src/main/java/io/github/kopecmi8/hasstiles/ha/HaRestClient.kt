package io.github.kopecmi8.hasstiles.ha

import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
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
            .build()
    }

    /**
     * For service calls: OkHttp by default sends a request again on a new connection when the old
     * one breaks, even after the request went out, and HA may have run the service already.
     */
    val serviceClient: OkHttpClient by lazy { client.newBuilder().retryOnConnectionFailure(false).build() }
}

sealed class HaException(message: String) : IOException(message) {
    class Unauthorized : HaException("Unauthorized")
    class Http(val code: Int) : HaException("HTTP $code")
}

/**
 * Home Assistant REST API: https://developers.home-assistant.io/docs/api/rest
 *
 * Talks to whichever address [HaEndpoint] picks, or always to [fixedBaseUrl] when it is given
 * (used to test each address on its own).
 */
class HaRestClient(private val server: ServerSettings, private val fixedBaseUrl: String? = null) {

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
            val request = Request.Builder()
                .url(baseUrl + path)
                .header("Authorization", "Bearer ${server.token}")
                .apply(build)
                .build()
            val client = if (idempotent) HaHttp.client else HaHttp.serviceClient
            client.newCall(request).execute().use { response ->
                when (TokenRules.ofHttp(response.code)) {
                    null -> parse(response.body.string())
                    HaFailure.TOKEN_REJECTED -> {
                        TokenRejection.record(server)
                        throw HaException.Unauthorized()
                    }
                    else -> throw HaException.Http(response.code)
                }
            }
        }
        return if (fixedBaseUrl != null) run(fixedBaseUrl) else HaEndpoint.call(server, idempotent, ::run)
    }

    /** Checks the URL and token; returns the name of the Home Assistant instance. */
    suspend fun check(): String = execute("/api/config") { body ->
        HaJson.parseToJsonElement(body).jsonObject.string("location_name") ?: "Home Assistant"
    }

    suspend fun states(): List<EntityState> = execute("/api/states") { body ->
        (HaJson.parseToJsonElement(body) as JsonArray).mapNotNull { (it as? JsonObject)?.toEntityState() }
    }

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

private fun JsonObject.toEntityState(): EntityState? {
    val id = string("entity_id") ?: return null
    return EntityState(
        entityId = id,
        state = string("state") ?: "unknown",
        attributes = this["attributes"] as? JsonObject ?: JsonObject(emptyMap()),
        lastChanged = string("last_changed"),
    )
}
