package io.github.kopecmi8.hasstiles.ha

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import io.github.kopecmi8.hasstiles.data.ServerSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Chooses between the home and the remote address. On Wi-Fi or Ethernet the home address is tried
 * first, on mobile data the remote one; whichever answers is used until the phone changes network.
 * This needs no location permission, unlike telling home Wi-Fi apart by its name.
 *
 * The token must not leak to whoever answers a home address on a foreign network (a café Wi-Fi
 * where someone answers to homeassistant.local or 192.168.1.10). So a plain-http home address is
 * only used for the instance whose uuid was recorded at setup, found on this network by mDNS, and
 * at the address it announces. https home addresses are trusted through their certificate.
 */
object HaEndpoint {

    enum class Kind { HOME, REMOTE }

    data class Active(val url: String, val kind: Kind)

    private lateinit var app: Context
    private val mutex = Mutex()

    /** The settings [active] was chosen for; any change of address, token or uuid chooses again. */
    private var activeFor: ServerSettings? = null

    private val _active = MutableStateFlow<Active?>(null)

    /** The address in use, or null before the first connection and after a network change. */
    val active: StateFlow<Active?> = _active.asStateFlow()

    private val _redirected = MutableStateFlow<HaException.Redirected?>(null)

    /** Set while no address works and one of them redirects elsewhere, so the app can say so. */
    val redirected: StateFlow<HaException.Redirected?> = _redirected.asStateFlow()

    private val _networkChanges = MutableStateFlow(0)

    /** Goes up whenever the phone switches networks, so open connections choose again. */
    val networkChanges: StateFlow<Int> = _networkChanges.asStateFlow()

    /** Short timeouts: an address that isn't reachable from here should not hold things up. */
    internal val probeClient by lazy {
        HaHttp.client.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    fun init(context: Context) {
        app = context.applicationContext
        app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                private var current: Network? = null

                override fun onAvailable(network: Network) {
                    if (network != current) {
                        current = network
                        networkChanged()
                    }
                }

                override fun onLost(network: Network) {
                    if (network == current) {
                        current = null
                        networkChanged()
                    }
                }
            },
        )
    }

    private fun networkChanged() {
        _active.value = null
        activeFor = null
        _redirected.value = null
        // Before anybody is told to connect again.
        HaHttp.dropIdleConnections()
        _networkChanges.update { it + 1 }
    }

    /** Forget the chosen address, e.g. after it stopped answering. */
    fun invalidate() {
        _active.value = null
        activeFor = null
    }

    /** An address that answered the probe redirected a later request elsewhere. */
    fun reportRedirect(e: HaException.Redirected) {
        _redirected.value = e
    }

    /** New settings were saved: what was found out about the old addresses no longer counts. */
    fun settingsSaved() {
        invalidate()
        _redirected.value = null
    }

    /** The address to use now; probes the candidates when none is known yet. */
    suspend fun resolve(server: ServerSettings): String = mutex.withLock {
        // Another request probed while this one waited for the lock, and HA rejected the token.
        if (TokenRejection.isKnownRejected(server.token)) throw HaException.Unauthorized()
        _active.value?.takeIf { activeFor == server }?.let { return it.url }
        var lastError: IOException? = null
        var redirected: HaException.Redirected? = null
        for (candidate in candidates(server)) {
            try {
                probe(candidate.url, server.token)
                _active.value = candidate
                activeFor = server
                _redirected.value = null
                return candidate.url
            } catch (e: HaException.Unauthorized) {
                // Home Assistant is there and rejected the token: another address would only be
                // one more failed login.
                _redirected.value = null
                TokenRejection.record(server)
                throw e
            } catch (e: HaException.Redirected) {
                redirected = e
            } catch (e: IOException) {
                lastError = e
            }
        }
        _redirected.value = redirected
        // Says more than the other address not answering, which is normal away from home.
        throw redirected ?: lastError ?: IOException("No Home Assistant address set")
    }

    /**
     * Runs [block] against the chosen address; if that stopped answering, chooses again once.
     * A request that isn't [idempotent] (a service call) is repeated only when it can't have
     * reached Home Assistant: after a timeout HA may well have toggled the light already, and a
     * second call would toggle it back (or press a button twice).
     */
    suspend fun <T> call(
        server: ServerSettings,
        idempotent: Boolean = true,
        block: suspend (baseUrl: String) -> T,
    ): T = try {
        callWith({ resolve(server) }, ::invalidate, idempotent, block)
    } catch (e: HaException.Redirected) {
        reportRedirect(e)
        throw e
    }

    /** [call] with the address lookup passed in, so it can be unit tested. */
    internal suspend fun <T> callWith(
        resolve: suspend () -> String,
        invalidate: () -> Unit,
        idempotent: Boolean,
        block: suspend (baseUrl: String) -> T,
    ): T {
        val base = resolve()
        return try {
            block(base)
        } catch (e: IOException) {
            // Home Assistant answered: the address is right. A redirect says it no longer is.
            if (e is HaException && e !is HaException.Redirected) throw e
            invalidate()
            if (!mayRetry(e, idempotent)) throw e
            block(resolve())
        }
    }

    /**
     * Whether a failed request may be sent again. Reads may always; a service call only when the
     * connection never got as far as sending it (refused, no route, unknown host). OkHttp attaches
     * the failures of its own earlier attempts as suppressed: those have to be connection
     * failures too, or the call may have gone out before. A redirected request was not carried out.
     */
    internal fun mayRetry(e: IOException, idempotent: Boolean): Boolean = when {
        e is HaException.Redirected -> true
        e is HaException -> false
        idempotent -> true
        else -> neverConnected(e) && e.suppressed.all(::neverConnected)
    }

    private fun neverConnected(e: Throwable) =
        e is ConnectException || e is UnknownHostException || e is NoRouteToHostException

    private suspend fun candidates(server: ServerSettings): List<Active> =
        candidates(server, onLocalNetwork()) { uuid -> HaDiscovery.find(app, uuid) }

    /**
     * The addresses to try, in order: on Wi-Fi or Ethernet ([local]) home first, on mobile data
     * the remote one first. [find] looks for the instance with a uuid on this network (mDNS).
     * Kept free of Android calls so it can be unit tested.
     */
    internal suspend fun candidates(
        server: ServerSettings,
        local: Boolean,
        find: suspend (uuid: String) -> HaDiscovery.Instance?,
    ): List<Active> {
        val home = homeCandidate(server, local, find)
        val remote = server.remoteUrl.takeIf { it.isNotBlank() && it != home?.url }?.let { Active(it, Kind.REMOTE) }
        return if (local) listOfNotNull(home, remote) else listOfNotNull(remote, home)
    }

    private suspend fun homeCandidate(
        server: ServerSettings,
        local: Boolean,
        find: suspend (uuid: String) -> HaDiscovery.Instance?,
    ): Active? {
        val url = server.effectiveHomeUrl
        return when {
            // The certificate proves who answers.
            url.startsWith("https://", ignoreCase = true) -> Active(url, Kind.HOME)
            // Only our own instance, where it says it is; mDNS doesn't cross into mobile data.
            server.homeUuid.isNotBlank() ->
                if (local) find(server.homeUuid)?.takeIf { it.uuid == server.homeUuid }?.let { Active(it.url, Kind.HOME) } else null
            // Never seen working: whoever has that address on this network would get the token.
            server.homeUnconfirmed -> null
            // Typed in by hand and no instance found by mDNS at setup (a VPN address, zeroconf
            // turned off): the user's explicit choice. The implicit default is never tried blind.
            server.homeUrl.isNotBlank() -> Active(url, Kind.HOME)
            else -> null
        }
    }

    /**
     * Names that only mean something inside a local network: mDNS (.local), the home network
     * domain of RFC 8375 (.home.arpa) and what routers commonly hand out (.lan, .internal,
     * fritz.box on FRITZ!Boxes, speedport.ip on Telekom Speedports, ...).
     */
    private val LOCAL_SUFFIXES = listOf(
        ".local", ".home.arpa", ".lan", ".internal", ".localdomain", ".home", ".localnet", ".intranet",
        ".corp", ".private", ".localhost", ".fritz.box", ".speedport.ip",
    )

    /**
     * Whether a plain-http home address points into a local network, where anybody on a foreign
     * network could answer to it: empty (the default .local name), a local name (a single label
     * like "homeassistant", or one of [LOCAL_SUFFIXES]) or a private IP. Setup then records the
     * instance's uuid from mDNS, so the token only goes to that instance.
     */
    fun needsVerification(homeUrl: String): Boolean {
        if (homeUrl.isBlank()) return true
        if (homeUrl.startsWith("https://", ignoreCase = true)) return false
        // "homeassistant." is the same name as "homeassistant" to DNS.
        val host = homeUrl.toHttpUrlOrNull()?.host?.trimEnd('.') ?: return true
        // No dot: a single-label name, resolved by the local network (or an IPv6 literal).
        if ('.' !in host) return true
        if (LOCAL_SUFFIXES.any { host.endsWith(it, ignoreCase = true) }) return true
        val ip = host.split('.').mapNotNull { it.toIntOrNull() }
        if (ip.size != 4) return false
        return ip[0] == 10 || ip[0] == 127 ||
            (ip[0] == 172 && ip[1] in 16..31) ||
            (ip[0] == 192 && ip[1] == 168) ||
            (ip[0] == 169 && ip[1] == 254)
    }

    private fun onLocalNetwork(): Boolean {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return true
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    /**
     * Home Assistant answers /api/ with 200, or 401 for a bad token ([HaException.Unauthorized]);
     * anything else is not it.
     */
    private suspend fun probe(baseUrl: String, token: String) = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$baseUrl/api/")
            .header("Authorization", "Bearer $token")
            .build()
        probeClient.newCall(request).execute().use { response ->
            when (TokenRules.ofHttp(response.code)) {
                null -> if (response.code != 200) throw IOException("Not Home Assistant: HTTP ${response.code}")
                HaFailure.TOKEN_REJECTED -> throw HaException.Unauthorized()
                else -> throw IOException("Not Home Assistant: HTTP ${response.code}")
            }
        }
    }
}
