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
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    private lateinit var ha: HttpServer
    private lateinit var controller: ActivityController<ComponentActivity>
    private var saved: ServerSettings? = null

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        ha = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0).apply {
            createContext("/") { exchange ->
                tokens += exchange.requestHeaders.getFirst("Authorization").orEmpty()
                val body = """{"message":"API running."}""".toByteArray()
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            start()
        }
        val existing = ServerSettings(
            homeUrl = "http://127.0.0.1:${ha.address.port}",
            remoteUrl = "",
            token = "saved-token",
            homeUnconfirmed = true,
        )
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent {
            HassTilesTheme {
                ServerForm(existing, onSaved = { server, _ -> saved = server }, Modifier.verticalScroll(rememberScrollState()))
            }
        }
        compose.onNodeWithText(app.getString(R.string.server_connect)).performScrollTo().performClick()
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
    }

    @Test
    fun `yes connects with the saved token and confirms the address`() {
        compose.onNodeWithText(app.getString(R.string.home_consent_ok)).performClick()
        await { saved != null }
        assertEquals("saved-token", saved!!.token)
        assertFalse(saved!!.homeUnconfirmed)
        assertEquals(setOf("Bearer saved-token"), tokens.toSet())
    }

    @Test
    fun `cancel sends and saves nothing`() {
        compose.onNodeWithText(app.getString(R.string.cancel)).performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText(app.getString(R.string.home_consent_title)).fetchSemanticsNodes().size)
        assertNull(saved)
        assertEquals(emptyList<String>(), tokens.toList())
    }
}
