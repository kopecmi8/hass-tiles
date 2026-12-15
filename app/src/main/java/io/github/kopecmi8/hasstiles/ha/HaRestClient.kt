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
import java.util.concurrent.TimeUnit

object HaHttp {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .pingInterval(30, TimeUnit.SECONDS)
            .build()
    }
}

sealed class HaException(message: String) : IOException(message) {
    class Unauthorized : HaException("Unauthorized")
    class Http(val code: Int) : HaException("HTTP $code")
}

/** Home Assistant REST API: https://developers.home-assistant.io/docs/api/rest */
class HaRestClient(private val server: ServerSettings) {

    private fun request(path: String) = Request.Builder()
        .url(server.baseUrl + path)
        .header("Authorization", "Bearer ${server.token}")

    private suspend fun <T> execute(request: Request, parse: (String) -> T): T = withContext(Dispatchers.IO) {
        HaHttp.client.newCall(request).execute().use { response ->
            when {
                response.code == 401 -> throw HaException.Unauthorized()
                !response.isSuccessful -> throw HaException.Http(response.code)
                else -> parse(response.body.string())
            }
        }
    }

    /** Checks the URL and token; returns the name of the Home Assistant instance. */
    suspend fun check(): String = execute(request("/api/config").build()) { body ->
        HaJson.parseToJsonElement(body).jsonObject.string("location_name") ?: "Home Assistant"
    }

    suspend fun states(): List<EntityState> = execute(request("/api/states").build()) { body ->
        (HaJson.parseToJsonElement(body) as JsonArray).mapNotNull { (it as? JsonObject)?.toEntityState() }
    }

    /** Calls a service and returns the states it changed (HA reports them right away). */
    suspend fun callService(domain: String, service: String, data: JsonObject): List<EntityState> {
        val body = HaJson.encodeToString(JsonObject.serializer(), data)
            .toRequestBody("application/json".toMediaType())
        return execute(request("/api/services/$domain/$service").post(body).build()) { response ->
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
