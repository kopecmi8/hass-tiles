package io.github.kopecmi8.hasstiles.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.kopecmi8.hasstiles.ha.DemoHome
import io.github.kopecmi8.hasstiles.ha.LiveStatusHolder
import io.github.kopecmi8.hasstiles.ha.TokenRejection
import io.github.kopecmi8.hasstiles.ha.TokenRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** The DataStore file and key names are what an update finds saved: never rename them. */
internal const val SETTINGS_STORE = "settings"

private val Context.settingsStore by preferencesDataStore(name = SETTINGS_STORE)

/**
 * [homeUrl] is reached directly on the home network; [remoteUrl] (Nabu Casa, own domain, VPN) works
 * anywhere. Both may be left empty: at home, Home Assistant's default address usually works.
 * [homeUuid] identifies the home instance (from its mDNS announcement), so the token only goes over
 * plain http to that instance. [io.github.kopecmi8.hasstiles.ha.HaEndpoint] picks the address.
 */
data class ServerSettings(
    val homeUrl: String,
    val remoteUrl: String = "",
    val token: String,
    val homeUuid: String = "",
    /**
     * [homeUrl] is on another port than the one that instance announces, and that is the one that was
     * tested: it is used on that machine instead of the announced one.
     */
    val homeAsTyped: Boolean = false,
    /**
     * [homeUrl] is plain http and didn't work when it was saved, so nothing says that Home Assistant
     * is there. On a stranger's Wi-Fi another device may have that address, so the token doesn't
     * go to it until the settings are saved where it works.
     */
    val homeUnconfirmed: Boolean = false,
    /** False for settings of a version that didn't note whether [homeUrl] worked ([homeUnconfirmed]). */
    val homeChecked: Boolean = true,
    /**
     * Home Assistant rejected [token] (deleted, revoked): nothing is sent with it until the user
     * saves a new one or asks to try again. See [io.github.kopecmi8.hasstiles.ha.TokenRules].
     */
    val tokenRejected: Boolean = false,
    /** The app created [token] itself at a sign-in, so it may delete it from Home Assistant once it is replaced. */
    val tokenFromSignIn: Boolean = false,
) {
    /** What the user entered, or Home Assistant's default address when that is empty. */
    val effectiveHomeUrl: String get() = homeUrl.ifBlank { DEFAULT_HOME_URL }
    /**
     * Both addresses are set, differ, and the app would try the home one (as
     * [io.github.kopecmi8.hasstiles.ha.HaEndpoint] does), so which one answers says whether the phone
     * is at home. A plain-http home address that never worked, or the default one with no instance
     * found, is never tried: every connection would be away.
     */
    val tellsHomeFromAway: Boolean
        get() = remoteUrl.isNotBlank() && !remoteUrl.equals(effectiveHomeUrl, ignoreCase = true) && homeIsTried

    private val homeIsTried: Boolean
        get() = effectiveHomeUrl.startsWith("https://", ignoreCase = true) || homeUuid.isNotBlank() ||
            (!homeUnconfirmed && homeUrl.isNotBlank())
    val urls: List<String> get() = listOf(effectiveHomeUrl, remoteUrl).filter { it.isNotBlank() }.distinct()
    val isConfigured: Boolean get() = token.isNotBlank()

    /** No Home Assistant but the made-up home inside the app, see [io.github.kopecmi8.hasstiles.ha.Demo]. */
    val isDemo: Boolean get() = homeUrl == DemoHome.URL

    /**
     * A plain-http home address typed in by hand that the app couldn't tie to an instance over
     * mDNS: the token goes there unencrypted on whatever network the phone is on.
     */
    val homeIsUnverifiedHttp: Boolean
        get() = homeUrl.startsWith("http://", ignoreCase = true) && homeUuid.isBlank() && !homeUnconfirmed

    companion object {
        /** Where a standard Home Assistant install answers on the home network (mDNS). */
        const val DEFAULT_HOME_URL = "http://homeassistant.local:8123"
    }
}

/** http://x -> ws://x/api/websocket, https://x -> wss://x/api/websocket (whatever the scheme's case) */
fun webSocketUrl(baseUrl: String): String =
    Regex("^http(s?)://", RegexOption.IGNORE_CASE).replace(baseUrl) { "ws${it.groupValues[1].lowercase()}://" } +
        "/api/websocket"

object Settings {
    internal val KEY_URL = stringPreferencesKey("base_url")
    internal val KEY_REMOTE_URL = stringPreferencesKey("remote_url")
    internal val KEY_HOME_UUID = stringPreferencesKey("home_uuid")
    internal val KEY_HOME_AS_TYPED = booleanPreferencesKey("home_as_typed")
    internal val KEY_HOME_UNCONFIRMED = booleanPreferencesKey("home_unconfirmed")
    internal val KEY_TOKEN = stringPreferencesKey("token_encrypted")
    internal val KEY_TOKEN_FROM_SIGN_IN = booleanPreferencesKey("token_from_sign_in")
    internal val KEY_LIVE = booleanPreferencesKey("live_updates")

    /** The stored (encrypted) token as it was when Home Assistant rejected it. */
    internal val KEY_TOKEN_REJECTED = stringPreferencesKey("token_rejected")

    fun serverFlow(context: Context): Flow<ServerSettings> =
        context.applicationContext.settingsStore.data
            .map { prefs ->
                ServerSettings(
                    homeUrl = prefs[KEY_URL].orEmpty(),
                    remoteUrl = prefs[KEY_REMOTE_URL].orEmpty(),
                    token = prefs[KEY_TOKEN]?.let(TokenCipher::decrypt).orEmpty(),
                    homeUuid = prefs[KEY_HOME_UUID].orEmpty(),
                    homeAsTyped = prefs[KEY_HOME_AS_TYPED] ?: false,
                    homeUnconfirmed = prefs[KEY_HOME_UNCONFIRMED] ?: false,
                    homeChecked = prefs[KEY_HOME_UNCONFIRMED] != null,
                    tokenRejected = TokenRules.isRejected(prefs[KEY_TOKEN], prefs[KEY_TOKEN_REJECTED]),
                    tokenFromSignIn = prefs[KEY_TOKEN_FROM_SIGN_IN] ?: false,
                )
            }
            .distinctUntilChanged()

    suspend fun server(context: Context): ServerSettings = serverFlow(context).first()

    /** [ServerSettings.tokenRejected] alone, without decrypting the token, for what asks often. */
    suspend fun tokenRejected(context: Context): Boolean =
        context.applicationContext.settingsStore.data.first().let { TokenRules.isRejected(it[KEY_TOKEN], it[KEY_TOKEN_REJECTED]) }

    suspend fun saveServer(context: Context, server: ServerSettings) {
        val encrypted = TokenCipher.encrypt(server.token)
        TokenRejection.forget()
        context.applicationContext.settingsStore.edit {
            // Another address may be another Home Assistant, with a version of its own.
            if (it[KEY_URL] != server.homeUrl || it[KEY_REMOTE_URL] != server.remoteUrl) LiveStatusHolder.haVersion = null
            it[KEY_URL] = server.homeUrl
            it[KEY_REMOTE_URL] = server.remoteUrl
            it[KEY_HOME_UUID] = server.homeUuid
            it[KEY_HOME_AS_TYPED] = server.homeAsTyped
            it[KEY_HOME_UNCONFIRMED] = server.homeUnconfirmed
            it[KEY_TOKEN] = encrypted
            it[KEY_TOKEN_FROM_SIGN_IN] = server.tokenFromSignIn
            // Saving checked the token with Home Assistant first.
            it.remove(KEY_TOKEN_REJECTED)
        }
    }

    /** Marks the stored token as rejected, if it is still [token]. */
    suspend fun markTokenRejected(context: Context, token: String) {
        context.applicationContext.settingsStore.edit { prefs ->
            val stored = prefs[KEY_TOKEN] ?: return@edit
            if (TokenCipher.decrypt(stored) == token) prefs[KEY_TOKEN_REJECTED] = stored
        }
    }

    /** The user asks to try the stored token once more. */
    suspend fun clearTokenRejected(context: Context) {
        TokenRejection.forget()
        context.applicationContext.settingsStore.edit { it.remove(KEY_TOKEN_REJECTED) }
    }

    fun liveUpdatesFlow(context: Context): Flow<Boolean> =
        context.applicationContext.settingsStore.data.map { it[KEY_LIVE] ?: true }.distinctUntilChanged()

    suspend fun setLiveUpdates(context: Context, enabled: Boolean) {
        context.applicationContext.settingsStore.edit { it[KEY_LIVE] = enabled }
    }

    /**
     * "homeassistant.local:8123/" -> "http://homeassistant.local:8123". Addresses used over the
     * internet get "https://" instead, so the token is never sent unencrypted by accident.
     */
    fun normalizeUrl(raw: String, defaultScheme: String = "http"): String {
        if (raw.isBlank()) return ""
        var url = raw.trim().trimEnd('/')
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            url = "$defaultScheme://$url"
        }
        return url
    }
}
