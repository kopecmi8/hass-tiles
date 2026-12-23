package io.github.kopecmi8.hasstiles.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** When an entity counts as missing from Home Assistant, rather than as not loaded yet. */
class StateRepositoryTest {

    private val lamp = EntityState("light.lamp", "on")
    private val wanted = setOf("light.lamp", "light.other")

    private val missing get() = StateRepository.missing.value
    private fun known(id: String) = id in StateRepository.states.value

    @Before
    @After
    fun clear() {
        StateRepository.loadedAll(emptySet(), emptySet())
        wanted.forEach { StateRepository.upsert(EntityState(it, "on")) }
        wanted.forEach { id -> StateRepository.change(id) { null } }
    }

    @Test
    fun `an entity is missing after two full loads without it, not after one`() {
        StateRepository.upsert(lamp)
        StateRepository.loadedAll(wanted, setOf("light.other"))
        assertTrue(known("light.lamp"))
        assertEquals(emptySet<String>(), missing)

        StateRepository.loadedAll(wanted, setOf("light.other"))
        assertFalse(known("light.lamp"))
        assertEquals(setOf("light.lamp"), missing)
    }

    @Test
    fun `an entity that never had a state can be missing too`() {
        repeat(2) { StateRepository.loadedAll(wanted, setOf("light.other")) }
        assertEquals(setOf("light.lamp"), missing)
    }

    @Test
    fun `a load with it in between starts over`() {
        StateRepository.loadedAll(wanted, emptySet())
        StateRepository.loadedAll(wanted, wanted)
        StateRepository.loadedAll(wanted, emptySet())
        assertEquals(emptySet<String>(), missing)
    }

    @Test
    fun `one the live connection says is removed is missing at once, and stays so`() {
        StateRepository.upsert(lamp)
        StateRepository.remove("light.lamp")
        assertFalse(known("light.lamp"))
        assertEquals(setOf("light.lamp"), missing)

        StateRepository.loadedAll(wanted, setOf("light.other"))
        assertEquals(setOf("light.lamp"), missing)
    }

    @Test
    fun `one that is back isn't missing`() {
        StateRepository.remove("light.lamp")
        StateRepository.upsertAll(listOf(lamp))
        assertEquals(emptySet<String>(), missing)

        StateRepository.remove("light.lamp")
        StateRepository.loadedAll(wanted, wanted)
        assertEquals(emptySet<String>(), missing)
    }

    @Test
    fun `one no widget has any more is forgotten`() {
        StateRepository.remove("light.lamp")
        StateRepository.loadedAll(setOf("light.other"), setOf("light.other"))
        assertEquals(emptySet<String>(), missing)
    }

    @Test
    fun `clearing a state without word from Home Assistant isn't missing`() {
        StateRepository.upsert(lamp)
        StateRepository.change("light.lamp") { null }
        assertFalse(known("light.lamp"))
        assertEquals(emptySet<String>(), missing)
    }
}
