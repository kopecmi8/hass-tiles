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
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.NoRouteToHostException
import java.net.SocketException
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
 * at the address it announces (or on another port of that machine, if that is what was typed and
 * tested). https home addresses are trusted through their certificate.
 */
object HaEndpoint {

    enum class Kind { HOME, REMOTE }

    data class Active(val url: String, val kind: Kind)

    /** What the phone's network can reach. */
    internal enum class Access {
        /** Wi-Fi or Ethernet, which may be the home network. */
        LOCAL,

        /** A VPN over mobile data or anything else that may lead home: typed addresses are worth a try. */
        OTHER,

        /** Mobile data without a VPN, or no network: no way to an address inside the home network. */
        OUTSIDE,
    }

    /** The only address is one on the home network, and the phone isn't on a network that leads there. */
    class OnlyAtHome : IOException("The home address can't be reached from this network")

    /** How many times choosing an address starts again because the phone changed network meanwhile. */
    private const val NETWORK_CHANGES = 3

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

    /** The current network and what it can reach; null until Android has reported one. */
    private data class Current(val network: Network?, val access: Access)

    @Volatile
    private var current: Current? = null

    /** Held to choose an address for the network the phone is on, and to change that network: never one in the middle of the other. */
    private val choosing = Any()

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
                // Always follows onAvailable. Also comes when a VPN stays up while the network under
                // it changes from mobile data to Wi-Fi, which is a way home that wasn't there before.
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
                    networkIs(network, accessOf(capabilities))

                override fun onLost(network: Network) {
                    if (network == current?.network) networkIs(null, Access.OUTSIDE)
                }
            },
        )
    }

    /** Capabilities also change with the signal strength; only what matters here counts as a change. */
    private fun networkIs(network: Network?, access: Access) {
        val now = Current(network, access)
        synchronized(choosing) {
            if (now == current) return
            // Before anybody is told to connect again.
            current = now
            networkChanged()
        }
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
        // Only settings with an address that answered are saved.
        Reachability.reached()
    }

    /**
     * Whether, on Wi-Fi, the home address may yet answer though the away one was taken: right after
     * connecting mDNS may not have found it yet, or the network wasn't ready when it was tried.
     */
    fun mayFindHomeLater(server: ServerSettings): Boolean = access() == Access.LOCAL && server.tellsHomeFromAway

    /**
     * Where [mayFindHomeLater] and the away address is in use: tries the home one again, and
     * switches to it if it answers. The away one stays in use meanwhile. False when trying again
     * later makes no sense: home answered, or rejected the token (each try is a failed login), or
     * something else changed which address is used.
     */
    suspend fun recheckHome(server: ServerSettings): Boolean {
        val away = _active.value
        val network = networkChanges.value
        if (away?.kind != Kind.REMOTE || !mayFindHomeLater(server)) return false
        val home = candidates(server, Access.LOCAL) { uuid -> HaDiscovery.find(app, uuid) }
            .firstOrNull { it.kind == Kind.HOME } ?: return true
        try {
            probe(home.url, server.token)
        } catch (_: HaException.Unauthorized) {
            return false
        } catch (_: IOException) {
            return true
        }
        mutex.withLock {
            synchronized(choosing) {
                if (_active.value == away && activeFor == server && networkChanges.value == network) {
                    _active.value = home
                    ConnectionPlace.record(Kind.HOME)
                }
            }
        }
        return false
    }

    /** Whether trying to connect is pointless until the phone changes network. */
    suspend fun noWayFromHere(server: ServerSettings): Boolean {
        // Inside the app: there without any network too.
        if (server.isDemo) return false
        val access = access()
        if (access == Access.LOCAL) return false
        return current?.network == null || candidates(server, access, ::isTethered) { null }.isEmpty()
    }

    /**
     * The address to use now; probes the candidates when none is known yet. Throws [OnlyAtHome]
     * when there is nothing to try until the phone changes network.
     *
     * Not on the caller's thread: the lock is let go only once the probe comes back to the thread it
     * was called from, and a caller that ended meanwhile may have none (a test's screen, whose
     * main thread is reset after it). Nobody would get an address any more.
     */
    suspend fun resolve(server: ServerSettings): String = withContext(Dispatchers.IO) {
        mutex.withLock { resolveLocked(server) }
    }

    private suspend fun resolveLocked(server: ServerSettings): String {
        // Another request probed while this one waited for the lock, and HA rejected the token.
        if (TokenRejection.isKnownRejected(server.token)) throw HaException.Unauthorized()
        repeat(NETWORK_CHANGES) {
            val on = here()
            try {
                return choose(server, on)
            } catch (e: IOException) {
                // What was found out on the network the phone has left says nothing about this one.
                if (e is HaException.Unauthorized || here() == on) throw e
            }
        }
        return choose(server, here())
    }

    /** The address to use [on] the network the phone is on now; fails if that changes meanwhile. */
    private suspend fun choose(server: ServerSettings, on: Current): String {
        _active.value?.takeIf { activeFor == server }?.let { return it.url }
        var lastError: IOException? = null
        var redirected: HaException.Redirected? = null
        val access = on.access
        val candidates = candidates(server, access, ::isTethered) { uuid -> HaDiscovery.find(app, uuid) }
        // On Wi-Fi an empty list may only mean that mDNS hasn't found the instance yet.
        if (candidates.isEmpty() && access != Access.LOCAL) throw OnlyAtHome()
        for (candidate in candidates) {
            try {
                probe(candidate.url, server.token)
            } catch (e: HaException.Unauthorized) {
                // Home Assistant is there and rejected the token: another address would only be
                // one more failed login.
                _redirected.value = null
                TokenRejection.record(server)
                throw e
            } catch (e: HaException.Redirected) {
                redirected = e
                continue
            } catch (e: IOException) {
                lastError = e
                continue
            }
            synchronized(choosing) {
                // Home left while its address was answering, or the other way round.
                if (here() != on) throw IOException("The phone changed network")
                _active.value = candidate
                ConnectionPlace.record(candidate.kind.takeIf { server.tellsHomeFromAway })
                activeFor = server
                _redirected.value = null
            }
            return candidate.url
        }
        if (here() == on) _redirected.value = redirected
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
            // An error from the proxy in front of it says that Home Assistant isn't there: probe again next time.
            if (e is HaException && e !is HaException.Redirected && !(e is HaException.Http && e.isFromGateway)) throw e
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

    /**
     * The addresses to try, in order: on Wi-Fi or Ethernet home first, on mobile data the remote
     * one first. [find] looks for the instance with a uuid on this network (mDNS); [tethered] says
     * whether a host is a device connected to the phone itself.
     * Kept free of Android calls so it can be unit tested.
     */
    internal suspend fun candidates(
        server: ServerSettings,
        access: Access,
        tethered: (host: String) -> Boolean = { false },
        find: suspend (uuid: String) -> HaDiscovery.Instance?,
    ): List<Active> {
        val home = homeCandidate(server, access, tethered, find)
        val remote = server.remoteUrl.takeIf { it.isNotBlank() && it != home?.url }?.let { Active(it, Kind.REMOTE) }
        return if (access == Access.LOCAL) listOfNotNull(home, remote) else listOfNotNull(remote, home)
    }

    private suspend fun homeCandidate(
        server: ServerSettings,
        access: Access,
        tethered: (host: String) -> Boolean,
        find: suspend (uuid: String) -> HaDiscovery.Instance?,
    ): Active? {
        val url = server.effectiveHomeUrl
        return when {
            // No way there; at worst the mobile network has a stranger's device at that address.
            access == Access.OUTSIDE && isInsideHome(url) && hostOf(url)?.let(tethered) != true -> null
            // The certificate proves who answers.
            url.startsWith("https://", ignoreCase = true) -> Active(url, Kind.HOME)
            // Only our own instance, where it says it is; mDNS doesn't cross into mobile data.
            server.homeUuid.isNotBlank() ->
                if (access == Access.LOCAL) {
                    find(server.homeUuid)?.takeIf { it.uuid == server.homeUuid }
                        ?.let { Active(if (server.homeAsTyped) it.urlAsTyped(url) else it.url, Kind.HOME) }
                } else {
                    null
                }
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
        return isLocalHost(hostOf(homeUrl) ?: return true)
    }

    // "homeassistant." is the same name as "homeassistant" to DNS.
    private fun hostOf(url: String): String? = url.toHttpUrlOrNull()?.host?.trimEnd('.')

    /**
     * Whether [url] leads into the home network (or a VPN), so mobile data can't reach it without a VPN. Not
     * so for a public IPv6 address, or for Home Assistant running on the phone itself.
     */
    private fun isInsideHome(url: String): Boolean {
        val host = hostOf(url) ?: return false
        return when {
            host == "localhost" || host.endsWith(".localhost") || host.startsWith("127.") -> false
            // fe80::/10 (link-local) and fc00::/7 (the private ranges of IPv6)
            ':' in host -> Regex("^(fe[89ab]|f[cd])[0-9a-f]", RegexOption.IGNORE_CASE).containsMatchIn(host)
            else -> isLocalHost(host) || isCarrierNat(host)
        }
    }

    /**
     * 100.64.0.0/10: Tailscale's addresses, which need its VPN. Mobile carriers give the same ones to
     * their own customers, so without the VPN a stranger's phone may have it.
     */
    private fun isCarrierNat(host: String): Boolean {
        val ip = host.split('.').mapNotNull { it.toIntOrNull() }
        return ip.size == 4 && ip[0] == 100 && ip[1] in 64..127
    }

    /**
     * Whether the IPv4 address [host] belongs to a device connected to the phone's hotspot or USB:
     * reachable although the phone itself is on mobile data.
     */
    private fun isTethered(host: String): Boolean {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        val mobile = manager.getLinkProperties(manager.activeNetwork)?.interfaceName ?: return false
        return try {
            NetworkInterface.getNetworkInterfaces().asSequence()
                // Also leaves out "v4-rmnet0", the IPv4 side of an IPv6-only mobile network.
                .filter { it.isUp && !it.isLoopback && !it.name.endsWith(mobile) }
                .flatMap { it.interfaceAddresses }
                .any { inSubnet(host, it.address, it.networkPrefixLength.toInt()) }
        } catch (_: SocketException) {
            false
        }
    }

    internal fun inSubnet(host: String, address: InetAddress, prefix: Int): Boolean {
        val own = (address as? Inet4Address)?.address?.toBits() ?: return false
        val parts = host.split('.').map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return false }
        if (parts.size != 4 || prefix !in 1..32) return false
        val other = parts.fold(0) { bits, n -> (bits shl 8) or n }
        return (own xor other) ushr (32 - prefix) == 0
    }

    private fun ByteArray.toBits(): Int = fold(0) { bits, b -> (bits shl 8) or (b.toInt() and 0xFF) }

    private fun isLocalHost(host: String): Boolean {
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

    /**
     * As last reported to the callback, so an [OnlyAtHome] is always followed by a network change
     * once there is a way home.
     */
    private fun access(): Access = here().access

    private fun here(): Current {
        current?.let { return it }
        val manager = app.getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork
        return Current(network, manager.getNetworkCapabilities(network)?.let(::accessOf) ?: Access.LOCAL)
    }

    internal fun accessOf(capabilities: NetworkCapabilities): Access = when {
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Access.LOCAL
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> Access.OUTSIDE
        else -> Access.OTHER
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
