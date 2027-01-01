package io.github.kopecmi8.hasstiles.ha

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.test.core.app.ApplicationProvider
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import io.github.kopecmi8.hasstiles.widget.HassTilesWidgetReceiver
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A refresh whose answer is older than what the live connection brought while it was on its way. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RefreshOrderTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    /** What happens after Home Assistant has put its answer together, before it arrives. */
    private var onItsWay: () -> Unit = {}

    /** What happens while Home Assistant runs a service, before it answers that it failed. */
    private var duringCall: () -> Unit = {}

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                if (path.startsWith("/api/states")) onItsWay()
                if (path.startsWith("/api/services")) {
                    duringCall()
                    return MockResponse(code = 500)
                }
                return MockResponse(
                    body = when (path) {
                        "/api/states" -> "[${old("light.lamp")},${old("light.other")}]"
                        "/api/states/light.lamp" -> old("light.lamp")
                        else -> "{}"
                    },
                )
            }
        }
    }

    private fun old(id: String) = """{"entity_id":"$id","state":"off","attributes":{}}"""

    private fun shown(id: String) = StateRepository.states.value[id]?.state

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        HaEndpoint.init(app)
        HaEndpoint.invalidate()
        server.start()
        val manager = AppWidgetManager.getInstance(app)
        shadowOf(manager).setAllowedToBindAppWidgets(true)
        manager.bindAppWidgetIdIfAllowed(WIDGET, ComponentName(app, HassTilesWidgetReceiver::class.java))
        runBlocking {
            Settings.saveServer(app, ServerSettings(homeUrl = "http://127.0.0.1:${server.port}", token = "order-token"))
            WidgetConfigStore.save(app, WIDGET, WidgetConfig(items = IDS.map { WidgetItem(it) }))
        }
        StateRepository.upsertAll(IDS.map { EntityState(it, "unknown") })
    }

    @After
    fun tearDown() {
        server.close()
        HaEndpoint.invalidate()
        Reachability.reached()
        runBlocking {
            WidgetConfigStore.delete(app, intArrayOf(WIDGET))
            Settings.saveServer(app, ServerSettings(homeUrl = "", token = ""))
        }
        StateRepository.upsertAll(IDS.map { EntityState(it, "off") })
        StateRepository.loadedAll(emptySet(), setOf("sun.sun"))
        IDS.forEach { id -> StateRepository.change(id) { null } }
    }

    private fun refresh() = assertTrue(runBlocking { RefreshWorker.refresh(app) })

    @Test
    fun `a refresh keeps what changed while it was on its way, and brings the rest`() {
        onItsWay = { StateRepository.change("light.lamp") { it?.copy(state = "on") } }
        refresh()
        assertEquals(listOf("on", "off"), IDS.map(::shown))

        // The next one is newer than that change.
        onItsWay = {}
        refresh()
        assertEquals(listOf("off", "off"), IDS.map(::shown))
    }

    @Test
    fun `an entity removed while a refresh was on its way doesn't come back`() {
        onItsWay = { StateRepository.remove("light.lamp") }
        refresh()
        assertEquals(null, shown("light.lamp"))
        assertEquals(setOf("light.lamp"), StateRepository.missing.value)
    }

    @Test
    fun `fetching one entity keeps a change that came meanwhile`() {
        onItsWay = { StateRepository.change("light.lamp") { it?.copy(state = "on") } }
        runBlocking { HaCommands.refresh(app, "light.lamp") }
        assertEquals("on", shown("light.lamp"))
        onItsWay = {}
        runBlocking { HaCommands.refresh(app, "light.lamp") }
        assertEquals("off", shown("light.lamp"))
    }

    @Test
    fun `a refresh asked for during a call that failed still brings the real state`() {
        val older = StateRepository.loadStarts()
        StateRepository.change("light.lamp") { it?.copy(state = "off") }
        var during = 0L
        duringCall = { during = StateRepository.loadStarts() }
        runBlocking { HaCommands.call(app, "light.lamp", "light", "turn_on", optimistic = { it.copy(state = "on") }) }
        assertEquals("off", shown("light.lamp"))

        // What was put back isn't older than it was before the tap either.
        StateRepository.upsertLoaded(listOf(EntityState("light.lamp", "unknown")), older)
        assertEquals("off", shown("light.lamp"))
        StateRepository.upsertLoaded(listOf(EntityState("light.lamp", "on")), during)
        assertEquals("on", shown("light.lamp"))
    }

    private companion object {
        const val WIDGET = 4711
        val IDS = listOf("light.lamp", "light.other")
    }
}
