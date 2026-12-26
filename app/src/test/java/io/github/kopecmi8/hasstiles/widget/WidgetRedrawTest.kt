package io.github.kopecmi8.hasstiles.widget

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.data.ActionType
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ItemAction
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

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
    fun `an attribute the widget doesn't show, or a digit it rounds off, changes nothing`() {
        val hidden = state("light.kitchen", "off", "linkquality" to "87")
        assertEquals(looks(before), looks(WidgetStates(mapOf(power, hidden))))
        assertEquals(looks(before), looks(WidgetStates(mapOf(state("sensor.power", "120.4", "unit_of_measurement" to "W"), light))))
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
