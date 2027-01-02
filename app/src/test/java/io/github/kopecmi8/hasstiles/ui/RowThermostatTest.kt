package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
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
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** A thermostat's row in a group's sheet: what − and + send, and the temperature they show meanwhile. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class RowThermostatTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<GroupControlActivity>? = null
    private val sent = CopyOnWriteArrayList<Trigger>()
    private val realSend = Triggers.send

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        Triggers.send = { _, trigger, _, onDone -> sent += trigger; runBlocking { onDone(true) } }
    }

    @After
    fun tearDown() {
        close()
        Triggers.send = realSend
        StateRepository.remove(THERMOSTAT)
    }

    @Test
    fun `quick taps are sent as one temperature`() {
        open(target = 21.5)
        compose.onAllNodesWithText("21.5", substring = true).assertCountEquals(0)
        compose.mainClock.autoAdvance = false
        repeat(2) { tap(R.string.control_raise) }
        tap(R.string.control_lower)
        picked("22.0")
        assertEquals(emptyList<Trigger>(), sent.toList())
        compose.mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
        assertEquals(listOf(set(22.0)), sent.toList())
    }

    @Test
    fun `the answer to one tap doesn't undo the next one`() {
        open(target = 21.0)
        compose.mainClock.autoAdvance = false
        tap(R.string.control_raise)
        compose.mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
        tap(R.string.control_raise)
        show(target = 21.5)
        draw()
        picked("22.0")
        compose.mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
        assertEquals(listOf(set(21.5), set(22.0)), sent.toList())
    }

    @Test
    fun `a late answer to one temperature doesn't undo the next one that was sent`() {
        open(target = 21.0)
        compose.mainClock.autoAdvance = false
        repeat(2) {
            tap(R.string.control_raise)
            compose.mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
        }
        assertEquals(listOf(set(21.5), set(22.0)), sent.toList())
        show(target = 21.5)
        draw()
        picked("22.0")
    }

    @Test
    fun `one that didn't go through doesn't show as the target`() {
        Triggers.send = { _, trigger, _, onDone -> sent += trigger; runBlocking { onDone(false) } }
        open(target = 21.0)
        compose.mainClock.autoAdvance = false
        tap(R.string.control_raise)
        compose.mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
        draw()
        picked("21.0")
        tap(R.string.control_raise)
        picked("21.5")
    }

    @Test
    fun `turned off right after a tap, it is left alone`() {
        open(target = 21.0)
        compose.mainClock.autoAdvance = false
        tap(R.string.control_raise)
        show(target = 21.0, state = "off")
        draw()
        noSteps()
        compose.mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
        close()
        assertEquals(emptyList<Trigger>(), sent.toList())
    }

    @Test
    fun `closing the sheet right after a tap still sends it`() {
        open(target = 21.0)
        compose.mainClock.autoAdvance = false
        tap(R.string.control_raise)
        assertEquals(emptyList<Trigger>(), sent.toList())
        close()
        assertEquals(listOf(set(21.5)), sent.toList())
    }

    @Test
    fun `it doesn't go over what the thermostat can do`() {
        open(target = 30.0)
        button(R.string.control_raise).assertIsNotEnabled()
        button(R.string.control_raise).performClick()
        compose.waitForIdle()
        assertEquals(emptyList<Trigger>(), sent.toList())
    }

    @Test
    fun `the temperature shows while it is being set, then the state again`() {
        open(target = 21.0)
        compose.mainClock.autoAdvance = false
        tap(R.string.control_raise)
        compose.mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
        show(target = 21.5) // confirmed at once: still readable for a moment
        draw()
        picked("21.5")
        compose.mainClock.advanceTimeBy(PICKED_MILLIS)
        draw()
        compose.onAllNodesWithText("21.5", substring = true).assertCountEquals(0)
    }

    @Test
    fun `one that is off, or has no single temperature, has nothing in its row`() {
        open(target = 21.0, state = "off")
        noSteps()
        show(target = null, state = "heat_cool")
        compose.waitForIdle()
        noSteps()
        show(target = 21.0)
        compose.waitForIdle()
        button(R.string.control_raise).assertExists()
    }

    private fun picked(temperature: String) = compose.onNodeWithText("Target $temperature", substring = true).assertExists()

    private fun noSteps() = compose.onAllNodesWithContentDescription(label(R.string.control_raise)).assertCountEquals(0)

    private fun label(action: Int) = app.getString(R.string.row_action_entity, app.getString(action), "Heating")

    private fun button(action: Int) = compose.onNodeWithContentDescription(label(action))

    private fun tap(action: Int) {
        button(action).performClick()
        draw()
    }

    /** What changed is drawn, with the clock stopped. */
    private fun draw() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(50)
        compose.waitForIdle()
    }

    private fun set(temperature: Double) =
        Trigger("Heating", listOf(THERMOSTAT), "climate", "set_temperature", buildJsonObject { put("temperature", temperature) })

    private fun show(target: Double?, state: String = "heat") = StateRepository.upsertAll(
        listOf(
            EntityState(
                THERMOSTAT, state,
                buildJsonObject {
                    put("friendly_name", "Heating")
                    put("temperature", target)
                    put("max_temp", 30)
                },
            )
        )
    )

    private fun open(target: Double?, state: String = "heat") {
        show(target, state)
        val group = WidgetItem.group("Living room", null, listOf(THERMOSTAT))
        controller = Robolectric.buildActivity(GroupControlActivity::class.java, GroupControlActivity.intent(app, group)).setup()
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.waitForIdle()
            compose.onAllNodesWithText("Heating").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun close() {
        controller?.pause()?.stop()?.destroy()
        controller = null
    }

    private companion object {
        const val THERMOSTAT = "climate.heating"
    }
}
