package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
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
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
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
import java.util.Collections

/**
 * The buttons at the end of the rows in a group's sheet, as
 * the user sees them. What would be sent to Home Assistant is caught instead ([Triggers.send]).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class GroupRowButtonsTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var controller: ActivityController<GroupControlActivity>? = null
    private val sent: MutableList<Trigger> = Collections.synchronizedList(mutableListOf())
    private val realSend = Triggers.send

    private val members = listOf("media_player.tv", "vacuum.robot", "cover.blind", "cover.hidden", "cover.plain", "lock.door", "scene.evening", "script.away")

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        Triggers.send = { _, trigger, _, onDone -> sent += trigger; runBlocking { onDone(true) } }
        StateRepository.upsertAll(
            listOf(
                state("media_player.tv", "playing", "TV", features = 1 or 4096 or 16384),
                state("vacuum.robot", "docked", "Robot", features = 4 or 8 or 16 or 4096 or 8192),
                state("cover.blind", "open", "Blind", features = 1 or 2 or 8),
                state("cover.hidden", "open", "Hidden blind", features = 1 or 2 or 8),
                state("cover.plain", "open", "Plain blind", features = null),
                state("lock.door", "locked", "Door", features = null),
                state("scene.evening", "unknown", "Evening", features = null),
                state("script.away", "on", "Away", features = null),
            )
        )
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        Triggers.send = realSend
        members.forEach(StateRepository::remove)
    }

    /** Opens the group's sheet, with the group on a widget so the sheet has the members' [settings]. */
    private fun open(settings: Map<String, MemberSettings> = mapOf("cover.hidden" to MemberSettings(rowButton = false))) {
        val group = WidgetItem.group("Living room", null, emptyList()).withMembers(members, settings)
        val manager = AppWidgetManager.getInstance(app)
        shadowOf(manager).setAllowedToBindAppWidgets(true)
        manager.bindAppWidgetIdIfAllowed(W1, ComponentName(app, HassTilesWidgetReceiver::class.java))
        runBlocking { WidgetConfigStore.save(app, W1, WidgetConfig(items = listOf(group))) }
        controller = Robolectric.buildActivity(GroupControlActivity::class.java, GroupControlActivity.intent(app, group)).setup()
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.waitForIdle()
            compose.onAllNodesWithText("Plain blind").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun state(entityId: String, state: String, name: String, features: Int?) = EntityState(
        entityId, state,
        buildJsonObject {
            put("friendly_name", JsonPrimitive(name))
            if (features != null) put("supported_features", JsonPrimitive(features))
        },
    )

    private fun button(action: Int, name: String) =
        compose.onNodeWithContentDescription(app.getString(R.string.row_action_entity, app.getString(action), name))

    @Test
    fun `each row's button says for TalkBack what it does to what`() {
        open()
        button(R.string.control_pause, "TV").assertIsEnabled()
        button(R.string.control_start, "Robot").assertIsEnabled()
        button(R.string.control_close, "Blind").assertIsEnabled()
        assertEquals("Close Blind", app.getString(R.string.row_action_entity, app.getString(R.string.control_close), "Blind"))
    }

    @Test
    fun `a member set to have no button has none`() {
        open()
        compose.onNodeWithText("Hidden blind").assertExists()
        compose.onAllNodesWithContentDescription(
            app.getString(R.string.row_action_entity, app.getString(R.string.control_close), "Hidden blind"),
        ).assertCountEquals(0)
    }

    @Test
    fun `a cover that says nothing of what it supports has no button, and its state stays under its name`() {
        open()
        compose.onAllNodesWithContentDescription(
            app.getString(R.string.row_action_entity, app.getString(R.string.control_close), "Plain blind"),
        ).assertCountEquals(0)
        compose.onAllNodesWithText(app.getString(R.string.state_open)).assertCountEquals(3)
    }

    @Test
    fun `tapping a button sends its call, and a double tap sends it once`() {
        open()
        compose.mainClock.autoAdvance = false
        button(R.string.control_close, "Blind").performClick()
        compose.mainClock.advanceTimeByFrame()
        // Home Assistant reports it closing: the button would now stop it, but holds on to close.
        StateRepository.upsertAll(listOf(state("cover.blind", "closing", "Blind", features = 1 or 2 or 8)))
        compose.mainClock.advanceTimeByFrame()
        button(R.string.control_close, "Blind")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, app.getString(R.string.state_sent)))
            .performClick()
        assertEquals(listOf("cover.close_cover"), sent.map { "${it.domain}.${it.service}" })
        assertEquals(listOf("cover.blind"), sent.single().entityIds)

        // Ready again, it is the button for what the cover does now.
        compose.mainClock.advanceTimeBy(PRESS_DONE_MILLIS + 100)
        button(R.string.control_stop, "Blind").performClick()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(listOf("cover.close_cover", "cover.stop_cover"), sent.map { "${it.domain}.${it.service}" })
    }

    @Test
    fun `a cover can be stopped while the call that set it off still runs`() {
        open()
        Triggers.send = { _, trigger, _, _ -> sent += trigger }
        compose.mainClock.autoAdvance = false
        button(R.string.control_close, "Blind").performClick()
        StateRepository.upsertAll(listOf(state("cover.blind", "closing", "Blind", features = 1 or 2 or 8)))
        compose.mainClock.advanceTimeByFrame()
        // The second tap of a double tap does nothing.
        button(R.string.control_close, "Blind").performClick()
        compose.mainClock.advanceTimeBy(STOP_GUARD_MILLIS + 100)
        button(R.string.control_stop, "Blind").assertIsEnabled().performClick()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(listOf("close_cover", "stop_cover"), sent.map { it.service })
    }

    @Test
    fun `the media player's and the vacuum's buttons send their calls`() {
        open()
        button(R.string.control_pause, "TV").performClick()
        button(R.string.control_start, "Robot").performClick()
        compose.waitForIdle()
        assertEquals(listOf("media_player.media_pause", "vacuum.start"), sent.map { "${it.domain}.${it.service}" })
    }

    @Test
    fun `a vacuum set to ask asks before it starts, not before it goes home`() {
        open(mapOf("vacuum.robot" to MemberSettings(confirm = ConfirmMode.DIALOG)))
        button(R.string.control_start, "Robot").performClick()
        await { exists(hasText(app.getString(R.string.confirm_trigger_title, "Robot"))) }
        assertEquals(emptyList<Trigger>(), sent.toList())
        compose.onNodeWithText(app.getString(R.string.confirm_trigger_ok)).performClick()
        await { sent.size == 1 }
        assertEquals("vacuum.start", sent.single().let { "${it.domain}.${it.service}" })

        StateRepository.upsertAll(listOf(state("vacuum.robot", "cleaning", "Robot", features = 4 or 8 or 16 or 4096 or 8192)))
        compose.mainClock.advanceTimeBy(PRESS_DONE_MILLIS + 100)
        button(R.string.control_return_home, "Robot").performClick()
        await { sent.size == 2 }
        assertEquals("vacuum.return_to_base", sent.last().let { "${it.domain}.${it.service}" })
    }

    @Test
    fun `a lock's, a scene's and a running script's buttons send their calls`() {
        open()
        button(R.string.control_unlock, "Door").performClick()
        button(R.string.control_activate, "Evening").performClick()
        button(R.string.control_stop, "Away").performClick()
        compose.waitForIdle()
        assertEquals(listOf("lock.unlock", "scene.turn_on", "script.turn_off"), sent.map { "${it.domain}.${it.service}" })
        assertEquals("unlocking", sent.first().optimisticState)
    }

    @Test
    fun `a lock and a script set to ask do so, but not to stop the script`() {
        open(mapOf("lock.door" to MemberSettings(confirm = ConfirmMode.DIALOG), "script.away" to MemberSettings(confirm = ConfirmMode.DIALOG)))
        button(R.string.control_stop, "Away").performClick()
        await { sent.size == 1 }
        button(R.string.control_unlock, "Door").performClick()
        await { exists(hasText(app.getString(R.string.confirm_trigger_title, "Door"))) }
        assertEquals(1, sent.size)
    }

    private fun await(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 5_000) {
        compose.waitForIdle()
        condition()
    }

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private companion object {
        const val W1 = 301
    }
}
