package io.github.kopecmi8.hasstiles.ha

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import io.github.kopecmi8.hasstiles.data.ServerSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities

/** Only a home address is set and the phone leaves the home network. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AwayFromHomeTest {

    private val network = ShadowNetwork.newInstance(1)
    private val homeOnly = ServerSettings(homeUrl = "http://192.168.1.10:8123", token = "t", homeUuid = "u")
    private lateinit var callback: ConnectivityManager.NetworkCallback

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        HaEndpoint.init(app)
        callback = shadowOf(app.getSystemService(ConnectivityManager::class.java)).networkCallbacks.last()
    }

    @After
    fun backOnWifi() {
        on(network, NetworkCapabilities.TRANSPORT_WIFI)
        LiveStatusHolder.status.value = LiveStatus.OFF
        Reachability.reached()
    }

    private fun on(network: Network, vararg transports: Int) {
        val capabilities = ShadowNetworkCapabilities.newInstance()
        transports.forEach { shadowOf(capabilities).addTransportType(it) }
        callback.onCapabilitiesChanged(network, capabilities)
    }

    private fun changesDuring(block: () -> Unit): Int {
        val before = HaEndpoint.networkChanges.value
        block()
        return HaEndpoint.networkChanges.value - before
    }

    @Test
    fun `on mobile data the live connection waits for a way home instead of retrying`() = runBlocking<Unit> {
        on(network, NetworkCapabilities.TRANSPORT_CELLULAR)
        val scope = CoroutineScope(Job() + Dispatchers.Default)
        try {
            HaLiveConnection(scope, awayCheckMs = 20).start(homeOnly, setOf("light.a"))
            withTimeout(5_000) { LiveStatusHolder.status.first { it == LiveStatus.AWAY } }
            assertNull("no try to connect", withTimeoutOrNull(500) { LiveStatusHolder.status.first { it != LiveStatus.AWAY } })
            assertEquals(true, Reachability.offline.value)
            // A way home opens and nobody restarts the connection, as with the phone's own hotspot.
            on(network, NetworkCapabilities.TRANSPORT_WIFI)
            withTimeout(5_000) { LiveStatusHolder.status.first { it != LiveStatus.AWAY } }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `without any network there is no way home either`() {
        on(network, NetworkCapabilities.TRANSPORT_WIFI)
        assertEquals(1, changesDuring { callback.onLost(network) })
        assertThrows(HaEndpoint.OnlyAtHome::class.java) { runBlocking { HaEndpoint.resolve(homeOnly) } }
    }

    @Test
    fun `a verified home isn't looked for over a VPN on mobile data`() {
        on(network, NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_CELLULAR)
        assertThrows(HaEndpoint.OnlyAtHome::class.java) { runBlocking { HaEndpoint.resolve(homeOnly) } }
    }

    @Test
    fun `it is known without trying that there is no way`() = runBlocking {
        val withRemote = homeOnly.copy(remoteUrl = "https://ha.example.com")
        on(network, NetworkCapabilities.TRANSPORT_CELLULAR)
        assertEquals(true, HaEndpoint.noWayFromHere(homeOnly))
        assertEquals(false, HaEndpoint.noWayFromHere(withRemote))
        callback.onLost(network)
        assertEquals(true, HaEndpoint.noWayFromHere(withRemote))
        on(network, NetworkCapabilities.TRANSPORT_WIFI)
        assertEquals(false, HaEndpoint.noWayFromHere(homeOnly))
    }

    @Test
    fun `Wi-Fi coming up under a VPN counts as a network change`() {
        on(network, NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_CELLULAR)
        assertEquals(1, changesDuring { on(network, NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_WIFI) })
    }

    @Test
    fun `other capability changes don't reconnect`() {
        on(network, NetworkCapabilities.TRANSPORT_WIFI)
        assertEquals(0, changesDuring { on(network, NetworkCapabilities.TRANSPORT_WIFI) })
        assertEquals(1, changesDuring { on(ShadowNetwork.newInstance(2), NetworkCapabilities.TRANSPORT_WIFI) })
    }

    @Test
    fun `an address that answers after the phone has changed network isn't taken for the new one`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        ConnectionPlace.init(app)
        on(network, NetworkCapabilities.TRANSPORT_WIFI)
        val home = MockWebServer()
        val away = MockWebServer()
        // Leaving home just as the address there answers.
        home.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                on(ShadowNetwork.newInstance(2), NetworkCapabilities.TRANSPORT_CELLULAR)
                return MockResponse(body = "{}")
            }
        }
        away.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse(body = "{}")
        }
        home.start()
        away.start()
        try {
            val homeUrl = "http://127.0.0.1:${home.port}"
            val awayUrl = "http://localhost:${away.port}"
            val server = ServerSettings(homeUrl = homeUrl, remoteUrl = awayUrl, token = "t")
            assertEquals(awayUrl, runBlocking { HaEndpoint.resolve(server) })
            assertEquals(HaEndpoint.Active(awayUrl, HaEndpoint.Kind.REMOTE), HaEndpoint.active.value)
            assertEquals(false, ConnectionPlace.home.value)
            assertEquals(1, home.requestCount)
        } finally {
            home.close()
            away.close()
            HaEndpoint.invalidate()
            ConnectionPlace.record(null)
        }
    }
}
