package io.github.kopecmi8.hasstiles.widget

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.data.ActionType
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.GroupTile
import io.github.kopecmi8.hasstiles.data.ItemAction
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import java.util.concurrent.atomic.AtomicInteger

/** When a state change redraws the widgets, and how often. */
@RunWith(AndroidJUnit4::class)
class WidgetRedrawTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val config = WidgetConfig(items = listOf(WidgetItem("sensor.power"), WidgetItem("light.kitchen")))

    private fun state(id: String, state: String, vararg attributes: Pair<String, String>) =
        id to EntityState(id, state, JsonObject(attributes.associate { (k, v) -> k to JsonPrimitive(v) }), lastChanged = "1")

    private val power = state("sensor.power", "120.2", "unit_of_measurement" to "W")
    private val light = state("light.kitchen", "off")
    private val before = WidgetStates(mapOf(power, light))

    private fun looks(states: WidgetStates, config: WidgetConfig = this.config) = states.looks(app, config)

    @Test
    fun `a change the widget shows is seen`() {
        assertNotEquals(looks(before), looks(WidgetStates(mapOf(state("sensor.power", "125", "unit_of_measurement" to "W"), light))))
        assertNotEquals(looks(before), looks(WidgetStates(before.states, offline = true)))
        assertNotEquals(looks(WidgetStates(mapOf(light))), looks(WidgetStates(mapOf(light), missing = setOf("sensor.power"))))
    }

    @Test
    fun `bold text on the phone redraws the widgets`() = runBlocking {
        val bold = Configuration(app.resources.configuration).apply { fontWeightAdjustment = 300 }
        assertNotEquals(looks(before), before.looks(app.createConfigurationContext(bold), config))

        app.onConfigurationChanged(bold)
        val drawn = app.getSharedPreferences("widget_drawing", Context.MODE_PRIVATE)
        withTimeout(10_000) { while (drawn.getInt("bold_text", 0) != 300) delay(20) }
    }

    @Test
    fun `another font size on the phone redraws the widgets`() = runBlocking {
        val larger = Configuration(app.resources.configuration).apply { fontScale = 1.3f }
        assertNotEquals(looks(before), before.looks(app.createConfigurationContext(larger), config))

        // The app keeps what the widgets were last drawn with, once they are.
        app.onConfigurationChanged(larger)
        val drawn = app.getSharedPreferences("widget_drawing", Context.MODE_PRIVATE)
        withTimeout(10_000) { while (drawn.getFloat("font_scale", 0f) != 1.3f) delay(20) }

        // Changes in quick succession end with the last one, not with whichever was drawn slowest.
        val large = Configuration(larger).apply { fontScale = 1.1f }
        repeat(50) {
            app.onConfigurationChanged(large)
            app.onConfigurationChanged(larger)
            delay(20)
        }
        withTimeout(10_000) { while (drawn.getFloat("font_scale", 0f) != 1.3f) delay(20) }
        delay(100)
        assertEquals(1.3f, drawn.getFloat("font_scale", 0f))
    }

    @Test
    fun `an attribute the widget doesn't show, or a digit it rounds off, changes nothing`() {
        val hidden = state("light.kitchen", "off", "linkquality" to "87")
        assertEquals(looks(before), looks(WidgetStates(mapOf(power, hidden))))
        assertEquals(looks(before), looks(WidgetStates(mapOf(state("sensor.power", "120.4", "unit_of_measurement" to "W"), light))))
    }

    @Test
    fun `a widget no longer new counts`() {
        val new = config.copy(createdAt = 0)
        assertNotEquals(before.looks(app, new, time = 1), before.looks(app, new, time = 24 * 60 * 60 * 1000L))
    }

    @Test
    fun `a rejected token counts`() {
        assertNotEquals(before.looks(app, config), before.looks(app, config, tokenRejected = true))
    }

    @Test
    fun `an entity that isn't on this widget changes nothing`() {
        assertEquals(looks(before), looks(WidgetStates(before.states + state("sensor.other", "1"))))
    }

    @Test
    fun `an entity that a tap runs counts though it isn't shown`() {
        val item = WidgetItem("sensor.power", tapAction = ItemAction(ActionType.RUN_ENTITY, entity = "light.garage"))
        val config = WidgetConfig(items = listOf(item))
        val off = WidgetStates(before.states + state("light.garage", "off"))
        val on = WidgetStates(before.states + state("light.garage", "on"))
        // The tap says which state to show before Home Assistant answers.
        assertNotEquals(looks(off, config), looks(on, config))
    }

    @Test
    fun `a group's main entity and the one its icon runs count though they aren't members`() {
        val hall = WidgetItem.group("Hall", null, listOf("light.kitchen"))
        fun looks(id: String, state: String?, tile: GroupTile) = looks(
            WidgetStates(before.states + listOfNotNull(state?.let { state(id, it) }), missing = if (state == null) setOf(id) else emptySet()),
            WidgetConfig(items = listOf(hall.copy(groupTile = tile))),
        )
        val main = GroupTile().withMain("cover.garage")
        assertNotEquals(looks("cover.garage", "open", main), looks("cover.garage", "closed", main))
        assertNotEquals(looks("cover.garage", "open", main), looks("cover.garage", null, main))
        val icon = GroupTile().withIconEntity("light.garage")
        assertNotEquals(looks("light.garage", "on", icon), looks("light.garage", "off", icon))
    }

    @Test
    fun `a change of language counts`() {
        val english = looks(before)
        RuntimeEnvironment.setQualifiers("cs")
        assertNotEquals(english, looks(before))
    }

    @Test
    fun `a widget catches up with a change that came while it was being drawn, and tries again after a failure`() = runBlocking {
        WidgetConfigStore.save(app, ID, config)
        StateRepository.upsertAll(before.states.values)
        val updates = AtomicInteger()
        fun draw(states: WidgetStates) = WidgetUpdater.drawn(ID, states.looks(app, config))
        val updater = launch(Dispatchers.Default) {
            WidgetUpdater.redrawOnChanges(app, { setOf(ID) }) { updates.incrementAndGet(); draw(WidgetStates.current()) }
        }
        try {
            delay(300)
            // Nothing is known to be drawn yet: any change draws.
            StateRepository.upsert(light.second.copy(lastChanged = "2"))
            delay(SETTLED)
            assertEquals(1, updates.get())

            // The session took the light as on, and it was off again before that was drawn.
            draw(WidgetStates(mapOf(power, state("light.kitchen", "on"))))
            delay(SETTLED)
            assertEquals(2, updates.get())

            // Not again and again by itself, also when another widget is drawn.
            WidgetUpdater.failed(ID)
            WidgetUpdater.drawn(OTHER, "")
            delay(SETTLED)
            assertEquals(2, updates.get())
            StateRepository.upsert(light.second.copy(lastChanged = "3"))
            delay(SETTLED)
            assertEquals(3, updates.get())
        } finally {
            updater.cancel()
            WidgetUpdater.forget(ID)
            WidgetUpdater.forget(OTHER)
        }
    }

    private companion object {
        const val ID = 41
        const val OTHER = 42

        /** Longer than redraws are apart. */
        const val SETTLED = 1_500L
    }

    @Test
    fun `changes that never pause are still drawn, but not each of them, and the last one is`() = runBlocking {
        val states = MutableStateFlow(0)
        val drawn = mutableListOf<Int>()
        val updater = launch {
            WidgetUpdater.paced(states.drop(1).map { }, mergeMs = 20, intervalMs = 200) { drawn.add(states.value) }
        }
        delay(50)
        // Every 10 ms for a second: less than the time changes are merged over.
        repeat(100) { states.value++; delay(10) }
        val during = drawn.size
        delay(500)
        updater.cancel()

        assertTrue("$during redraws", during in 2..10)
        assertEquals(100, drawn.last())
    }

    @Test
    fun `the time a redraw takes counts into the wait after it`() = runBlocking {
        val states = MutableStateFlow(0)
        val seen = mutableListOf<Int>()
        val updater = launch {
            WidgetUpdater.paced(states.drop(1).map { }, mergeMs = 10, intervalMs = 1_000) { seen.add(states.value); delay(900); true }
        }
        delay(50)
        states.value = 1
        delay(300)
        states.value = 2
        // Waiting a whole second after the redraw would make it 1.9 s from the first change.
        delay(1_100)
        updater.cancel()

        assertEquals(listOf(1, 2), seen)
    }

    @Test
    fun `a change that isn't visible doesn't make the next one wait`() = runBlocking {
        val states = MutableStateFlow(0)
        val seen = mutableListOf<Int>()
        val updater = launch {
            WidgetUpdater.paced(states.drop(1).map { }, mergeMs = 10, intervalMs = 60_000) { seen.add(states.value); false }
        }
        delay(50)
        states.value = 1
        delay(300)
        states.value = 2
        delay(300)
        updater.cancel()

        assertEquals(listOf(1, 2), seen)
    }
}
