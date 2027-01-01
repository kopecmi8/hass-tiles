package io.github.kopecmi8.hasstiles.ui

import android.app.Activity
import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ConfirmMode
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.MemberSettings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.TapMode
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import io.github.kopecmi8.hasstiles.widget.HassTilesWidgetReceiver
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.util.Collections

/**
 * Asking before triggering, as the user sees it: the screen a widget tap opens, the entity's sheet
 * and the group's sheet. What would be sent to Home Assistant is caught instead ([Triggers.send]).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class ConfirmTriggerTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<out Activity>? = null
    private val sent: MutableList<Trigger> = Collections.synchronizedList(mutableListOf())
    private val realSend = Triggers.send

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        Triggers.send = { _, trigger, _, onDone -> sent += trigger; runBlocking { onDone(true) } }
        StateRepository.upsertAll(listOf(GARAGE_STATE, BELL_STATE, CHIME_STATE))
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        Triggers.send = realSend
    }

    // --- A widget tap ---

    @Test
    fun `a widget tap set to ask asks, and cancelling sends nothing`() {
        val activity = launch(ConfirmTriggerActivity::class.java, OPEN_GARAGE.confirmIntent(app))
        dialogShown("Garage")

        compose.onNodeWithText(string(R.string.cancel)).performClick()

        await { activity.isFinishing }
        assertEquals(emptyList<Trigger>(), sent.toList())
    }

    @Test
    fun `a widget tap set to ask sends the call once confirmed`() {
        val activity = launch(ConfirmTriggerActivity::class.java, OPEN_GARAGE.confirmIntent(app))
        dialogShown("Garage")

        compose.onNodeWithText(string(R.string.confirm_trigger_ok)).performClick()

        await { activity.isFinishing }
        assertEquals(listOf(OPEN_GARAGE), sent.toList())
    }

    @Test
    fun `a quick second tap on Confirm sends the call only once`() {
        val activity = launch(ConfirmTriggerActivity::class.java, OPEN_GARAGE.confirmIntent(app))
        dialogShown("Garage")

        // A garage door's toggle sent twice would open it and close it again.
        compose.onNodeWithText(string(R.string.confirm_trigger_ok)).performClick()
        compose.onNodeWithText(string(R.string.confirm_trigger_ok)).performClick()

        await { activity.isFinishing }
        assertEquals(listOf(OPEN_GARAGE), sent.toList())
    }

    @Test
    fun `the same entity asking on one widget and not on another gets sheet intents of its own`() {
        // Android keeps one PendingIntent per intent that filterEquals (by URI, not extras), with
        // the extras of the widget drawn last; the asking widget's sheet must still ask.
        val asks = EntityControlActivity.intent(app, WidgetItem(GARAGE, confirm = ConfirmMode.DIALOG))
        val doesNot = EntityControlActivity.intent(app, WidgetItem(GARAGE))
        assertTrue(!asks.filterEquals(doesNot))
    }

    @Test
    fun `the widget's tap carries the whole call to the screen that asks`() {
        val call = Trigger(
            "Hall", listOf("switch.a", "switch.b"), "switch", "turn_on",
            data = JsonObject(mapOf("x" to JsonPrimitive(1))), optimisticState = "on",
        )
        assertEquals(call, Trigger.from(call.confirmIntent(app)))
        // Two calls the widget shows at once get intents of their own.
        assertTrue(call.confirmIntent(app).data != OPEN_GARAGE.confirmIntent(app).data)
        assertEquals(null, Trigger.from(Intent(app, ConfirmTriggerActivity::class.java)))
    }

    // --- The entity's sheet ---

    @Test
    fun `the sheet's buttons ask when the entity is set so, but stopping doesn't`() {
        launch(EntityControlActivity::class.java, EntityControlActivity.intent(app, WidgetItem(GARAGE, confirm = ConfirmMode.DIALOG)))
        await { exists(hasText(string(R.string.control_open))) }

        compose.onNodeWithText(string(R.string.control_open)).performClick()
        dialogShown("Garage")
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        await { !exists(hasText(title("Garage"))) }
        assertEquals(emptyList<Trigger>(), sent.toList())

        compose.onNodeWithText(string(R.string.control_open)).performClick()
        dialogShown("Garage")
        compose.onNodeWithText(string(R.string.confirm_trigger_ok)).performClick()
        await { sent.size == 1 }
        assertEquals(Trigger("Garage", listOf(GARAGE), "cover", "open_cover"), sent.single())

        compose.onNodeWithText(string(R.string.control_stop)).performClick()
        await { sent.size == 2 }
        assertEquals("stop_cover", sent.last().service)
        compose.onNodeWithText(title("Garage")).assertDoesNotExist()
    }

    @Test
    fun `the sheet of an entity not set to ask sends at once`() {
        launch(EntityControlActivity::class.java, EntityControlActivity.intent(app, WidgetItem(GARAGE)))
        await { exists(hasText(string(R.string.control_open))) }

        compose.onNodeWithText(string(R.string.control_open)).performClick()

        await { sent.size == 1 }
        compose.onNodeWithText(title("Garage")).assertDoesNotExist()
    }

    // --- The group's sheet ---

    @Test
    fun `a group's member set to ask asks in the group's sheet, the others don't`() {
        val group = WidgetItem.group("Hall", null, emptyList()).withMembers(
            listOf(BELL, CHIME),
            mapOf(
                BELL to MemberSettings(tap = TapMode.QUICK, confirm = ConfirmMode.DIALOG),
                CHIME to MemberSettings(tap = TapMode.QUICK),
            ),
        )
        placeWidget(WidgetConfig(items = listOf(group)))
        launch(GroupControlActivity::class.java, GroupControlActivity.intent(app, group))
        await { exists(hasText("Bell")) }

        compose.onNodeWithText("Bell").performClick()
        dialogShown("Bell")
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        await { !exists(hasText(title("Bell"))) }
        assertEquals(emptyList<Trigger>(), sent.toList())

        compose.onNodeWithText("Bell").performClick()
        dialogShown("Bell")
        compose.onNodeWithText(string(R.string.confirm_trigger_ok)).performClick()
        await { sent.size == 1 }
        assertEquals(Trigger("Bell", listOf(BELL), "input_button", "press"), sent.single())

        compose.onNodeWithText("Chime").performClick()
        await { sent.size == 2 }
        assertEquals(CHIME, sent.last().entityIds.single())
    }

    @Test
    fun `a member's press button asks too, and is ready again after Cancel`() {
        val group = WidgetItem.group("Hall", null, emptyList())
            .withMembers(listOf(BELL), mapOf(BELL to MemberSettings(confirm = ConfirmMode.DIALOG)))
        placeWidget(WidgetConfig(items = listOf(group)))
        launch(GroupControlActivity::class.java, GroupControlActivity.intent(app, group))
        val press = compose.onNodeWithContentDescription(app.getString(R.string.row_action_entity, app.getString(R.string.control_press), "Bell"))
        await { exists(hasContentDescription(app.getString(R.string.row_action_entity, app.getString(R.string.control_press), "Bell"))) }

        press.performClick()
        dialogShown("Bell")
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        await { !exists(hasText(title("Bell"))) }
        press.assertIsEnabled()
        assertEquals(emptyList<Trigger>(), sent.toList())

        press.performClick()
        dialogShown("Bell")
        compose.onNodeWithText(string(R.string.confirm_trigger_ok)).performClick()
        await { sent.size == 1 }
        assertEquals(Trigger("Bell", listOf(BELL), "input_button", "press"), sent.single())
    }

    // --- Helpers ---

    private fun <T : Activity> launch(type: Class<T>, intent: Intent): T {
        val c = Robolectric.buildActivity(type, intent).setup()
        controller = c
        return c.get()
    }

    /** Puts a widget with [config] on the home screen, so a group's sheet finds its saved settings. */
    private fun placeWidget(config: WidgetConfig) {
        val manager = AppWidgetManager.getInstance(app)
        shadowOf(manager).setAllowedToBindAppWidgets(true)
        manager.bindAppWidgetIdIfAllowed(W1, ComponentName(app, HassTilesWidgetReceiver::class.java))
        runBlocking { WidgetConfigStore.save(app, W1, config) }
        assertEquals(setOf(W1), WidgetConfigStore.placedWidgetIds(app))
    }

    private fun string(id: Int) = app.getString(id)

    private fun title(name: String) = app.getString(R.string.confirm_trigger_title, name)

    private fun dialogShown(name: String) = await { exists(hasText(title(name))) }

    private fun await(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 5_000) {
        compose.waitForIdle()
        condition()
    }

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private companion object {
        const val W1 = 201
        const val GARAGE = "cover.garage"
        const val BELL = "input_button.bell"
        const val CHIME = "input_button.chime"

        // A button's state is when it was last pressed; "unknown" would leave it no quick action.
        const val PRESSED = "2026-12-20T10:00:00+00:00"

        // A garage door that opens, closes and stops (supported features 1 + 2 + 8).
        val GARAGE_STATE = EntityState(
            GARAGE, "closed",
            JsonObject(mapOf("friendly_name" to JsonPrimitive("Garage"), "supported_features" to JsonPrimitive(11), "device_class" to JsonPrimitive("garage"))),
        )
        val BELL_STATE = EntityState(BELL, PRESSED, JsonObject(mapOf("friendly_name" to JsonPrimitive("Bell"))))
        val CHIME_STATE = EntityState(CHIME, PRESSED, JsonObject(mapOf("friendly_name" to JsonPrimitive("Chime"))))

        val OPEN_GARAGE = Trigger("Garage", listOf(GARAGE), "cover", "toggle")
    }
}
