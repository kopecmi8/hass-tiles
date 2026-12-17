package io.github.kopecmi8.hasstiles.ha

import io.github.kopecmi8.hasstiles.data.ServerSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HaEndpointTest {

    @Test
    fun `local http addresses need verification over mDNS`() {
        listOf(
            "",
            "http://homeassistant.local:8123",
            "http://192.168.1.10:8123",
            "http://10.0.0.5:8123",
            "http://172.20.1.1:8123",
            "http://127.0.0.1:8123",
            "http://169.254.3.4:8123",
            "http://[fe80::1]:8123",
        ).forEach { assertTrue(it, HaEndpoint.needsVerification(it)) }
    }

    @Test
    fun `https and public http addresses are not looked up over mDNS`() {
        listOf(
            "https://192.168.1.10:8123",
            "https://ha.example.com",
            "http://ha.example.com:8123",
            "http://8.8.8.8:8123",
            "http://172.32.0.1:8123",
        ).forEach { assertFalse(it, HaEndpoint.needsVerification(it)) }
    }

    @Test
    fun `only a typed http home without a verified instance is unverified`() {
        fun server(homeUrl: String, homeUuid: String = "") = ServerSettings(homeUrl = homeUrl, token = "t", homeUuid = homeUuid)
        assertTrue(server("http://192.168.1.10:8123").homeIsUnverifiedHttp)
        assertFalse(server("http://192.168.1.10:8123", homeUuid = "u").homeIsUnverifiedHttp)
        assertFalse(server("https://ha.example.com").homeIsUnverifiedHttp)
        assertFalse(server("").homeIsUnverifiedHttp)
    }
}
