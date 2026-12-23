package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Intent
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Adding entities in a large home: the lists in the widget's and a group's editor go on to the
 * last entity (they once ended after 150), and a button takes the user back to the top.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class EntityPickerTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private var controller: ActivityController<ConfigureActivity>? = null

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        thread(isDaemon = true) {
            while (true) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { socket.use { answer(it) } } }
            }
        }
        runBlocking {
            Settings.saveServer(app, ServerSettings(homeUrl = "http://127.0.0.1:${server.localPort}", token = "test-token"))
            WidgetConfigStore.save(app, WIDGET, WidgetConfig(items = listOf(GROUP)))
        }
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        server.close()
    }

    @Test
    fun `adding to a widget offers every entity, and a button leads back to the top`() {
        launch(Intent(app, ConfigureActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, WIDGET))
        scrollsToTheLastEntityAndBack(top = hasSetTextAction() and hasText(app.getString(R.string.configure_widget_title)))
    }

    @Test
    fun `adding to a group offers every entity, and a button leads back to the top`() {
        launch(ConfigureActivity.editGroupIntent(app, WIDGET, GROUP.entityId))
        scrollsToTheLastEntityAndBack(top = hasSetTextAction() and hasText(app.getString(R.string.item_name)))
    }

    private fun scrollsToTheLastEntityAndBack(top: SemanticsMatcher) {
        val toTop = hasContentDescription(app.getString(R.string.scroll_to_top))
        // The first entity shows below the fields once Home Assistant answered.
        await { exists(top) }
        await { runCatching { list().performScrollToNode(hasText("Sensor 0000")) }.isSuccess }
        compose.onNode(toTop).assertDoesNotExist()

        list().performScrollToNode(hasText("Sensor %04d".format(ENTITIES - 1)))
        await { exists(toTop) }
        compose.onNode(toTop).performClick()

        await { exists(top) && !exists(toTop) }
        compose.onNode(top).assertIsDisplayed()
    }

    private fun launch(intent: Intent) {
        controller = Robolectric.buildActivity(ConfigureActivity::class.java, intent).setup()
    }

    private fun list() = compose.onNode(hasScrollToIndexAction())

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    /** Also runs what was posted to the main thread, which waitUntil alone doesn't under Robolectric. */
    private fun await(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 10_000) {
        compose.waitForIdle()
        condition()
    }

    /** Home Assistant as far as the lists need it: all states, but no registry. */
    private fun answer(socket: Socket) {
        val input = socket.getInputStream().bufferedReader()
        val request = input.readLine() ?: return
        generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }.count()
        val states = List(ENTITIES) {
            """{"entity_id":"sensor.s$it","state":"$it","attributes":{"friendly_name":"Sensor ${"%04d".format(it)}"}}"""
        }.joinToString(",", "[", "]")
        val (status, body) = when {
            request.startsWith("GET /api/states ") -> "200 OK" to states
            // Whether Home Assistant is there at all.
            request.startsWith("GET /api/ ") -> "200 OK" to "{}"
            else -> "404 Not Found" to ""
        }
        socket.getOutputStream().write(
            "HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray(),
        )
    }

    private companion object {
        const val WIDGET = 101
        const val ENTITIES = 400
        val GROUP = WidgetItem("${WidgetItem.GROUP_PREFIX}kitchen", name = "Kitchen", members = listOf("sensor.s1"))
    }
}
