package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.Answer
import io.github.kopecmi8.hasstiles.ha.HaRegistry
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** An alarm's sheet: which modes it offers, when it asks for the code and what it sends. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class AlarmControlTest {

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
        StateRepository.remove(ALARM)
    }

    @Test
    fun `only the alarm's own modes are offered, the current one selected`() {
        open(alarm("armed_away", features = 3))
        compose.onNodeWithText(string(R.string.alarm_mode_away)).assertIsSelected()
        compose.onNodeWithText(string(R.string.alarm_mode_home)).assertExists()
        compose.onNodeWithText(string(R.string.state_disarmed)).assertExists()
        listOf(R.string.alarm_mode_night, R.string.alarm_mode_vacation, R.string.alarm_mode_custom)
            .forEach { compose.onNodeWithText(string(it)).assertDoesNotExist() }

        // The mode it is in already sends nothing.
        compose.onNodeWithText(string(R.string.alarm_mode_away)).performClick()
        compose.waitForIdle()
        assertEquals(emptyList<Trigger>(), sent)
    }

    @Test
    fun `an alarm without a code is armed at once`() {
        open(alarm("disarmed"))
        compose.onNodeWithText(string(R.string.alarm_mode_home)).performClick()
        await { sent.isNotEmpty() }
        assertEquals(Trigger("House", listOf(ALARM), "alarm_control_panel", "alarm_arm_home"), sent.single())
    }

    @Test
    fun `disarming asks for the code on a keypad and sends it as typed`() {
        open(alarm("armed_away", codeFormat = "number"))
        compose.onNodeWithText(string(R.string.state_disarmed)).performClick()
        await { exists(hasSetTextAction()) }
        val submit = compose.onNodeWithContentDescription(string(R.string.control_disarm))
        submit.assertIsNotEnabled()

        // A slip, cleared, then the code; the zero in front stays.
        press("9")
        compose.onNodeWithContentDescription(string(R.string.alarm_code_clear)).performClick()
        submit.assertIsNotEnabled()
        press("0123")
        assertEquals(emptyList<Trigger>(), sent)
        submit.performClick()
        await { sent.isNotEmpty() }
        assertEquals("alarm_disarm", sent.single().service)
        assertEquals(JsonObject(mapOf("code" to JsonPrimitive("0123"))), sent.single().data)
    }

    @Test
    fun `digits typed over a selected code replace it, not one another`() {
        askForCode()
        press("999")
        compose.onNode(hasSetTextAction()).performTextInputSelection(TextRange(0, 3))
        press("0123")
        compose.onNodeWithContentDescription(string(R.string.control_disarm)).performClick()
        await { sent.isNotEmpty() }
        assertEquals(JsonObject(mapOf("code" to JsonPrimitive("0123"))), sent.single().data)
    }

    @Test
    @Config(qualifiers = "w320dp-h411dp")
    fun `in a small window the keys keep their size`() {
        askForCode()
        listOf(R.string.alarm_code_clear, R.string.control_disarm).forEach {
            compose.onNodeWithContentDescription(string(it)).performScrollTo().assertIsDisplayed().assertWidthIsAtLeast(44.dp)
        }
    }

    @Test
    @Config(qualifiers = "w914dp-h411dp")
    fun `the whole keypad fits a phone on its side`() {
        askForCode()
        "0123456789".forEach { compose.onNode(hasText(it.toString()) and hasClickAction()).assertIsDisplayed() }
        compose.onNodeWithContentDescription(string(R.string.control_disarm)).assertIsDisplayed()
    }

    @Test
    fun `a code that isn't a number is typed on the phone's keyboard`() {
        open(alarm("armed_away", codeFormat = "text"))
        compose.onNodeWithText(string(R.string.state_disarmed)).performClick()
        await { exists(hasSetTextAction()) }
        compose.onNodeWithContentDescription(string(R.string.alarm_code_clear)).assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextInput("a1b")
        compose.onNode(hasText(string(R.string.control_disarm)) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        await { sent.isNotEmpty() }
        assertEquals(JsonObject(mapOf("code" to JsonPrimitive("a1b"))), sent.single().data)
    }

    @Test
    fun `cancelling the code sends nothing and the mode can be picked again`() {
        open(alarm("armed_away", codeFormat = "text"))
        repeat(2) {
            compose.onNodeWithText(string(R.string.state_disarmed)).performClick()
            await { exists(hasSetTextAction()) }
            compose.onNodeWithText(string(R.string.cancel)).performClick()
            await { !exists(hasSetTextAction()) }
        }
        assertEquals(emptyList<Trigger>(), sent)
    }

    @Test
    fun `arming by mistake can be taken back before Home Assistant answers`() {
        Triggers.send = { _, trigger, _, _ -> sent += trigger }
        open(alarm("disarmed"))
        compose.onNodeWithText(string(R.string.alarm_mode_away)).performClick()
        compose.onNode(hasText(string(R.string.state_disarmed)) and hasClickAction()).performClick()
        await { sent.size == 2 }
        assertEquals(listOf("alarm_arm_away", "alarm_disarm"), sent.map { it.service })
    }

    @Test
    fun `an alarm that hasn't reported the new mode yet can be disarmed`() {
        open(alarm("disarmed"))
        compose.onNodeWithText(string(R.string.alarm_mode_away)).performClick()
        await { sent.size == 1 }
        compose.onNode(hasText(string(R.string.state_disarmed)) and hasClickAction()).performClick()
        await { sent.size == 2 }
        assertEquals("alarm_disarm", sent.last().service)
    }

    @Test
    fun `closing the sheet while the default code is looked up still sends the call`() {
        // Takes the connection and never answers, like a phone with hardly any signal.
        ServerSocket(0).use { silent ->
            runBlocking { Settings.saveServer(app, ServerSettings("http://127.0.0.1:${silent.localPort}", "", "made-up-token")) }
            open(alarm("disarmed", codeFormat = "number", armRequired = true))
            compose.onNodeWithText(string(R.string.alarm_mode_away)).performClick()
            compose.waitForIdle()
            controller?.pause()?.stop()?.destroy()
            controller = null
            val until = System.currentTimeMillis() + 5_000
            while (sent.isEmpty() && System.currentTimeMillis() < until) Thread.sleep(20)
            assertEquals("alarm_arm_away", sent.single().service)
        }
    }

    @Test
    fun `while arming or going off there is only disarming`() {
        for (state in listOf("arming", "pending", "triggered")) {
            sent.clear()
            open(alarm(state))
            await { exists(hasText(string(R.string.control_disarm))) }
            compose.onNodeWithText(string(R.string.alarm_mode_home)).assertDoesNotExist()
            compose.onNodeWithText(string(R.string.control_disarm)).performClick()
            await { sent.isNotEmpty() }
            assertEquals("alarm_disarm", sent.single().service)
        }
    }

    @Test
    fun `the code is wanted for disarming, and for arming only if the alarm says so`() {
        assertFalse(alarmNeedsCode(alarm("disarmed", armRequired = true), AlarmMode.AWAY))
        assertFalse(alarmNeedsCode(alarm("disarmed", codeFormat = "number"), AlarmMode.AWAY))
        assertTrue(alarmNeedsCode(alarm("disarmed", codeFormat = "number", armRequired = true), AlarmMode.AWAY))
        assertTrue(alarmNeedsCode(alarm("armed_away", codeFormat = "number"), AlarmMode.DISARMED))
    }

    @Test
    fun `a default code is told from the registry entry`() {
        fun entry(code: String?) = Answer(buildJsonObject { putJsonObject("options") { putJsonObject("alarm_control_panel") { put("default_code", code) } } })
        assertEquals(true, HaRegistry.hasDefaultCode(entry("1234")))
        assertEquals(false, HaRegistry.hasDefaultCode(entry(null)))
        assertEquals(false, HaRegistry.hasDefaultCode(Answer(buildJsonObject { put("options", JsonObject(emptyMap())) })))
        assertEquals(false, HaRegistry.hasDefaultCode(Answer(null, "not_found")))
        assertNull(HaRegistry.hasDefaultCode(null))
    }

    /** Opens an armed alarm with a numeric code and taps Disarmed. */
    private fun askForCode() {
        open(alarm("armed_away", codeFormat = "number"))
        compose.onNode(hasText(string(R.string.state_disarmed)) and hasClickAction()).performScrollTo().performClick()
        await { exists(hasSetTextAction()) }
    }

    private fun press(digits: String) = digits.forEach { compose.onNode(hasText(it.toString()) and hasClickAction() and !hasSetTextAction()).performClick() }

    private fun open(state: EntityState) {
        controller?.pause()?.stop()?.destroy()
        StateRepository.upsertAll(listOf(state))
        controller = Robolectric.buildActivity(EntityControlActivity::class.java, EntityControlActivity.intent(app, WidgetItem(ALARM))).setup()
        await { exists(hasText("House")) }
    }

    private fun alarm(state: String, features: Int = 3, codeFormat: String? = null, armRequired: Boolean = false) =
        EntityState(ALARM, state, buildJsonObject {
            put("friendly_name", "House")
            put("supported_features", features)
            put("code_format", codeFormat)
            put("code_arm_required", armRequired)
        })

    private fun string(id: Int) = app.getString(id)

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun await(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 5_000) {
        compose.waitForIdle()
        condition()
    }

    private companion object {
        const val ALARM = "alarm_control_panel.house"
    }
}
