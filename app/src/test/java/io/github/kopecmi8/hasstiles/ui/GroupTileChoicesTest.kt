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
    fun `temperature comes from sensors and thermostats, the group's, its area's, the rest, diagnostic ones last`() {
        assertEquals(
            listOf("sensor.kitchen_t", "sensor.living_t", "sensor.attic", "climate.hall", "sensor.plug_t"),
            ids(readingCandidates(all, GroupReading.TEMPERATURE, listOf("sensor.kitchen_t"), "living", registry, "")),
        )
        assertEquals(listOf("sensor.living_h"), ids(readingCandidates(all, GroupReading.HUMIDITY, emptyList(), null, registry, "")))
    }

    @Test
    fun `a search narrows the sensors`() {
        assertEquals(listOf("sensor.attic"), ids(readingCandidates(all, GroupReading.TEMPERATURE, emptyList(), null, registry, "att")))
    }

    @Test
    fun `scenes and scripts, the area's first`() {
        assertEquals(listOf("scene.party", "scene.evening", "script.goodnight"), ids(sceneCandidates(all, "living", registry, "")))
    }

    @Test
    fun `the group's area is the one it was filled from, or else the one most of its members are in`() {
        assertEquals("kitchen", groupArea(listOf("light.lamp"), registry, "kitchen"))
        assertEquals("living", groupArea(listOf("light.lamp", "sensor.living_t", "sensor.attic"), registry, null))
        assertEquals(null, groupArea(listOf("sensor.attic"), registry, null))
    }
}
