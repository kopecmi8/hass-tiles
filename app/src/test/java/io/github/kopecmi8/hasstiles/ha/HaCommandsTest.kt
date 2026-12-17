package io.github.kopecmi8.hasstiles.ha

import io.github.kopecmi8.hasstiles.data.EntityState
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
}
