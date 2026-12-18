package io.github.kopecmi8.hasstiles.ha

import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.ha.TokenRules.LiveAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class TokenRulesTest {

    private val server = ServerSettings(homeUrl = "http://ha:8123", token = "t")
    private val rejected = server.copy(tokenRejected = true)

    @Test
    fun `only 401 means the token was rejected`() {
        assertNull(TokenRules.ofHttp(200))
        assertNull(TokenRules.ofHttp(201))
        assertEquals(HaFailure.TOKEN_REJECTED, TokenRules.ofHttp(401))
        // A banned IP, a call that needs an admin, a failing HA or proxy: may pass later.
        for (code in listOf(400, 403, 404, 500, 502, 503, 504)) {
            assertEquals("$code", HaFailure.SERVER_ERROR, TokenRules.ofHttp(code))
        }
    }

    @Test
    fun `exceptions tell a rejected token from an outage`() {
        assertEquals(HaFailure.TOKEN_REJECTED, TokenRules.of(HaException.Unauthorized()))
        assertEquals(HaFailure.SERVER_ERROR, TokenRules.of(HaException.Http(503)))
        assertEquals(HaFailure.UNREACHABLE, TokenRules.of(SocketTimeoutException()))
        assertEquals(HaFailure.UNREACHABLE, TokenRules.of(ConnectException()))
        assertEquals(HaFailure.UNREACHABLE, TokenRules.of(UnknownHostException()))
        assertEquals(HaFailure.UNREACHABLE, TokenRules.of(IOException("Not Home Assistant: HTTP 404")))
    }

    @Test
    fun `auth_invalid is a rejection, other WebSocket messages are not`() {
        assertTrue(TokenRules.isRejection("auth_invalid"))
        for (type in listOf("auth_required", "auth_ok", "result", "event", null)) {
            assertFalse("$type", TokenRules.isRejection(type))
        }
    }

    @Test
    fun `a handshake refused with 401 is a rejection, other failures are not`() {
        assertTrue(TokenRules.isRejectedHandshake(401))
        assertFalse(TokenRules.isRejectedHandshake(null))
        assertFalse(TokenRules.isRejectedHandshake(403))
        assertFalse(TokenRules.isRejectedHandshake(502))
    }

    @Test
    fun `the mark holds only for the token it was set for`() {
        assertTrue(TokenRules.isRejected(storedToken = "enc-1", rejectedFor = "enc-1"))
        // A token saved since (each save encrypts anew, even the same token).
        assertFalse(TokenRules.isRejected(storedToken = "enc-2", rejectedFor = "enc-1"))
        assertFalse(TokenRules.isRejected(storedToken = "enc-1", rejectedFor = null))
        assertFalse(TokenRules.isRejected(storedToken = null, rejectedFor = "enc-1"))
        assertFalse(TokenRules.isRejected(storedToken = null, rejectedFor = null))
    }

    @Test
    fun `live updates stay off with a rejected token, whatever the screen or network does`() {
        assertEquals(LiveAction.CONNECT, TokenRules.liveAction(server, enabled = true, hasEntities = true, screenOn = true))
        assertEquals(LiveAction.BLOCKED, TokenRules.liveAction(rejected, enabled = true, hasEntities = true, screenOn = true))
        // The screen going off and on again doesn't bring the connection back.
        assertEquals(LiveAction.BLOCKED, TokenRules.liveAction(rejected, enabled = true, hasEntities = true, screenOn = false))
    }

    @Test
    fun `live updates connect again once a new token is saved`() {
        val saved = rejected.copy(token = "new", tokenRejected = false)
        assertEquals(LiveAction.CONNECT, TokenRules.liveAction(saved, enabled = true, hasEntities = true, screenOn = true))
    }

    @Test
    fun `live updates turned off, no token or no entities stop the service`() {
        assertEquals(LiveAction.STOP, TokenRules.liveAction(rejected, enabled = false, hasEntities = true, screenOn = true))
        assertEquals(LiveAction.STOP, TokenRules.liveAction(server, enabled = true, hasEntities = false, screenOn = true))
        assertEquals(LiveAction.STOP, TokenRules.liveAction(server.copy(token = ""), enabled = true, hasEntities = true, screenOn = true))
        assertEquals(LiveAction.PAUSE, TokenRules.liveAction(server, enabled = true, hasEntities = true, screenOn = false))
    }

    @Test
    fun `a token rejected in this process is known until it is forgotten`() {
        try {
            TokenRejection.remember("old")
            assertTrue(TokenRejection.isKnownRejected("old"))
            assertFalse(TokenRejection.isKnownRejected("new"))
            assertFalse(TokenRejection.isKnownRejected(""))
            TokenRejection.forget()
            assertFalse(TokenRejection.isKnownRejected("old"))
        } finally {
            TokenRejection.forget()
        }
    }
}
