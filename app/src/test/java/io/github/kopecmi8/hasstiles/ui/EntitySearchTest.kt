package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.ha.Registry
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EntitySearchTest {

    private fun entry(entityId: String, name: String) = SearchEntry(
        EntityState(entityId, "on", JsonObject(mapOf("friendly_name" to JsonPrimitive(name)))),
    )

    private val bedLight = entry("light.bed_light", "Bed Light")
    private val livingRoom = entry("light.obyvak_strop", "Obývák strop")

    private fun rank(entry: SearchEntry, query: String) = matchRank(entry, searchTokens(query))

    @Test
    fun `an empty search shows everything`() {
        assertEquals(0, rank(bedLight, ""))
        assertEquals(0, rank(bedLight, "   "))
    }

    @Test
    fun `names matching the whole phrase rank first`() {
        assertEquals(0, rank(bedLight, "bed light"))
        assertEquals(1, rank(bedLight, "bed"))
        assertEquals(2, rank(bedLight, "light"))
        assertEquals(3, rank(bedLight, "light bed"))
    }

    @Test
    fun `search ignores case, diacritics and extra spaces`() {
        assertEquals(0, rank(livingRoom, "  OBYVAK   strop "))
        assertEquals(0, rank(livingRoom, "obývák strop"))
    }

    @Test
    fun `a pasted entity id finds the entity`() {
        assertEquals(0, rank(bedLight, "light.bed_light"))
        assertEquals(0, rank(bedLight, "LIGHT.BED_LIGHT"))
        assertEquals(4, rank(bedLight, "bed_light"))
        assertEquals(4, rank(livingRoom, "light.obyvak"))
    }

    @Test
    fun `the exact entity id comes before a longer one containing it`() {
        val strip = entry("light.bed_light_strip", "Bed Light Strip")
        assertEquals(0, rank(bedLight, "light.bed_light"))
        assertEquals(4, rank(strip, "light.bed_light"))
    }

    @Test
    fun `words may come from the name and the id`() {
        assertEquals(4, rank(bedLight, "light.bed bed"))
    }

    @Test
    fun `every word has to match`() {
        assertNull(rank(bedLight, "bed kitchen"))
        assertNull(rank(bedLight, "switch.bed_light"))
    }

    @Test
    fun `separators alone match nothing`() {
        assertNull(rank(bedLight, "."))
        assertNull(rank(bedLight, "_"))
        assertNull(rank(bedLight, "._"))
    }

    @Test
    fun `a large home's entities are all offered, sensors after everything to control`() {
        val lights = List(400) { entry("light.l$it", "Light $it") }
        val sensors = List(600) { entry("sensor.s$it", "Sensor $it") }

        val offered = rankCandidates(sensors + lights, "", Registry(emptyMap())).map { it.entityId }

        assertEquals(1000, offered.size)
        assertEquals(lights.map { it.entity.entityId }.toSet(), offered.take(400).toSet())
        assertEquals(600, rankCandidates(sensors + lights, "sensor", Registry(emptyMap())).size)
    }
}
