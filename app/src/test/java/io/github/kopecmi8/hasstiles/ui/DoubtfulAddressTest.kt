package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.ha.HaException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.Security

/** A mistyped address next to one that works: the form asks instead of saving it. */
@RunWith(AndroidJUnit4::class)
class DoubtfulAddressTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<ComponentActivity>? = null
    private var ha: HttpServer? = null

    private fun show(content: @Composable () -> Unit) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent { HassTilesTheme(content) }
        }
        compose.waitForIdle()
    }

    private fun click(text: Int) = compose.onNodeWithText(app.getString(text)).performClick()

    private fun shown(text: Int) = compose.onAllNodesWithText(app.getString(text)).fetchSemanticsNodes().isNotEmpty()

    private fun await(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        ha?.stop(0)
    }

    @Test
    fun `a home address that doesn't answer isn't saved without asking`() {
        val away = startHomeAssistant()
        // Port 1: nothing listens there.
        val existing = ServerSettings("http://127.0.0.1:1", away, token = "", homeUnconfirmed = true)
        asksInsteadOfSaving(existing, R.string.home_doubtful_title, afterConnect = ::sayAtHome)
    }

    @Test
    fun `a new away address that doesn't answer isn't saved without asking`() {
        val existing = ServerSettings(startHomeAssistant(), "", token = "")
        asksInsteadOfSaving(existing, R.string.remote_doubtful_title) {
            compose.onNode(hasSetTextAction() and hasText(app.getString(R.string.server_remote_url)))
                .performScrollTo().performTextInput("http://127.0.0.1:1")
        }
    }

    /** The address never worked, so whether this is home is asked before trying it. */
    private fun sayAtHome() {
        await { shown(R.string.home_consent_title) }
        click(R.string.home_consent_ok)
    }

    private fun startHomeAssistant(): String {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0).also { ha = it }
        server.createContext("/") { exchange ->
            exchange.sendResponseHeaders(200, 2)
            exchange.responseBody.use { it.write("{}".toByteArray()) }
        }
        server.start()
        return "http://127.0.0.1:${server.address.port}"
    }

    private fun asksInsteadOfSaving(existing: ServerSettings, title: Int, afterConnect: () -> Unit = {}, edit: () -> Unit = {}) {
        var saved: ServerSettings? = null
        show { ServerForm(existing, onSaved = { s, _ -> saved = s }, Modifier.verticalScroll(rememberScrollState())) }
        edit()
        compose.onNodeWithText(app.getString(R.string.paste_token)).performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText(app.getString(R.string.server_token))).performScrollTo().performTextInput("t")
        compose.onNodeWithText(app.getString(R.string.server_connect)).performScrollTo().performClick()
        afterConnect()
        await { shown(title) }
        assertNull(saved)

        click(R.string.address_doubtful_fix)
        compose.waitForIdle()
        assertTrue(!shown(title))
        assertNull(saved)
    }

    @Test
    fun `the address found on the network is offered`() {
        var used: String? = null
        show { DoubtfulAddressDialog("http://192.168.1.99:8123", home = true, redirect = null, "http://192.168.1.10:8123", { used = it }, {}, {}) }
        click(R.string.home_doubtful_use_found)
        assertEquals("http://192.168.1.10:8123", used)
    }

    @Test
    fun `a redirect is named with where it leads`() {
        val redirect = HaException.Redirected("http://ha.example.com", "https://ha.example.com")
        show { DoubtfulAddressDialog(redirect.from, home = false, redirect, null, {}, {}, {}) }
        compose.onNodeWithText(app.getString(R.string.error_redirected, redirect.from, redirect.to)).assertExists()
    }

    @Test
    fun `saving that fails after Save anyway shows an error in the form`() {
        // Encrypting the token needs the Android Keystore; other tests may have left a fake one.
        Security.removeProvider("AndroidKeyStore")
        val existing = ServerSettings("http://127.0.0.1:1", startHomeAssistant(), token = "", homeUnconfirmed = true)
        show { ServerForm(existing, onSaved = { _, _ -> }, Modifier.verticalScroll(rememberScrollState())) }
        compose.onNodeWithText(app.getString(R.string.paste_token)).performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText(app.getString(R.string.server_token))).performScrollTo().performTextInput("t")
        compose.onNodeWithText(app.getString(R.string.server_connect)).performScrollTo().performClick()
        sayAtHome()
        await { shown(R.string.home_doubtful_title) }
        click(R.string.address_doubtful_save)
        val prefix = app.getString(R.string.error_network, "").substringBefore("(")
        await { compose.onAllNodesWithText(prefix, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `without one found, it can be fixed or saved anyway`() {
        var savedAnyway = false
        show { DoubtfulAddressDialog("http://192.168.1.99:8123", home = true, redirect = null, null, {}, { savedAnyway = true }, {}) }
        assertTrue(!shown(R.string.home_doubtful_use_found))
        click(R.string.address_doubtful_save)
        assertTrue(savedAnyway)
    }
}
