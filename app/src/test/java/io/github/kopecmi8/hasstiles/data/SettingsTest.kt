package io.github.kopecmi8.hasstiles.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {

    @Test
    fun `a home address gets http and loses the trailing slash`() {
        assertEquals("http://homeassistant.local:8123", Settings.normalizeUrl("homeassistant.local:8123/"))
        assertEquals("http://192.168.1.10:8123", Settings.normalizeUrl("  192.168.1.10:8123  "))
        assertEquals("http://ha.lan:8123", Settings.normalizeUrl("http://ha.lan:8123//"))
    }

    @Test
    fun `an away address gets https, so the token isn't sent unencrypted by accident`() {
        assertEquals("https://xyz.ui.nabu.casa", Settings.normalizeUrl("xyz.ui.nabu.casa/", defaultScheme = "https"))
        // A scheme typed by hand is kept, http too (the form warns about it).
        assertEquals("http://ha.example.com", Settings.normalizeUrl("http://ha.example.com", defaultScheme = "https"))
        assertEquals("HTTPS://ha.example.com", Settings.normalizeUrl("HTTPS://ha.example.com/", defaultScheme = "https"))
    }

    @Test
    fun `an empty address stays empty`() {
        assertEquals("", Settings.normalizeUrl(""))
        assertEquals("", Settings.normalizeUrl("   ", defaultScheme = "https"))
    }

    @Test
    fun `the WebSocket address keeps the encryption of the http one`() {
        assertEquals("ws://192.168.1.10:8123/api/websocket", webSocketUrl("http://192.168.1.10:8123"))
        assertEquals("wss://ha.example.com/api/websocket", webSocketUrl("https://ha.example.com"))
        assertEquals("wss://ha.example.com/api/websocket", webSocketUrl("HTTPS://ha.example.com"))
        assertEquals("ws://ha.lan/api/websocket", webSocketUrl("HTTP://ha.lan"))
    }

    @Test
    fun `an empty home address means Home Assistant's default`() {
        val s = ServerSettings(homeUrl = "", remoteUrl = "https://ha.example.com", token = "t")
        assertEquals(ServerSettings.DEFAULT_HOME_URL, s.effectiveHomeUrl)
        assertEquals(listOf(ServerSettings.DEFAULT_HOME_URL, "https://ha.example.com"), s.urls)
        assertEquals(listOf("https://ha.example.com"), ServerSettings("https://ha.example.com", "https://ha.example.com", "t").urls)
    }

    @Test
    fun `configured means a token is saved`() {
        assertTrue(ServerSettings(homeUrl = "", token = "t").isConfigured)
        // What Settings reads when the token can't be decrypted any more.
        assertFalse(ServerSettings(homeUrl = "http://ha.lan", token = "").isConfigured)
    }

    @Test
    fun `a typed http home is unverified whatever the case of its scheme`() {
        assertTrue(ServerSettings(homeUrl = "HTTP://192.168.1.10:8123", token = "t").homeIsUnverifiedHttp)
    }
}
