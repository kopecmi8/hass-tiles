package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.HaEndpoint
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** A lawn mower's sheet: which commands it offers in each state and what they send. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class MowerControlTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<EntityControlActivity>? = null
    private val sent = CopyOnWriteArrayList<Trigger>()
    private val realSend: (Context, Trigger, suspend () -> Unit, suspend (Boolean) -> Unit) -> Unit = Triggers.send

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        Triggers.send = { _, trigger, _, onDone -> sent += trigger; runBlocking { onDone(true) } }
    }

    @After
    fun tearDown() {
        close()
        Triggers.send = realSend
        StateRepository.remove(BATTERY)
        StateRepository.remove(OTHER)
    }

    @Test
    fun `a mower in its dock can only start`() {
        open("docked")
        button(R.string.control_return_home).assertIsNotEnabled()
        button(R.string.control_stop).assertDoesNotExist()
        assertEquals("start_mowing", tapped(R.string.control_start))
    }

    @Test
    fun `a mowing one can pause or go home`() {
        open("mowing")
        button(R.string.control_start).assertDoesNotExist()
        assertEquals("pause", tapped(R.string.control_pause))
        assertEquals("dock", tapped(R.string.control_return_home))
    }

    @Test
    fun `a paused one resumes, and one switched off or stuck can start or go home`() {
        open("paused")
        assertEquals("start_mowing", tapped(R.string.control_resume))
        listOf("idle", "error").forEach {
            open(it)
            button(R.string.control_start).assertIsEnabled()
            button(R.string.control_return_home).assertIsEnabled()
        }
    }

    @Test
    fun `stop is there for a mower that supports it, while it moves`() {
        open("mowing", features = 15)
        assertEquals("stop", tapped(R.string.control_stop))
        listOf("docked", "idle", "paused").forEach {
            open(it, features = 15)
            button(R.string.control_stop).assertIsNotEnabled()
        }
    }

    @Test
    fun `without pause a mowing one can't be started again`() {
        open("mowing", features = 1)
        button(R.string.control_start).assertIsNotEnabled()
        button(R.string.control_return_home).assertDoesNotExist()
    }

    @Test
    fun `the battery is its device's sensor as it is now, not another one named alike or an old value`() {
        fun battery(id: String, level: String) = EntityState(id, level, buildJsonObject { put("device_class", "battery") })
        StateRepository.upsertAll(listOf(battery(OTHER, "12"), battery(BATTERY, "100")))
        val server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                    "/api/websocket" -> MockResponse.Builder().webSocketUpgrade(Registry()).build()
                    "/api/states/$BATTERY" ->
                        MockResponse(body = """{"entity_id":"$BATTERY","state":"15","attributes":{"device_class":"battery"}}""")
                    else -> MockResponse(body = "{}")
                }
            }
            start()
        }
        try {
            HaEndpoint.init(app)
            HaEndpoint.invalidate()
            runBlocking { Settings.saveServer(app, ServerSettings(homeUrl = "http://127.0.0.1:${server.port}", token = "mower-token")) }
            open("mowing")
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                compose.onAllNodes(hasText("15 %")).fetchSemanticsNodes().isNotEmpty()
            }
        } finally {
            close()
            runBlocking { Settings.saveServer(app, ServerSettings(homeUrl = "", token = "")) }
            server.close()
            HaEndpoint.invalidate()
        }
    }

    /** Home Assistant's entity registry: the mower and its battery on one device, a sensor named alike on another. */
    private class Registry : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send("""{"type":"auth_required"}""")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            fun answer(result: String) = webSocket.send("""{"id":1,"type":"result","success":true,"result":$result}""")
            when {
                "\"auth\"" in text -> webSocket.send("""{"type":"auth_ok"}""")
                "list_for_display" in text ->
                    answer("""{"entities":[{"ei":"$MOWER","di":"m"},{"ei":"$OTHER","di":"o"},{"ei":"$BATTERY","di":"m"}]}""")
                "get_entries" in text -> answer("""{"$BATTERY":{"original_device_class":"battery"}}""")
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, reason)
        }
    }

    private fun button(label: Int) = compose.onNodeWithContentDescription(app.getString(label))

    /** The service that a tap on the button sends to the mower. */
    private fun tapped(label: Int): String {
        sent.clear()
        button(label).performClick()
        compose.waitUntil(5_000) { sent.isNotEmpty() }
        return sent.single().also { assertEquals(Trigger("Mower", listOf(MOWER), "lawn_mower", it.service), it) }.service
    }

    private fun open(state: String, features: Int = 7) {
        close()
        StateRepository.upsertAll(listOf(EntityState(MOWER, state, buildJsonObject {
            put("friendly_name", "Mower")
            put("supported_features", features)
        })))
        controller = Robolectric.buildActivity(EntityControlActivity::class.java, EntityControlActivity.intent(app, WidgetItem(MOWER))).setup()
        compose.waitUntil(5_000) {
            compose.waitForIdle()
            compose.onAllNodes(hasText("Mower")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun close() {
        controller?.pause()?.stop()?.destroy()
        controller = null
        StateRepository.remove(MOWER)
    }

    private companion object {
        const val MOWER = "lawn_mower.mower"
        const val BATTERY = "sensor.robo_charge"
        const val OTHER = "sensor.mower_shed_motion_battery"
    }
}
