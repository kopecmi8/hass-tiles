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

    /** A full load with [loaded] of the widgets' entities (and another), [minutes] after the first. */
    private fun load(minutes: Int, vararg loaded: String) =
        StateRepository.loadedAll(wanted, loaded.toSet() + "sun.sun", now = 1_000_000L + minutes * 60_000L)

    @Before
    @After
    fun clear() {
        StateRepository.upsertAll(wanted.map { EntityState(it, "on") })
        StateRepository.loadedAll(emptySet(), setOf("sun.sun"))
        wanted.forEach { id -> StateRepository.change(id) { null } }
    }

    @Test
    fun `thermostats get Home Assistant's unit of temperature, whichever comes first`() {
        fun unit(id: String) = StateRepository.states.value.getValue(id).temperatureUnit
        StateRepository.upsertAll(listOf(EntityState("climate.a", "heat"), lamp))
        StateRepository.setTemperatureUnit("°C")
        StateRepository.upsert(EntityState("climate.b", "heat"))
        // A new state from Home Assistant doesn't have it.
        StateRepository.upsert(EntityState("climate.a", "off"))
        assertEquals(listOf("°C", "°C", null), listOf("climate.a", "climate.b", "light.lamp").map(::unit))

        StateRepository.setTemperatureUnit("°F")
        assertEquals("°F", unit("climate.a"))
        listOf("climate.a", "climate.b").forEach { id -> StateRepository.change(id) { null } }
    }

    @Test
    fun `an entity is missing once full loads lack it for a while, not after one`() {
        StateRepository.upsert(lamp)
        load(0, "light.other")
        assertTrue(known("light.lamp"))
        assertEquals(emptySet<String>(), missing)

        load(15, "light.other")
        assertFalse(known("light.lamp"))
        assertEquals(setOf("light.lamp"), missing)
    }

    @Test
    fun `loads close together, while Home Assistant starts, don't make it missing`() {
        StateRepository.upsert(lamp)
        load(0)
        load(1)
        load(2)
        assertTrue(known("light.lamp"))
        assertEquals(emptySet<String>(), missing)
        load(5)
        assertEquals(wanted, missing)
    }

    @Test
    fun `a load without any entity doesn't count`() {
        load(0)
        StateRepository.loadedAll(wanted, emptySet(), now = 1_000_000L + 60 * 60_000L)
        assertEquals(emptySet<String>(), missing)
    }

    @Test
    fun `an entity that never had a state can be missing too`() {
        load(0, "light.other")
        load(15, "light.other")
        assertEquals(setOf("light.lamp"), missing)
    }

    @Test
    fun `a load with it in between starts over`() {
        load(0)
        load(15, *wanted.toTypedArray())
        load(30)
        assertEquals(emptySet<String>(), missing)
    }

    @Test
    fun `one the live connection brought back isn't missing by a load from before`() {
        load(0, "light.other")
        StateRepository.upsertAll(listOf(lamp))
        load(15, "light.other")
        assertTrue(known("light.lamp"))
        assertEquals(emptySet<String>(), missing)
    }

    @Test
    fun `one the live connection says is removed is missing at once, and stays so`() {
        StateRepository.upsert(lamp)
        StateRepository.remove("light.lamp")
        assertFalse(known("light.lamp"))
        assertEquals(setOf("light.lamp"), missing)

        load(0, "light.other")
        assertEquals(setOf("light.lamp"), missing)
    }

    @Test
    fun `one that is back isn't missing`() {
        StateRepository.remove("light.lamp")
        StateRepository.upsertAll(listOf(lamp))
        assertEquals(emptySet<String>(), missing)

        StateRepository.remove("light.lamp")
        load(0, *wanted.toTypedArray())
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

    @Test
    fun `of two loads on their way at once the one asked for later wins, whichever comes first`() {
        fun lampAfter(firstToCome: String, older: Long, newer: Long): String? {
            val states = mapOf("older" to older, "newer" to newer)
            listOf(firstToCome, (states.keys - firstToCome).single()).forEach {
                StateRepository.upsertLoaded(listOf(EntityState("light.lamp", it)), states.getValue(it))
            }
            return StateRepository.states.value["light.lamp"]?.state
        }
        assertEquals("newer", lampAfter("older", StateRepository.loadStarts(), StateRepository.loadStarts()))
        assertEquals("newer", lampAfter("newer", StateRepository.loadStarts(), StateRepository.loadStarts()))
    }

    @Test
    fun `a change to an entity that isn't known doesn't keep a load from bringing it`() {
        val since = StateRepository.loadStarts()
        StateRepository.change("light.lamp") { it?.copy(state = "off") }
        StateRepository.upsertLoaded(listOf(lamp), since)
        assertTrue(known("light.lamp"))
    }
}
