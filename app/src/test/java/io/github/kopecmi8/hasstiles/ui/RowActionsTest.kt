package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.MowerFeature
import io.github.kopecmi8.hasstiles.data.VacuumFeature
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The button at the end of a group member's row: what it does for each state, and only what is supported. */
class RowActionsTest {

    private fun state(entityId: String, state: String, features: Int?) = EntityState(
        entityId, state,
        buildJsonObject { if (features != null) put("supported_features", JsonPrimitive(features)) },
    )

    private fun service(entityId: String, state: String, features: Int?) = RowActions.of(state(entityId, state, features))?.service

    // --- media player ---

    private val player = MediaFeature.PAUSE or MediaFeature.PLAY or MediaFeature.STOP

    @Test
    fun `a playing media player pauses, a paused or idle one plays`() {
        assertEquals(RowAction("media_pause", "pause", R.string.control_pause), RowActions.of(state("media_player.tv", "playing", player)))
        assertEquals("media_pause", service("media_player.tv", "buffering", player))
        assertEquals(RowAction("media_play", "play", R.string.control_play), RowActions.of(state("media_player.tv", "paused", player)))
        assertEquals("media_play", service("media_player.tv", "idle", player))
        assertEquals("media_play", service("media_player.tv", "on", player))
    }

    @Test
    fun `a media player that can't pause stops instead, and one that can't play has no play button`() {
        assertEquals("media_stop", service("media_player.radio", "playing", MediaFeature.STOP or MediaFeature.PLAY))
        assertNull(service("media_player.radio", "playing", MediaFeature.PLAY))
        assertNull(service("media_player.radio", "paused", MediaFeature.PAUSE))
    }

    @Test
    fun `a media player that is off, in standby or unavailable has no button`() {
        listOf("off", "standby", "unavailable", "unknown").forEach { assertNull(it, service("media_player.tv", it, player)) }
    }

    // --- vacuum ---

    private val vacuum = VacuumFeature.START or VacuumFeature.STATE or VacuumFeature.PAUSE or VacuumFeature.STOP or VacuumFeature.RETURN_HOME

    @Test
    fun `a docked or idle vacuum starts cleaning, a paused one resumes`() {
        assertEquals(RowAction("start", "play", R.string.control_start), RowActions.of(state("vacuum.robot", "docked", vacuum)))
        assertEquals("start", service("vacuum.robot", "idle", vacuum))
        assertEquals("start", service("vacuum.robot", "error", vacuum))
        assertEquals(RowAction("start", "play", R.string.control_resume), RowActions.of(state("vacuum.robot", "paused", vacuum)))
    }

    @Test
    fun `a cleaning vacuum goes home, or stops, or pauses, as far as it can`() {
        assertEquals(
            RowAction("return_to_base", "home-import-outline", R.string.control_return_home),
            RowActions.of(state("vacuum.robot", "cleaning", vacuum)),
        )
        val noHome = vacuum and VacuumFeature.RETURN_HOME.inv()
        assertEquals("stop", service("vacuum.robot", "cleaning", noHome))
        assertEquals("pause", service("vacuum.robot", "cleaning", noHome and VacuumFeature.STOP.inv()))
        assertNull(service("vacuum.robot", "cleaning", VacuumFeature.START or VacuumFeature.STATE))
    }

    @Test
    fun `a returning vacuum can be stopped, if it supports that`() {
        assertEquals("stop", service("vacuum.robot", "returning", vacuum))
        assertNull(service("vacuum.robot", "returning", vacuum and VacuumFeature.STOP.inv()))
    }

    @Test
    fun `an old vacuum without start knows only start_pause`() {
        val legacy = VacuumFeature.PAUSE or VacuumFeature.STOP
        assertEquals(RowAction("start_pause", "play-pause", R.string.control_start_pause), RowActions.of(state("vacuum.old", "docked", legacy)))
        // Cleaning, it stops first; without stop, start_pause pauses it.
        assertEquals("stop", service("vacuum.old", "on", legacy))
        assertEquals("start_pause", service("vacuum.old", "cleaning", VacuumFeature.PAUSE))
        assertNull(service("vacuum.old", "docked", 0))
    }

    @Test
    fun `a vacuum without features or unavailable has no button`() {
        assertNull(service("vacuum.robot", "docked", null))
        assertNull(service("vacuum.robot", "unavailable", vacuum))
    }

    // --- cover ---

    private val cover = OpenFeature.OPEN or OpenFeature.CLOSE or OpenFeature.STOP

    @Test
    fun `a closed cover opens, an open one closes, a moving one stops`() {
        assertEquals(RowAction("open_cover", "arrow-up", R.string.control_open), RowActions.of(state("cover.blind", "closed", cover)))
        assertEquals(RowAction("close_cover", "arrow-down", R.string.control_close), RowActions.of(state("cover.blind", "open", cover)))
        assertEquals(RowAction("stop_cover", "stop", R.string.control_stop), RowActions.of(state("cover.blind", "opening", cover)))
        assertEquals("stop_cover", service("cover.blind", "closing", cover))
    }

    @Test
    fun `a cover has no button for what it doesn't support, nor when its state is unknown`() {
        assertNull(service("cover.blind", "closing", OpenFeature.OPEN or OpenFeature.CLOSE))
        assertNull(service("cover.blind", "closed", OpenFeature.CLOSE))
        assertNull(service("cover.blind", "open", OpenFeature.OPEN))
        assertNull(service("cover.blind", "unknown", cover))
        assertNull(service("cover.blind", "unavailable", cover))
    }

    // --- lawn mower ---

    private val mower = MowerFeature.START_MOWING or MowerFeature.PAUSE or MowerFeature.DOCK or MowerFeature.STOP

    @Test
    fun `a lawn mower's button works as a vacuum's`() {
        listOf("docked", "idle", "error", "paused").forEach { assertEquals(it, "start_mowing", service("lawn_mower.m", it, mower)) }
        assertEquals(R.string.control_resume, RowActions.of(state("lawn_mower.m", "paused", mower))?.label)
        assertEquals("dock", service("lawn_mower.m", "mowing", mower))
        assertEquals("stop", service("lawn_mower.m", "mowing", MowerFeature.STOP or MowerFeature.PAUSE))
        assertEquals("pause", service("lawn_mower.m", "mowing", MowerFeature.PAUSE))
        assertEquals("stop", service("lawn_mower.m", "returning", mower))
        assertNull(service("lawn_mower.m", "returning", MowerFeature.DOCK))
        assertNull(service("lawn_mower.m", "docked", null))
        assertNull(service("lawn_mower.m", "unavailable", mower))
    }

    // --- valve ---

    @Test
    fun `a valve's button works as a cover's, with its own services`() {
        assertEquals(RowAction("open_valve", "valve-open", R.string.control_open), RowActions.of(state("valve.water", "closed", cover)))
        assertEquals("close_valve", service("valve.water", "open", cover))
        assertEquals("stop_valve", service("valve.water", "opening", cover))
        assertNull(service("valve.water", "closed", OpenFeature.CLOSE))
    }

    // --- lock ---

    @Test
    fun `a locked lock unlocks, any other locks, and one changing or unknown has no button`() {
        assertEquals(
            RowAction("unlock", "lock-open-variant", R.string.control_unlock, optimisticState = "unlocking"),
            RowActions.of(state("lock.door", "locked", null)),
        )
        assertEquals(
            RowAction("lock", "lock", R.string.control_lock, optimisticState = "locking"),
            RowActions.of(state("lock.door", "unlocked", null)),
        )
        assertEquals("lock", service("lock.door", "jammed", null))
        listOf("locking", "unlocking", "opening", "unknown", "unavailable").forEach { assertNull(it, service("lock.door", it, null)) }
    }

    // --- scenes, scripts and buttons ---

    @Test
    fun `a scene is activated, a script runs or stops, a button is pressed`() {
        assertEquals(RowAction("turn_on", "power", R.string.control_activate), RowActions.of(state("scene.s", "unknown", null)))
        assertEquals("turn_on", service("scene.s", "2026-12-31T20:00:00+00:00", null))
        assertEquals("turn_on", service("script.s", "off", null))
        assertEquals("turn_off", service("script.s", "on", null))
        assertEquals("press", service("button.b", "unknown", null))
        listOf("scene.s", "script.s", "button.b").forEach { assertNull(it, service(it, "unavailable", null)) }
    }

    // --- thermostat ---

    @Test
    fun `a thermostat has something in its row to turn off, but no button of this kind`() {
        assertTrue(RowActions.hasButton("climate.c"))
        assertNull(service("climate.c", "heat", 1))
    }

    // --- the rest ---

    @Test
    fun `other domains have no such button`() {
        listOf("light.lamp", "switch.s", "sensor.t", "alarm_control_panel.a").forEach {
            assertNull(it, service(it, "on", 15))
            assertFalse(it, RowActions.hasButton(it))
        }
        listOf("media_player.tv", "lock.door", "scene.s", "input_button.b").forEach { assertTrue(it, RowActions.hasButton(it)) }
    }
}
