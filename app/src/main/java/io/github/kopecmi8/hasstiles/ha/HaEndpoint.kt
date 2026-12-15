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
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Chooses between the home and the remote address. On Wi-Fi or Ethernet the home address is tried
 * first, on mobile data the remote one; whichever answers is used until the phone changes network.
 * This needs no location permission, unlike telling home Wi-Fi apart by its name.
 */
object HaEndpoint {

    enum class Kind { HOME, REMOTE }

    data class Active(val url: String, val kind: Kind)

    private lateinit var app: Context
    private val mutex = Mutex()

    private val _active = MutableStateFlow<Active?>(null)

    /** The address in use, or null before the first connection and after a network change. */
    val active: StateFlow<Active?> = _active.asStateFlow()

    private val _networkChanges = MutableStateFlow(0)

    /** Goes up whenever the phone switches networks, so open connections choose again. */
    val networkChanges: StateFlow<Int> = _networkChanges.asStateFlow()

    /** Short timeouts: an address that isn't reachable from here should not hold things up. */
    private val probeClient by lazy {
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
        _networkChanges.update { it + 1 }
    }

    /** Forget the chosen address, e.g. after it stopped answering. */
    fun invalidate() {
        _active.value = null
    }

    /** The address to use now; probes the candidates when none is known yet. */
    suspend fun resolve(server: ServerSettings): String = mutex.withLock {
        _active.value?.takeIf { it.url in server.urls }?.let { return it.url }
        var lastError: IOException? = null
        for (candidate in candidates(server)) {
            try {
                probe(candidate.url, server.token)
                _active.value = candidate
                return candidate.url
            } catch (e: IOException) {
                lastError = e
            }
        }
        throw lastError ?: IOException("No Home Assistant address set")
    }

    /** Runs [block] against the chosen address; if that stopped answering, chooses again once. */
    suspend fun <T> call(server: ServerSettings, block: suspend (baseUrl: String) -> T): T {
        val base = resolve(server)
        return try {
            block(base)
        } catch (e: HaException) {
            throw e
        } catch (e: IOException) {
            invalidate()
            block(resolve(server))
        }
    }

    private fun candidates(server: ServerSettings): List<Active> {
        val home = server.homeUrl.takeIf { it.isNotBlank() }?.let { Active(it, Kind.HOME) }
        val remote = server.remoteUrl.takeIf { it.isNotBlank() && it != server.homeUrl }?.let { Active(it, Kind.REMOTE) }
        return if (onLocalNetwork()) listOfNotNull(home, remote) else listOfNotNull(remote, home)
    }

    private fun onLocalNetwork(): Boolean {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return true
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    /** Home Assistant answers /api/ with 200, or 401 for a bad token; anything else is not it. */
    private suspend fun probe(baseUrl: String, token: String) = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$baseUrl/api/")
            .header("Authorization", "Bearer $token")
            .build()
        probeClient.newCall(request).execute().use { response ->
            if (response.code != 200 && response.code != 401) throw IOException("Not Home Assistant: HTTP ${response.code}")
        }
    }
}
