package io.github.kopecmi8.hasstiles.ha

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.testing.FakeLogin
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
class HaSignInTest {

    private val ha = FakeLogin()

    @After
    fun tearDown() = ha.close()

    private fun attempt() = HaSignIn.Attempt(ha.url, "app.debug://auth-callback")

    @Test
    fun `the login page is asked for with the app's address and a challenge`() {
        val attempt = attempt()
        val page = attempt.pageUrl.toHttpUrl()
        assertEquals("/auth/authorize", page.encodedPath)
        assertEquals(HaSignIn.CLIENT_ID, page.queryParameter("client_id"))
        assertEquals("app.debug://auth-callback", page.queryParameter("redirect_uri"))
        assertEquals("S256", page.queryParameter("code_challenge_method"))
        assertEquals(HaSignIn.challenge(attempt.verifier), page.queryParameter("code_challenge"))
        // 43 to 128 characters, or Home Assistant refuses it.
        assertEquals(43, attempt.verifier.length)
        assertNotEquals(attempt.state, attempt().state)
    }

    @Test
    fun `the challenge is the one of RFC 7636`() = assertEquals(
        "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
        HaSignIn.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
    )

    @Test
    fun `a code is taken only from the answer to this sign-in`() {
        val attempt = attempt()
        assertEquals("abc", attempt.codeFrom("app.debug://auth-callback?code=abc&state=${attempt.state}"))
        assertNull(attempt.codeFrom("app.debug://auth-callback?code=abc&state=other"))
        assertNull(attempt.codeFrom("app.debug://auth-callback?code=abc"))
        assertNull(attempt.codeFrom("app.debug://auth-callback?state=${attempt.state}"))
        assertNull(attempt.codeFrom("https://elsewhere?code=abc&state=${attempt.state}"))
    }

    @Test
    fun `a code becomes a long-lived token and the session ends`() = runBlocking {
        val attempt = attempt()
        assertEquals(ha.token, HaSignIn.createToken(attempt, "abc", "Hass Tiles test"))
        val exchange = ha.forms.first { it.first == "/auth/token" }.second
        assertEquals("abc", exchange["code"])
        assertEquals(HaSignIn.CLIENT_ID, exchange["client_id"])
        assertEquals(attempt.verifier, exchange["code_verifier"])
        assertEquals("Hass Tiles test", ha.created.single())
        assertEquals("refresh", ha.forms.first { it.first == "/auth/revoke" }.second["token"])
    }

    @Test
    fun `a refused code says why`() {
        ha.refuseCode = true
        val e = assertThrows(HaSignIn.Refused::class.java) { runBlocking { HaSignIn.createToken(attempt(), "abc", "x") } }
        assertEquals("User cannot authenticate remotely", e.reason)
        assertTrue(ha.created.isEmpty())
    }

    @Test
    fun `the session ends also when no token was created`() {
        ha.refuseToken = true
        assertThrows(HaSignIn.Refused::class.java) { runBlocking { HaSignIn.createToken(attempt(), "abc", "x") } }
        assertTrue(ha.forms.any { it.first == "/auth/revoke" })
    }

    @Test
    fun `deleting a token names it by the id it carries`() = runBlocking {
        HaSignIn.deleteToken(ha.url, ha.token, signedInWith = "other")
        assertEquals(listOf("other" to "token-id"), ha.deleted)
        // Not one of Home Assistant's: nothing to delete, and nothing breaks.
        HaSignIn.deleteToken(ha.url, "pasted")
        assertEquals(1, ha.deleted.size)
    }

    @Test
    fun `the login is looked for at the addresses that answer`() {
        runBlocking { assertEquals(ha.url, HaSignIn.findLogin(listOf("http://127.0.0.1:1", ha.url))) }
        assertThrows(IOException::class.java) { runBlocking { HaSignIn.findLogin(listOf("http://127.0.0.1:1")) } }
    }

    @Test
    fun `a mistyped address doesn't keep the login from being found at the other`() = runBlocking {
        assertEquals(ha.url, HaSignIn.findLogin(listOf("https://ha.example.com:81234", ha.url)))
        assertThrows(IOException::class.java) { runBlocking { HaSignIn.findLogin(listOf("https://ha.example.com:81234")) } }
        Unit
    }

    @Test
    fun `the login of an older Home Assistant is found too`() {
        ha.oldProviders = true
        runBlocking { assertEquals(ha.url, HaSignIn.findLogin(listOf(ha.url))) }
    }

    @Test
    fun `each token has a name of its own`() = assertTrue(
        HaSignIn.tokenName(LocalDateTime.of(2027, 1, 2, 3, 4, 5)).let { it.startsWith("Hass Tiles (") && it.endsWith("2027-01-02 03:04:05") },
    )

    @Test
    fun `the web page allows the addresses the builds return to, near its top`() {
        val page = File("../docs/android/index.html").readText().take(10_000)
        for (id in listOf("io.github.kopecmi8.hasstiles", "io.github.kopecmi8.hasstiles.debug")) {
            assertTrue(id, """<link rel="redirect_uri" href="${HaSignIn.redirectUri(id)}">""" in page)
        }
    }
}
