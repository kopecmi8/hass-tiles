package io.github.kopecmi8.hasstiles.ha

import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.ha.HaEndpoint.Access
import io.github.kopecmi8.hasstiles.ha.HaEndpoint.Access.LOCAL
import io.github.kopecmi8.hasstiles.ha.HaEndpoint.Access.OTHER
import io.github.kopecmi8.hasstiles.ha.HaEndpoint.Access.OUTSIDE
import io.github.kopecmi8.hasstiles.ha.HaEndpoint.Active
import io.github.kopecmi8.hasstiles.ha.HaEndpoint.Kind.HOME
import io.github.kopecmi8.hasstiles.ha.HaEndpoint.Kind.REMOTE
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class HaEndpointTest {

    @Test
    fun `local http addresses need verification over mDNS`() {
        listOf(
            "",
            "http://homeassistant.local:8123",
            "HTTP://HOMEASSISTANT.LOCAL:8123",
            "http://192.168.1.10:8123",
            "http://10.0.0.5:8123",
            "http://172.20.1.1:8123",
            "http://127.0.0.1:8123",
            "http://169.254.3.4:8123",
            "http://[fe80::1]:8123",
        ).forEach { assertTrue(it, HaEndpoint.needsVerification(it)) }
    }

    @Test
    fun `local names a router hands out need verification too`() {
        listOf(
            "http://homeassistant:8123",
            "http://ha.home.arpa:8123",
            "http://homeassistant.lan:8123",
            "http://ha.internal:8123",
            "http://ha.localdomain:8123",
            "http://ha.home:8123",
            "http://HA.HOME.ARPA:8123",
            "http://homeassistant.fritz.box:8123",
            "http://ha.speedport.ip:8123",
            "http://ha.localnet:8123",
            "http://ha.corp:8123",
            "http://ha.localhost:8123",
        ).forEach { assertTrue(it, HaEndpoint.needsVerification(it)) }
    }

    @Test
    fun `a trailing dot doesn't make a local name public`() {
        listOf(
            "http://homeassistant.:8123",
            "http://ha.lan.:8123",
            "http://ha.home.arpa.:8123",
            "http://homeassistant.local.:8123",
        ).forEach { assertTrue(it, HaEndpoint.needsVerification(it)) }
        assertFalse(HaEndpoint.needsVerification("http://ha.example.com.:8123"))
    }

    @Test
    fun `https and public http addresses are not looked up over mDNS`() {
        listOf(
            "https://192.168.1.10:8123",
            "https://homeassistant:8123",
            "https://ha.example.com",
            "http://ha.example.com:8123",
            "http://lan.example.com:8123",
            "http://ha.homes:8123",
            "http://fritz.box.example.com:8123",
            "http://8.8.8.8:8123",
            "http://172.32.0.1:8123",
        ).forEach { assertFalse(it, HaEndpoint.needsVerification(it)) }
    }

    @Test
    fun `only a typed http home without a verified instance is unverified`() {
        assertTrue(server("http://192.168.1.10:8123").homeIsUnverifiedHttp)
        assertFalse(server("http://192.168.1.10:8123", homeUuid = "u").homeIsUnverifiedHttp)
        assertFalse(server("https://ha.example.com").homeIsUnverifiedHttp)
        assertFalse(server("").homeIsUnverifiedHttp)
    }

    // ---- which addresses get the token ----

    private val found = HaDiscovery.Instance("u", "Home", "http://192.168.1.20:8123", null, null)

    /** [instance] is what mDNS finds, whatever uuid was asked for: HaEndpoint has to check it. */
    private fun candidates(
        server: ServerSettings,
        access: Access,
        instance: HaDiscovery.Instance? = found,
        lookups: MutableList<String> = mutableListOf(),
    ): List<Active> = runBlocking {
        HaEndpoint.candidates(server, access) { uuid ->
            lookups += uuid
            instance
        }
    }

    @Test
    fun `an https home address is used without looking for the instance`() {
        val lookups = mutableListOf<String>()
        val list = candidates(server("https://ha.example.com", homeUuid = "u"), access = LOCAL, lookups = lookups)
        assertEquals(listOf(Active("https://ha.example.com", HOME)), list)
        assertEquals(emptyList<String>(), lookups)
    }

    @Test
    fun `a verified instance is reached where mDNS finds it, not at the typed address`() {
        val list = candidates(server("http://192.168.1.10:8123", homeUuid = "u"), access = LOCAL)
        assertEquals(listOf(Active("http://192.168.1.20:8123", HOME)), list)
    }

    @Test
    fun `a port verified as typed is used on the instance's machine, wherever that is now`() {
        val s = server("http://192.168.1.20:8080", homeUuid = "u").copy(homeAsTyped = true)
        assertEquals(listOf(Active("http://192.168.1.20:8080", HOME)), candidates(s, access = LOCAL))
        val moved = found.copy(url = "http://192.168.1.33:8123")
        assertEquals(listOf(Active("http://192.168.1.33:8080", HOME)), candidates(s, access = LOCAL, instance = moved))
        assertEquals(emptyList<Active>(), candidates(s, access = LOCAL, instance = null))
    }

    @Test
    fun `a verified instance not found here gets nothing, only the remote address is tried`() {
        val s = server("http://192.168.1.10:8123", remote = "https://ha.example.com", homeUuid = "u")
        assertEquals(listOf(Active("https://ha.example.com", REMOTE)), candidates(s, access = LOCAL, instance = null))
    }

    @Test
    fun `another instance announcing itself is not taken for the verified one`() {
        val other = found.copy(uuid = "someone-else")
        val s = server("http://192.168.1.10:8123", homeUuid = "u")
        assertEquals(emptyList<Active>(), candidates(s, access = LOCAL, instance = other))
    }

    @Test
    fun `on mobile data a verified http home is not looked for`() {
        val lookups = mutableListOf<String>()
        val s = server("http://192.168.1.10:8123", remote = "https://ha.example.com", homeUuid = "u")
        assertEquals(listOf(Active("https://ha.example.com", REMOTE)), candidates(s, access = OUTSIDE, lookups = lookups))
        assertEquals(emptyList<String>(), lookups)
    }

    @Test
    fun `the default home address is never tried blind`() {
        assertEquals(emptyList<Active>(), candidates(server(""), access = LOCAL, instance = null))
        assertEquals(
            listOf(Active("https://ha.example.com", REMOTE)),
            candidates(server("", remote = "https://ha.example.com"), access = LOCAL, instance = null),
        )
    }

    @Test
    fun `a typed http home without a verified instance is used as typed`() {
        val list = candidates(server("http://10.8.0.1:8123"), access = OTHER, instance = null)
        assertEquals(listOf(Active("http://10.8.0.1:8123", HOME)), list)
    }

    @Test
    fun `an address inside the home network is not tried from mobile data`() {
        listOf(
            "http://192.168.1.10:8123",
            "https://192.168.1.10:8123",
            "https://homeassistant.local:8123",
            "http://homeassistant:8123",
            "http://[fd00::10]:8123",
            // Tailscale, or a stranger's phone in the carrier's network.
            "http://100.64.0.5:8123",
            "http://100.127.255.254:8123",
            "http://[fe80::1]:8123",
        ).forEach {
            assertEquals(it, emptyList<Active>(), candidates(server(it), access = OUTSIDE))
            assertEquals(it, listOf(Active(it, HOME)), candidates(server(it), access = OTHER))
            assertEquals(it, listOf(Active(it, HOME)), candidates(server(it), access = LOCAL))
        }
    }

    @Test
    fun `a device on the phone's own hotspot is tried on mobile data`() {
        val s = server("http://192.168.43.20:8123")
        val list = runBlocking { HaEndpoint.candidates(s, OUTSIDE, tethered = { it == "192.168.43.20" }) { null } }
        assertEquals(listOf(Active("http://192.168.43.20:8123", HOME)), list)
    }

    @Test
    fun `an address is matched to the hotspot's subnet`() {
        val hotspot = InetAddress.getByName("192.168.43.1")
        assertTrue(HaEndpoint.inSubnet("192.168.43.20", hotspot, 24))
        assertFalse(HaEndpoint.inSubnet("192.168.1.10", hotspot, 24))
        assertFalse(HaEndpoint.inSubnet("homeassistant.local", hotspot, 24))
        assertFalse(HaEndpoint.inSubnet("192.168.43.20", InetAddress.getByName("fe80::1"), 64))
    }

    @Test
    fun `a home address that works from anywhere is tried on mobile data`() {
        listOf(
            "https://ha.example.com",
            "http://ha.example.com:8123",
            "http://100.128.0.5:8123",
            "http://[2001:db8::10]:8123",
            "http://127.0.0.1:8123",
            "http://localhost:8123",
        ).forEach { assertEquals(it, listOf(Active(it, HOME)), candidates(server(it), access = OUTSIDE)) }
    }

    @Test
    fun `an http home that never worked gets no token, on any network`() {
        val s = server("http://192.168.1.10:8123", remote = "https://ha.example.com").copy(homeUnconfirmed = true)
        assertEquals(listOf(Active("https://ha.example.com", REMOTE)), candidates(s, access = LOCAL))
        assertEquals(listOf(Active("https://ha.example.com", REMOTE)), candidates(s, access = OUTSIDE))
        // It isn't used, so it isn't what the "unencrypted on any network" warning is about.
        assertFalse(s.homeIsUnverifiedHttp)
    }

    @Test
    fun `home comes first on Wi-Fi, remote first on mobile data`() {
        val s = server("https://ha.local.example.com", remote = "https://ha.example.com")
        val home = Active("https://ha.local.example.com", HOME)
        val remote = Active("https://ha.example.com", REMOTE)
        assertEquals(listOf(home, remote), candidates(s, access = LOCAL))
        assertEquals(listOf(remote, home), candidates(s, access = OUTSIDE))
    }

    @Test
    fun `a remote address equal to the home one is tried once`() {
        val s = server("https://ha.example.com", remote = "https://ha.example.com")
        assertEquals(listOf(Active("https://ha.example.com", HOME)), candidates(s, access = LOCAL))
    }

    // ---- redirects (what counts as Home Assistant is TokenRules.ofHttp, see TokenRulesTest) ----

    @Test
    fun `no client follows an https address to plain http`() {
        assertFalse(HaHttp.client.followSslRedirects)
        assertFalse(HaEndpoint.probeClient.followSslRedirects)
    }

    private fun server(homeUrl: String, remote: String = "", homeUuid: String = "") =
        ServerSettings(homeUrl = homeUrl, remoteUrl = remote, token = "t", homeUuid = homeUuid)
}
