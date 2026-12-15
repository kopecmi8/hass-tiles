package io.github.kopecmi8.hasstiles.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsStore by preferencesDataStore(name = "settings")

data class ServerSettings(val baseUrl: String, val token: String) {
    val isConfigured: Boolean get() = baseUrl.isNotBlank() && token.isNotBlank()

    /** http://x -> ws://x/api/websocket, https://x -> wss://x/api/websocket */
    val webSocketUrl: String
        get() = baseUrl.replaceFirst(Regex("^http", RegexOption.IGNORE_CASE), "ws") + "/api/websocket"
}

object Settings {
    private val KEY_URL = stringPreferencesKey("base_url")
    private val KEY_TOKEN = stringPreferencesKey("token_encrypted")
    private val KEY_LIVE = booleanPreferencesKey("live_updates")

    fun serverFlow(context: Context): Flow<ServerSettings> =
        context.applicationContext.settingsStore.data
            .map { prefs ->
                ServerSettings(
                    baseUrl = prefs[KEY_URL].orEmpty(),
                    token = prefs[KEY_TOKEN]?.let(TokenCipher::decrypt).orEmpty(),
                )
            }
            .distinctUntilChanged()

    suspend fun server(context: Context): ServerSettings = serverFlow(context).first()

    suspend fun saveServer(context: Context, server: ServerSettings) {
        val encrypted = TokenCipher.encrypt(server.token)
        context.applicationContext.settingsStore.edit {
            it[KEY_URL] = server.baseUrl
            it[KEY_TOKEN] = encrypted
        }
    }

    fun liveUpdatesFlow(context: Context): Flow<Boolean> =
        context.applicationContext.settingsStore.data.map { it[KEY_LIVE] ?: true }.distinctUntilChanged()

    suspend fun setLiveUpdates(context: Context, enabled: Boolean) {
        context.applicationContext.settingsStore.edit { it[KEY_LIVE] = enabled }
    }

    /** "homeassistant.local:8123/" -> "http://homeassistant.local:8123" */
    fun normalizeUrl(raw: String): String {
        var url = raw.trim().trimEnd('/')
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            url = "http://$url"
        }
        return url
    }
}
