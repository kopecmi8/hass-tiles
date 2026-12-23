package io.github.kopecmi8.hasstiles.ha

import io.github.kopecmi8.hasstiles.data.ServerSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionPlaceTest {

    @After
    fun tearDown() = ConnectionPlace.record(null)

    @Test
    fun `with one address home and away can't be told apart, so where it is becomes unknown`() {
        ConnectionPlace.record(HaEndpoint.Kind.HOME)
        assertEquals(true, ConnectionPlace.home.value)
        // The away address was removed: an item shown only away must not stay hidden for good.
        ConnectionPlace.record(HaEndpoint.Kind.HOME.takeIf { ServerSettings(homeUrl = "", token = "t").tellsHomeFromAway })
        assertNull(ConnectionPlace.home.value)
    }

    @Test
    fun `home and away are told apart only with two different addresses`() {
        assertFalse(ServerSettings(homeUrl = "", token = "t").tellsHomeFromAway)
        assertTrue(ServerSettings(homeUrl = "http://192.168.1.5:8123", remoteUrl = "https://x.ui.nabu.casa", token = "t").tellsHomeFromAway)
        assertFalse(ServerSettings(homeUrl = "https://ha.example.com", remoteUrl = "https://HA.example.com", token = "t").tellsHomeFromAway)
    }

    @Test
    fun `a home address the app never tries can't tell home from away`() {
        val remote = "https://x.ui.nabu.casa"
        // Plain http that didn't answer when saved: not used until saved where it works.
        assertFalse(ServerSettings(homeUrl = "http://192.168.1.5:8123", remoteUrl = remote, token = "t", homeUnconfirmed = true).tellsHomeFromAway)
        // The default address with no instance found: never tried blind.
        assertFalse(ServerSettings(homeUrl = "", remoteUrl = remote, token = "t").tellsHomeFromAway)
        assertTrue(ServerSettings(homeUrl = "", remoteUrl = remote, token = "t", homeUuid = "abc").tellsHomeFromAway)
        assertTrue(ServerSettings(homeUrl = "http://192.168.1.5:8123", remoteUrl = remote, token = "t").tellsHomeFromAway)
        assertTrue(ServerSettings(homeUrl = "https://ha.lan", remoteUrl = remote, token = "t", homeUnconfirmed = true).tellsHomeFromAway)
    }
}
