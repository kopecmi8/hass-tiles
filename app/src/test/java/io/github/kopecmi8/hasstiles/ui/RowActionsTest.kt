package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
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

    private val cover = CoverFeature.OPEN or CoverFeature.CLOSE or CoverFeature.STOP

    @Test
    fun `a closed cover opens, an open one closes, a moving one stops`() {
        assertEquals(RowAction("open_cover", "arrow-up", R.string.control_open), RowActions.of(state("cover.blind", "closed", cover)))
        assertEquals(RowAction("close_cover", "arrow-down", R.string.control_close), RowActions.of(state("cover.blind", "open", cover)))
        assertEquals(RowAction("stop_cover", "stop", R.string.control_stop), RowActions.of(state("cover.blind", "opening", cover)))
        assertEquals("stop_cover", service("cover.blind", "closing", cover))
    }

    @Test
    fun `a cover has no button for what it doesn't support, nor when its state is unknown`() {
        assertNull(service("cover.blind", "closing", CoverFeature.OPEN or CoverFeature.CLOSE))
        assertNull(service("cover.blind", "closed", CoverFeature.CLOSE))
        assertNull(service("cover.blind", "open", CoverFeature.OPEN))
        assertNull(service("cover.blind", "unknown", cover))
        assertNull(service("cover.blind", "unavailable", cover))
    }

    // --- the rest ---

    @Test
    fun `other domains have no such button, and only these and buttons can have one in the editor`() {
        assertNull(service("light.lamp", "on", 0))
        assertNull(service("lock.door", "locked", 1))
        assertNull(service("valve.water", "closed", 15))
        listOf("media_player.tv", "vacuum.robot", "cover.blind", "button.b", "input_button.b")
            .forEach { assertTrue(it, RowActions.hasButton(it)) }
        listOf("light.lamp", "switch.s", "lock.door", "valve.water", "scene.s", "climate.c")
            .forEach { assertFalse(it, RowActions.hasButton(it)) }
    }
}
