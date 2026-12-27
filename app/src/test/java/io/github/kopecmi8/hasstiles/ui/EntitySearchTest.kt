package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.ha.Area
import io.github.kopecmi8.hasstiles.ha.Registry
import io.github.kopecmi8.hasstiles.ha.RegistryInfo
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class EntitySearchTest {

    private fun entry(entityId: String, name: String, area: String? = null, deviceClass: String? = null) = SearchEntry(
        EntityState(entityId, "on", JsonObject(mapOf("friendly_name" to JsonPrimitive(name), "device_class" to JsonPrimitive(deviceClass)))),
        area,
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
    fun `an entity is found by its area, after those named so`() {
        val lamp = entry("light.hue_1", "Lampička", area = "Obývák")
        assertEquals(5, rank(lamp, "obyvak"))
        assertEquals(5, rank(lamp, "Obývák lampička"))
        assertEquals(1, rank(livingRoom, "obyvak"))
        assertNull(rank(lamp, "kuchyn"))
        assertNull(rank(entry("light.hue_1", "Lampička"), "obyvak"))
    }

    @Test
    fun `an entity is found by its type in English and Czech, in any form`() {
        val spot = entry("light.hue_1", "Spot", area = "Obývák")
        for (query in listOf("obývák světlo", "světla obývák", "obyvak sve", "lights obývák")) assertEquals(query, 5, rank(spot, query))
        assertNull(rank(spot, "obývák zásuvka"))
        assertEquals(5, rank(entry("switch.p1", "TV", area = "Obývák"), "obývák zásuvka"))
        assertEquals(5, rank(entry("lock.front", "Vchod"), "zámky"))
        // Too short, or only starting like a type.
        assertNull(rank(spot, "sv"))
        assertNull(rank(entry("fan.f1", "Loznice"), "fantastic"))
    }

    @Test
    fun `whole Czech words and their forms find a type, also as they are typed`() {
        fun finds(domain: String, vararg words: String) = words.forEach { word ->
            for (end in 3..word.length) assertNotNull("$domain: ${word.take(end)}", rank(entry("$domain.x", "Daikin"), word.take(end)))
        }
        finds("climate", "klimatizace", "klima", "klimatizací", "topení", "termostaty")
        finds("light", "světel", "světlech", "lampička", "lampiček", "žárovek", "lamps")
        finds("switch", "zásuvka", "zásuvek", "zásuvkami", "vypínače")
        finds("media_player", "televize", "televizor", "reproduktory")
        finds("lawn_mower", "sekaček")
        finds("scene", "scény", "scénách")
        finds("button", "tlačítko", "tlačítek")
    }

    @Test
    fun `other words, numbers and ids aren't types`() {
        assertNull(rank(entry("cover.x", "Left", deviceClass = "gate"), "gateway"))
        assertNull(rank(entry("light.x", "Left"), "light12"))
        assertNull(rank(entry("light.x", "Left"), "light.tv"))
        assertNull(rank(entry("switch.x", "Left"), "switch.tv"))
    }

    @Test
    fun `a cover is what its device class says`() {
        val blind = entry("cover.x", "Left", area = "Ložnice", deviceClass = "blind")
        val garage = entry("cover.y", "Right", deviceClass = "garage")
        assertEquals(5, rank(blind, "ložnice žaluzie"))
        assertNull(rank(blind, "garáž"))
        assertNull(rank(blind, "garáž žaluzie"))
        assertEquals(5, rank(garage, "garáž"))
        assertEquals(5, rank(garage, "vrata"))
        assertNull(rank(garage, "žaluzie"))
        assertNull(rank(entry("cover.z", "Up"), "garage"))
    }

    @Test
    fun `those named so come before those only in the area, in every list`() {
        val lamp = EntityState("light.hue_1", "on", JsonObject(emptyMap()))
        val contact = EntityState("binary_sensor.c1", "on", JsonObject(emptyMap()))
        val named = EntityState("sensor.t1", "21", JsonObject(mapOf("friendly_name" to JsonPrimitive("Obývák teplota"))))
        val rssi = EntityState("sensor.r1", "-60", JsonObject(mapOf("friendly_name" to JsonPrimitive("Obývák signál"))))
        val all = listOf(lamp, contact, rssi, named)
        val registry = Registry(
            all.associate { it.entityId to RegistryInfo(if (it == rssi) "diagnostic" else null, false, areaId = if (it == named) null else "living") },
            listOf(Area("living", "Obývák")),
        )
        val entries = searchEntries(all, registry)
        assertEquals(
            listOf("sensor.t1", "light.hue_1", "binary_sensor.c1", "sensor.r1"),
            rankCandidates(entries, "obývák", registry).map { it.entityId },
        )
        assertEquals("sensor.t1", mainCandidates(entries, listOf("light.hue_1"), "living", registry, "obývák").first().entityId)
        assertEquals("light.hue_1", mainCandidates(entries, listOf("light.hue_1"), "living", registry, "").first().entityId)
        assertEquals(setOf("sensor.t1", "sensor.r1"), conditionCandidates(all, "obývák", registry).take(2).map { it.entityId }.toSet())
    }

    @Test
    fun `Czech types are found in the forms that change or lengthen the stem`() {
        val forms = mapOf(
            "light.a" to listOf("žárovka", "žárovek", "žárovkách", "světlech"),
            "switch.a" to listOf("zásuvka", "zásuvek", "zásuvkách", "vypínače"),
            "climate.a" to listOf("klima", "klimatizace", "klimatizaci", "topením"),
            "button.a" to listOf("tlačítko", "tlačítek", "tlačítkách"),
            "lawn_mower.a" to listOf("sekačka", "sekaček", "sekačkách"),
            "media_player.a" to listOf("televize", "televizor", "televizorech"),
        )
        for ((id, words) in forms) for (word in words) assertEquals("$word for $id", 5, rank(entry(id, "X"), word))
    }

    @Test
    fun `the areas' names come from the registry`() {
        val spot = EntityState("light.hue_1", "on", JsonObject(emptyMap()))
        val registry = Registry(
            mapOf("light.hue_1" to RegistryInfo(null, false, areaId = "living")),
            listOf(Area("living", "Living room")),
        )
        assertEquals(listOf("light.hue_1"), rankCandidates(searchEntries(listOf(spot), registry), "living lamps", registry).map { it.entityId })
        assertEquals(emptyList<EntityState>(), rankCandidates(searchEntries(listOf(spot), Registry(emptyMap())), "living lamps", registry))
        assertEquals(listOf("light.hue_1"), conditionCandidates(listOf(spot), "living", registry).map { it.entityId })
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
