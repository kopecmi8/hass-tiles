package io.github.kopecmi8.hasstiles.ha

import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.StateRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HaCommandsTest {

    private val before = EntityState("light.x", "off")
    private val shown = EntityState("light.x", "on")

    @Test
    fun `a failed call puts back the state from before`() {
        assertEquals(before, HaCommands.rolledBack(current = shown, shown = shown, before = before))
    }

    @Test
    fun `a state that arrived meanwhile is kept`() {
        // HA ran the service after all and the live connection brought the new state.
        val live = EntityState("light.x", "on", lastChanged = "1734430000.5")
        assertEquals(live, HaCommands.rolledBack(current = live, shown = shown, before = before))
        val other = EntityState("light.x", "unavailable")
        assertEquals(other, HaCommands.rolledBack(current = other, shown = shown, before = before))
    }

    @Test
    fun `an entity removed meanwhile stays removed`() {
        assertNull(HaCommands.rolledBack(current = null, shown = shown, before = before))
    }

    @Test
    fun `a lock shown as moving gets its real state, also with live updates`() {
        val status = LiveStatusHolder.status.value
        fun fetches(shown: String, real: String, live: LiveStatus): Int = runBlocking {
            LiveStatusHolder.status.value = live
            StateRepository.upsertAll(listOf(EntityState("lock.settling", shown)))
            var fetched = 0
            HaCommands.settle(listOf("lock.settling"), listOf(1L, 1L)) {
                fetched++
                StateRepository.upsertAll(listOf(EntityState(it, real)))
            }
            assertEquals(if (fetched > 0) real else shown, StateRepository.states.value["lock.settling"]?.state)
            fetched
        }
        try {
            // It never moved, and so said nothing.
            assertEquals(1, fetches(shown = "locking", real = "unlocked", live = LiveStatus.CONNECTED))
            assertEquals(0, fetches(shown = "locked", real = "locked", live = LiveStatus.CONNECTED))
            // Nobody would say that it finished later.
            assertEquals(2, fetches(shown = "unlocking", real = "unlocking", live = LiveStatus.OFF))
            assertEquals(2, fetches(shown = "locked", real = "unlocked", live = LiveStatus.OFF))
            // A robot reports that it has set off itself, unless nobody listens.
            assertEquals(0, fetches(shown = "docked", real = "mowing", live = LiveStatus.CONNECTED))
            assertEquals(2, fetches(shown = "docked", real = "mowing", live = LiveStatus.OFF))
        } finally {
            LiveStatusHolder.status.value = status
        }
    }

    @Test
    fun `without live updates, what still moves after a call is looked at once more`() = runBlocking {
        val status = LiveStatusHolder.status.value
        suspend fun fetches(vararg reported: String): Int {
            var fetched = 0
            StateRepository.upsertAll(listOf(EntityState("cover.settling", "opening")))
            HaCommands.settle(listOf("cover.settling"), listOf(1L, 1L, 1L)) {
                StateRepository.upsertAll(listOf(EntityState(it, reported[fetched++])))
            }
            return fetched
        }
        try {
            LiveStatusHolder.status.value = LiveStatus.OFF
            assertEquals(3, fetches("opening", "opening", "open"))
            assertEquals(2, fetches("opening", "open"))
            // It reports that itself.
            LiveStatusHolder.status.value = LiveStatus.CONNECTED
            assertEquals(0, fetches())
        } finally {
            LiveStatusHolder.status.value = status
            StateRepository.remove("cover.settling")
        }
    }

    @Test
    fun `without live updates, a script is looked at until it ends, and a robot until it is home`() = runBlocking {
        val status = LiveStatusHolder.status.value
        suspend fun fetches(id: String, vararg reported: String, forAll: Int = 2): Int {
            var fetched = 0
            StateRepository.upsertAll(listOf(EntityState(id, reported.first())))
            HaCommands.settle(listOf(id), List(4) { 1L }, forAll) {
                StateRepository.upsertAll(listOf(EntityState(it, reported[fetched++])))
            }
            StateRepository.remove(id)
            return fetched
        }
        try {
            LiveStatusHolder.status.value = LiveStatus.OFF
            assertEquals(3, fetches("script.settling", "on", "on", "off"))
            assertEquals(4, fetches("script.settling", "on", "on", "on", "on"))
            assertEquals(3, fetches("vacuum.settling", "returning", "returning", "docked"))
            // Playing or being on isn't on its way anywhere.
            assertEquals(2, fetches("media_player.settling", "on", "on"))
            assertEquals(0, fetches("script.settling", "off", forAll = 0))
        } finally {
            LiveStatusHolder.status.value = status
        }
    }

    @Test
    fun `a refresh leaves alone the entities a call is busy with, until it ends`() {
        val fetched = listOf(EntityState("light.a", "off"), EntityState("light.b", "off"), EntityState("sensor.t", "21"))
        HaCommands.begin(listOf("light.a", "light.b"))
        HaCommands.begin(listOf("light.a"))
        try {
            assertEquals(listOf("sensor.t"), HaCommands.withoutCallsInFlight(fetched).map { it.entityId })
            HaCommands.end(listOf("light.a", "light.b"))
            // light.a still has its second call going.
            assertEquals(listOf("light.b", "sensor.t"), HaCommands.withoutCallsInFlight(fetched).map { it.entityId })
        } finally {
            HaCommands.end(listOf("light.a"))
        }
        assertEquals(fetched, HaCommands.withoutCallsInFlight(fetched))
    }
}
