package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.sun.net.httpserver.HttpServer
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Coming home after the app was set up elsewhere: Connect with the saved token asks whether this is
 * home, and sends nothing before the answer.
 */
@RunWith(AndroidJUnit4::class)
class HomeConsentTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val tokens = CopyOnWriteArrayList<String>()
    private val awayTokens = CopyOnWriteArrayList<String>()
    private lateinit var ha: HttpServer
    private lateinit var away: HttpServer
    private lateinit var controller: ActivityController<ComponentActivity>
    private var saved: ServerSettings? = null

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        ha = homeAssistant(tokens)
        away = homeAssistant(awayTokens)
    }

    private fun homeAssistant(tokens: MutableList<String>) =
        HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0).apply {
            createContext("/") { exchange ->
                tokens += exchange.requestHeaders.getFirst("Authorization").orEmpty()
                val body = """{"message":"API running."}""".toByteArray()
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            start()
        }

    /** Connect in the form, up to the question. [newToken]: entered instead of keeping the saved one. */
    private fun connect(remoteUrl: String = "", newToken: String? = null) {
        val existing = ServerSettings(
            homeUrl = "http://127.0.0.1:${ha.address.port}",
            remoteUrl = remoteUrl,
            token = "saved-token",
            homeUnconfirmed = true,
        )
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent {
            HassTilesTheme {
                ServerForm(existing, onSaved = { server, _ -> saved = server }, Modifier.verticalScroll(rememberScrollState()))
            }
        }
        newToken?.let {
            compose.onNodeWithText(app.getString(R.string.paste_token)).performScrollTo().performClick()
            compose.onNodeWithText(app.getString(R.string.server_token)).performScrollTo().performTextInput(it)
        }
        val button = if (newToken != null) R.string.server_connect else R.string.save
        compose.onNodeWithText(app.getString(button)).performScrollTo().performClick()
        await {
            compose.onAllNodes(hasText(app.getString(R.string.home_consent_title))).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("nothing is sent before the answer", emptyList<String>(), tokens.toList())
    }

    private fun await(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
        ha.stop(0)
        away.stop(0)
    }

    @Test
    fun `yes connects with the saved token and confirms the address`() {
        connect()
        compose.onNodeWithText(app.getString(R.string.home_consent_ok)).performClick()
        await { saved != null }
        assertEquals("saved-token", saved!!.token)
        assertFalse(saved!!.homeUnconfirmed)
        // The widgets get their states now, not at the next periodic refresh.
        assertEquals(1, WorkManager.getInstance(app).getWorkInfosForUniqueWork("refresh_now").get().size)
        assertEquals(setOf("Bearer saved-token"), tokens.toSet())
    }

    @Test
    fun `a new token isn't sent to an address that never worked before the answer either`() {
        connect(newToken = "new-token")
        compose.onNodeWithText(app.getString(R.string.home_consent_ok)).performClick()
        await { saved != null }
        assertEquals("new-token", saved!!.token)
        assertEquals(setOf("Bearer new-token"), tokens.toSet())
    }

    @Test
    fun `not at home saves the new token without sending it to the home address`() {
        connect(remoteUrl = "http://127.0.0.1:${away.address.port}", newToken = "new-token")
        compose.onNodeWithText(app.getString(R.string.home_consent_away)).performClick()
        await { saved != null }
        assertEquals("new-token", saved!!.token)
        assertTrue(saved!!.homeUnconfirmed)
        assertEquals(emptyList<String>(), tokens.toList())
        assertEquals(setOf("Bearer new-token"), awayTokens.toSet())
    }

    @Test
    fun `cancel sends and saves nothing`() {
        connect()
        // Without an away address there is nothing to connect through elsewhere.
        assertEquals(0, compose.onAllNodesWithText(app.getString(R.string.home_consent_away)).fetchSemanticsNodes().size)
        compose.onNodeWithText(app.getString(R.string.cancel)).performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText(app.getString(R.string.home_consent_title)).fetchSemanticsNodes().size)
        assertNull(saved)
        assertEquals(emptyList<String>(), tokens.toList())
    }
}
