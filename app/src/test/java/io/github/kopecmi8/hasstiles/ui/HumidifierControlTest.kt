package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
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

/** A humidifier's sheet: its target humidity and modes, and what they send. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class HumidifierControlTest {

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
        controller?.pause()?.stop()?.destroy()
        Triggers.send = realSend
        StateRepository.remove(HUMIDIFIER)
    }

    @Test
    fun `its own modes are offered in words, and a tap sets one`() {
        open("""{"humidity":50,"mode":"auto","available_modes":["auto","sleep","super_dry"]}""")
        compose.onNodeWithText(string(R.string.state_auto)).assertIsSelected()
        compose.onNodeWithText("Super dry").assertIsNotSelected()
        compose.onNodeWithText(string(R.string.humidifier_mode_sleep)).performScrollTo().performClick()
        await { sent.isNotEmpty() }
        assertEquals(call("set_mode", buildJsonObject { put("mode", "sleep") }), sent.single())
    }

    @Test
    fun `the buttons move the target by its step, as one call in whole percents`() {
        open("""{"humidity":50,"current_humidity":42.4,"target_humidity_step":5,"max_humidity":58}""")
        compose.onNodeWithText("42.4 %").assertExists()
        val plus = compose.onNodeWithContentDescription(string(R.string.control_raise))
        repeat(3) { plus.performClick() }
        // Not over what the device can do.
        compose.onNodeWithContentDescription(string(R.string.control_target_humidity)).assert(hasStateDescription("58 %"))
        await { sent.isNotEmpty() }
        assertEquals(call("set_humidity", buildJsonObject { put("humidity", 58) }), sent.single())
    }

    @Test
    fun `dragging the dial there and back ends where the finger does`() {
        open("""{"humidity":55,"min_humidity":30,"max_humidity":80}""")
        val dial = compose.onNodeWithContentDescription(string(R.string.control_target_humidity))
        dial.performTouchInput {
            val ring = 17.dp.toPx()
            down(Offset(centerX, ring))
            moveTo(Offset(width - ring, centerY))
        }
        dial.assert(!hasStateDescription("55 %"))
        dial.performTouchInput {
            moveTo(Offset(centerX, 17.dp.toPx()))
            up()
        }
        dial.assert(hasStateDescription("55 %"))
        await { sent.isNotEmpty() }
        assertEquals(call("set_humidity", buildJsonObject { put("humidity", 55) }), sent.single())
    }

    @Test
    fun `a dial that goes away under the finger sends nothing`() {
        open("""{"humidity":55,"min_humidity":30,"max_humidity":80}""")
        compose.onNodeWithContentDescription(string(R.string.control_target_humidity)).performTouchInput {
            val ring = 17.dp.toPx()
            down(Offset(centerX, ring))
            moveTo(Offset(width - ring, centerY))
        }
        controller?.pause()?.stop()?.destroy()
        controller = null
        assertEquals(emptyList<Trigger>(), sent.toList())
    }

    @Test
    fun `one without a target or modes has neither`() {
        open("{}")
        compose.onNodeWithContentDescription(string(R.string.control_raise)).assertDoesNotExist()
        compose.onNodeWithContentDescription(string(R.string.control_target_humidity)).assert(hasStateDescription(string(R.string.state_on)))
    }

    private fun call(service: String, data: JsonObject) = Trigger("Bedroom", listOf(HUMIDIFIER), "humidifier", service, data)

    private fun open(attributes: String) {
        val all = JsonObject(Json.parseToJsonElement(attributes).jsonObject + buildJsonObject { put("friendly_name", "Bedroom") })
        StateRepository.upsertAll(listOf(EntityState(HUMIDIFIER, "on", all)))
        controller = Robolectric.buildActivity(EntityControlActivity::class.java, EntityControlActivity.intent(app, WidgetItem(HUMIDIFIER))).setup()
        await { exists(hasText("Bedroom")) }
    }

    private fun string(id: Int) = app.getString(id)

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun await(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 5_000) {
        compose.waitForIdle()
        condition()
    }

    private companion object {
        const val HUMIDIFIER = "humidifier.bedroom"
    }
}
