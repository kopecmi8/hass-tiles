package io.github.kopecmi8.hasstiles.ha

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.res.Configuration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.fakeha.home.Scenario
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import io.github.kopecmi8.hasstiles.ui.MainActivity
import io.github.kopecmi8.hasstiles.widget.HassTilesWidgetReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.util.Locale

/** The demo: the app's own code against the made-up home inside it. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp-xhdpi")
class DemoTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val id = ++lastId

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking { Settings.saveServer(app, NO_SERVER) }
        StateRepository.clear()
    }

    @After
    fun tearDown() = runBlocking {
        LiveStatusHolder.status.value = LiveStatus.OFF
        Settings.saveServer(app, NO_SERVER)
        StateRepository.clear()
    }

    private fun addWidget() = shadowOf(AppWidgetManager.getInstance(app)).addBoundWidget(
        id, AppWidgetProviderInfo().apply { provider = ComponentName(app, HassTilesWidgetReceiver::class.java) },
    )

    private fun items() = runBlocking { WidgetConfigStore.get(app, id).items }

    private fun state(entityId: String): EntityState? = StateRepository.states.value[entityId]

    private fun waitFor(entityId: String, met: (EntityState) -> Boolean) = runBlocking {
        withTimeout(10_000) { StateRepository.states.first { states -> states[entityId]?.let(met) == true } }
    }

    @Test
    fun `an empty widget shows the demo's home, with the states of all that is on it`() = runBlocking {
        addWidget()
        val server = Demo.start(app)

        assertTrue(server.isDemo && server.isConfigured)
        assertEquals(server, Settings.server(app))
        val shown = items().flatMap { it.entityIds }
        assertTrue(shown.isNotEmpty())
        assertEquals(emptyList<String>(), shown.filter { state(it) == null })
        assertEquals("°C", state("climate.living_room")?.temperatureUnit)
    }

    @Test
    fun `a widget added in the demo is filled once, and one emptied stays empty`() = runBlocking {
        Demo.start(app)
        addWidget()
        Demo.fillNew(app, listOf(id))
        assertTrue(items().isNotEmpty())

        WidgetConfigStore.save(app, id, WidgetConfig())
        Demo.fillNew(app, listOf(id))
        assertEquals(emptyList<WidgetItem>(), items())
    }

    @Test
    fun `without the demo a new widget stays empty`() = runBlocking {
        addWidget()
        Settings.saveServer(app, ServerSettings("http://ha.invalid:8123", token = "made-up-token"))
        Demo.fillNew(app, listOf(id))
        assertEquals(emptyList<WidgetItem>(), items())
    }

    @Test
    fun `live updates bring what a tap does, also what comes later`() {
        addWidget()
        val server = runBlocking { Demo.start(app) }
        val scope = CoroutineScope(Dispatchers.Default)
        val live = HaLiveConnection(scope)
        try {
            live.start(server, items().flatMap { it.entityIds }.toSet())
            runBlocking { withTimeout(10_000) { LiveStatusHolder.status.first { it == LiveStatus.CONNECTED } } }

            runBlocking { assertTrue(HaCommands.call(app, "light.kitchen", "light", "turn_off")) }
            waitFor("light.kitchen") { it.state == "off" }

            runBlocking { assertTrue(HaCommands.call(app, "cover.garage_door", "cover", "open_cover")) }
            waitFor("cover.garage_door") { it.state == "opening" }
            waitFor("cover.garage_door") { it.state == "open" }
        } finally {
            live.stop()
            scope.cancel()
        }
    }

    @Test
    fun `areas, histories and the alarm's code work as with Home Assistant`() = runBlocking {
        val server = Demo.start(app)
        val client = HaRestClient(server)

        assertEquals("Living room", HaRegistry.load(server)?.areas?.first { it.id == "living_room" }?.name)
        assertEquals(4, HaRegistry.vacuumAreas(server, "vacuum.robot")?.mapped?.size)
        assertEquals("sensor.robot_battery", HaRegistry.batteryEntities(server, "vacuum.robot")?.level)
        val now = Instant.now()
        assertTrue(HaHistory.states(server, "sensor.power_usage", now.minus(Duration.ofDays(1)), now).size > 10)
        assertTrue(HaHistory.statistics(server, "sensor.power_usage", now.minus(Duration.ofDays(7)), now).orEmpty().size > 100)
        assertTrue(HaHistory.changes(server, "binary_sensor.hall_motion", now.minus(Duration.ofDays(1)), now).size > 2)

        fun disarm(code: String) = buildJsonObject { put("entity_id", "alarm_control_panel.garage"); put("code", code) }
        val refused = runCatching { client.callService("alarm_control_panel", "alarm_disarm", disarm("1111")) }.exceptionOrNull()
        assertEquals(400, (refused as? HaException.Http)?.code)
        client.callService("alarm_control_panel", "alarm_disarm", disarm("1234"))
        assertEquals("disarmed", client.state("alarm_control_panel.garage")?.state)
    }

    @Test
    fun `the demo starts over each time`() = runBlocking {
        val client = HaRestClient(Demo.start(app))
        val kitchen = buildJsonObject { put("entity_id", JsonPrimitive("light.kitchen")) }
        client.callService("light", "turn_off", kitchen)
        assertEquals("off", client.state("light.kitchen")?.state)
        assertEquals("on", HaRestClient(Demo.start(app)).state("light.kitchen")?.state)
    }

    @Test
    fun `connecting a Home Assistant leaves nothing of the demo`() = runBlocking {
        addWidget()
        Demo.start(app)
        assertTrue(items().isNotEmpty())

        Demo.clearWidgets(app)
        Settings.saveServer(app, ServerSettings("http://ha.invalid:8123", token = "made-up-token"))
        Demo.end(app)
        assertEquals(emptyList<WidgetItem>(), items())
        assertEquals(emptyMap<String, EntityState>(), StateRepository.states.value)
    }

    @Test
    fun `a widget set up before the demo is left as it was`() = runBlocking {
        addWidget()
        val own = listOf(WidgetItem("light.my_own"))
        WidgetConfigStore.save(app, id, WidgetConfig(items = own))
        Demo.start(app)
        Demo.clearWidgets(app)
        assertEquals(own, items())
    }

    @Test
    fun `the demo isn't offered over addresses whose token can't be read`() {
        runBlocking { Settings.saveServer(app, ServerSettings("http://ha.invalid:8123", token = "")) }
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText(app.getString(R.string.sign_in)).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText(app.getString(R.string.demo_start)).assertDoesNotExist()
        }
    }

    @Test
    fun `a thermostat says what it does now`() = runBlocking {
        val client = HaRestClient(Demo.start(app))
        suspend fun action() = (client.state("climate.living_room")?.attributes?.get("hvac_action") as? JsonPrimitive)?.content
        suspend fun call(service: String, vararg data: Pair<String, JsonPrimitive>) = client.callService(
            "climate", service, JsonObject(mapOf("entity_id" to JsonPrimitive("climate.living_room"), *data)),
        )
        assertEquals("heating", action())
        call("set_temperature", "temperature" to JsonPrimitive(10))
        assertEquals("idle", action())
        call("set_hvac_mode", "hvac_mode" to JsonPrimitive("off"))
        assertEquals("off", action())
        call("set_temperature", "temperature" to JsonPrimitive(22), "hvac_mode" to JsonPrimitive("heat"))
        assertEquals("heating", action())
    }

    @Test
    fun `the first screen starts the demo and offers the way out of it`() {
        addWidget()
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText(app.getString(R.string.demo_start)).performScrollTo().performClick()
            compose.waitUntil(10_000) { runBlocking { Settings.server(app) }.isDemo && items().isNotEmpty() }
            compose.waitUntil(10_000) { runCatching { compose.onNodeWithText(app.getString(R.string.demo_running)).assertExists() }.isSuccess }

            compose.onNodeWithText(app.getString(R.string.demo_connect)).performScrollTo().performClick()
            compose.onNodeWithText(app.getString(R.string.sign_in)).performScrollTo().assertIsDisplayed()
            // Neither the demo's address, nor the demo again.
            compose.onNodeWithText(DemoHome.URL).assertDoesNotExist()
            compose.onNodeWithText(app.getString(R.string.demo_start)).assertDoesNotExist()

            it.onActivity { activity -> activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText(app.getString(R.string.demo_running)).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = "cs")
    fun `the home is all in Czech`() {
        val home = DemoHome.scenario(app)
        assertEquals("Obývák", home.areas.first { it.id == "living_room" }.name)
        val czech = home.names()
        val english = DemoHome.scenario(app.createConfigurationContext(Configuration().apply { setLocale(Locale.ENGLISH) })).names()
        // The same in both languages.
        assertEquals(listOf("Alarm", "CO₂"), english.zip(czech).filter { (en, cs) -> en == cs }.map { it.first }.distinct().sorted())
    }

    private fun Scenario.names(): List<String> =
        areas.map { it.name } + devices.map { it.name } +
            entities.flatMap { e -> listOfNotNull(e.attributes["friendly_name"], e.attributes["media_title"]).map { (it as JsonPrimitive).content } }

    private companion object {
        val NO_SERVER = ServerSettings(homeUrl = "", token = "")

        /** Each test has its own: Glance keeps a widget's layouts in a store that doesn't outlive a test. */
        var lastId = 300
    }
}
