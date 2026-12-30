package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.GroupTile
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.MemberSettings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import io.github.kopecmi8.hasstiles.widget.GroupPresenter
import io.github.kopecmi8.hasstiles.widget.HassTilesWidgetReceiver
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The chips at the top of a group's sheet: what they show, and what tapping one does. The group is
 * saved on a placed widget; triggers are caught before they would reach Home Assistant.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GroupChipsTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<GroupControlActivity>? = null
    private val sent = CopyOnWriteArrayList<Trigger>()
    private val realSend = Triggers.send
    private val states = listOf(
        state("light.lamp", "on", "Lamp"),
        state("sensor.t", "21.4", "Living temperature", "device_class" to "temperature", "unit_of_measurement" to "°C"),
        state("sensor.co2", "640", "Air quality", "device_class" to "carbon_dioxide", "unit_of_measurement" to "ppm"),
        state("scene.film", "2026-12-20T10:00:00+00:00", "Film  night"),
        state("button.gate", "unknown", "Gate"),
        state("input_text.note", "", "Note"),
        state("sensor.outside", "-3", "Outside", "device_class" to "temperature", "unit_of_measurement" to "°C"),
    )

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        Triggers.send = { _, trigger, _, onDone -> sent += trigger; runBlocking { onDone(true) } }
        StateRepository.upsertAll(states)
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        Triggers.send = realSend
        states.forEach { StateRepository.remove(it.entityId) }
    }

    @Test
    fun `chips show readings and names, and have no row`() {
        open(chips("sensor.co2", "scene.film"))

        compose.onNodeWithContentDescription("Air quality: 640 ppm").assertExists()
        // Its name has two spaces in Home Assistant; the state is read out, not the name twice.
        compose.onNodeWithContentDescription("Film night: ", substring = true).assertExists()
        compose.onAllNodesWithContentDescription("Film night: Film night").assertCountEquals(0)
        // The temperature the tile shows by itself is no chip, just a row.
        compose.onAllNodesWithContentDescription("Living temperature: 21.4 °C").assertCountEquals(0)
        compose.onNodeWithText("Living temperature").assertExists()
        compose.onAllNodesWithText("Air quality").assertCountEquals(0)
        compose.onAllNodesWithText("Film night").assertCountEquals(0)
    }

    @Test
    fun `tapping a sensor's chip opens its details, a scene's runs it`() {
        open(chips("sensor.co2", "scene.film"))

        compose.onNodeWithContentDescription("Film night", substring = true).performClick()
        await { sent.size == 1 }
        assertEquals(listOf("scene.film"), sent.single().entityIds)

        compose.onNodeWithContentDescription("Air quality: 640 ppm").performClick()
        await { exists(hasContentDescription(app.getString(R.string.back))) }
        assertEquals(1, sent.size)
    }

    @Test
    fun `a temperature chip stays in the sheet with the temperature turned off for the tile`() {
        open(chips("sensor.t"), GroupTile(temperature = GroupTile.HIDDEN, humidity = GroupTile.HIDDEN))

        compose.onNodeWithContentDescription("Living temperature: 21.4 °C").assertExists()
        compose.onAllNodesWithText("Living temperature").assertCountEquals(0)
    }

    @Test
    fun `a double tap on a button's chip presses once, and shows that it went through`() {
        val finish = CopyOnWriteArrayList<suspend (Boolean) -> Unit>()
        Triggers.send = { _, trigger, _, onDone -> sent += trigger; finish += onDone }
        open(chips("button.gate"))
        val chip = compose.onNodeWithContentDescription("Gate: ", substring = true)

        chip.performClick()
        chip.performClick()
        assertEquals(listOf("button.gate"), sent.single().entityIds)

        compose.mainClock.autoAdvance = false
        runBlocking { finish.single()(true) }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        chip.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, app.getString(R.string.state_pressed)))
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun `a chip has the name the user gave it in front of its reading, read out once`() {
        open(mapOf("sensor.co2" to MemberSettings(name = "CO2", style = ItemStyle.CHIP)) + chips("sensor.t"))

        compose.onNodeWithContentDescription("CO2: 640 ppm").assertExists()
        // Home Assistant's name, also without the group's in it, is not in front.
        compose.onNodeWithContentDescription("Living temperature: 21.4 °C").assertExists()
        val p = EntityPresenter.present(app, WidgetItem("sensor.co2", name = "CO2"), states.first { it.entityId == "sensor.co2" })
        assertEquals("CO2 · 640 ppm", groupChipText(p, WidgetItem("sensor.co2"), "640 ppm", missing = false, ownName = "CO2"))
        assertEquals("640 ppm", groupChipText(p, WidgetItem("sensor.co2"), "640 ppm", missing = false))
        // A lock without its icon says its state, after the name it goes by here.
        val lock = WidgetItem("lock.door", icon = WidgetItem.NO_ICON, style = ItemStyle.CHIP)
        val door = EntityPresenter.present(app, lock, state("lock.door", "locked", "Door"))
        assertEquals("Door · Locked", groupChipText(door, lock, reading = null, missing = false))
    }

    @Test
    fun `a chip with nothing to read says what it is`() {
        open(chips("input_text.note"))
        compose.onNodeWithContentDescription("Note").assertExists()

        val note = WidgetItem("input_text.note", style = ItemStyle.CHIP)
        val p = EntityPresenter.present(app, note, states.first { it.entityId == "input_text.note" })
        assertEquals("Note", groupChipText(p, note, GroupPresenter.chipReading(app, states.first { it.entityId == "input_text.note" }, null), missing = false))
    }

    @Test
    fun `the header has the main entity's state and opens it`() {
        open(emptyMap(), GroupTile().withMain("sensor.outside"))

        compose.onNodeWithText("-3 °C").performClick()

        await { exists(hasContentDescription(app.getString(R.string.back))) }
        compose.onNodeWithText("Outside").assertExists()
        assertEquals(0, sent.size)
    }

    private fun chips(vararg ids: String) = ids.associateWith { MemberSettings(style = ItemStyle.CHIP) }

    private fun open(settings: Map<String, MemberSettings>, tile: GroupTile? = null) {
        val group = WidgetItem.group("Living room", null, emptyList())
            .withMembers(listOf("light.lamp", "sensor.t", "sensor.co2", "scene.film", "button.gate", "input_text.note"), settings).copy(groupTile = tile)
        val manager = AppWidgetManager.getInstance(app)
        shadowOf(manager).setAllowedToBindAppWidgets(true)
        manager.bindAppWidgetIdIfAllowed(W1, ComponentName(app, HassTilesWidgetReceiver::class.java))
        runBlocking { WidgetConfigStore.save(app, W1, WidgetConfig(items = listOf(group))) }
        controller = Robolectric.buildActivity(GroupControlActivity::class.java, GroupControlActivity.intent(app, group)).setup()
        await { compose.onAllNodesWithText("Lamp").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun state(entityId: String, state: String, name: String, vararg attributes: Pair<String, String>) =
        EntityState(entityId, state, buildJsonObject { (attributes.toList() + ("friendly_name" to name)).forEach { (k, v) -> put(k, JsonPrimitive(v)) } })

    private fun await(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 5_000) {
        compose.waitForIdle()
        condition()
    }

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private companion object {
        const val W1 = 302
    }
}
