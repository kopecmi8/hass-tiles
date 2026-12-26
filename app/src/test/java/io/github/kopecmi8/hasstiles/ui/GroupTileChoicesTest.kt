package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.ha.Registry
import io.github.kopecmi8.hasstiles.ha.RegistryInfo
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class GroupTileChoicesTest {

    private fun entry(id: String, name: String, attributes: String = "{}") = SearchEntry(
        EntityState(id, "1", HaJson.parseToJsonElement("""{"friendly_name":"$name"${if (attributes == "{}") "" else "," + attributes.removePrefix("{").removeSuffix("}")}}""") as JsonObject),
    )

    private val t = """{"device_class":"temperature"}"""
    private val h = """{"device_class":"humidity"}"""

    private val all = listOf(
        entry("sensor.attic", "Attic", t),
        entry("sensor.kitchen_t", "Kitchen", t),
        entry("sensor.plug_t", "Plug internal", t),
        entry("sensor.living_t", "Living", t),
        entry("sensor.living_h", "Living humidity", h),
        entry("climate.hall", "Hall", """{"current_temperature":21}"""),
        entry("climate.off", "Broken"),
        entry("light.lamp", "Lamp"),
        entry("scene.evening", "Evening"),
        entry("script.goodnight", "Goodnight"),
        entry("scene.party", "Party"),
    )

    private val registry = Registry(
        mapOf(
            "sensor.living_t" to RegistryInfo(null, false, "living"),
            "sensor.plug_t" to RegistryInfo("diagnostic", false, "living"),
            "light.lamp" to RegistryInfo(null, false, "living"),
            "scene.party" to RegistryInfo(null, false, "living"),
        ),
    )

    private fun ids(list: List<EntityState>) = list.map { it.entityId }

    @Test
    fun `the main entity can be any, the group's own first, then its area's, diagnostic ones last`() {
        val found = ids(mainCandidates(all, listOf("light.lamp", "sensor.attic"), "living", registry, ""))
        assertEquals(all.size, found.size)
        assertEquals(setOf("light.lamp", "sensor.attic"), found.take(2).toSet())
        assertEquals(setOf("sensor.living_t", "scene.party"), found.subList(2, 4).toSet())
        assertEquals("sensor.plug_t", found.last())
    }

    @Test
    fun `the picked entity comes first, the others stay in order`() {
        val found = mainCandidates(all, listOf("light.lamp"), "living", registry, "")
        assertEquals("sensor.plug_t", ids(found).last())
        assertEquals(listOf("sensor.plug_t") + ids(found).dropLast(1), ids(found.withFirst("sensor.plug_t")))
        assertEquals(found, found.withFirst(null))
        assertEquals(found, found.withFirst("light.gone"))
    }

    @Test
    fun `the group's area is the one it was filled from, or else the one most of its members are in`() {
        assertEquals("kitchen", groupArea(listOf("light.lamp"), registry, "kitchen"))
        assertEquals("living", groupArea(listOf("light.lamp", "sensor.living_t", "sensor.attic"), registry, null))
        assertEquals(null, groupArea(listOf("sensor.attic"), registry, null))
    }
}
