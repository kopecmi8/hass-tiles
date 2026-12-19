package io.github.kopecmi8.hasstiles.ha

import io.github.kopecmi8.hasstiles.data.HaJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HaRegistryTest {

    private fun obj(json: String) = HaJson.parseToJsonElement(json) as JsonObject
    private fun arr(json: String) = HaJson.parseToJsonElement(json) as JsonArray

    private val entities = obj(
        """{"entity_categories":{"0":"config","1":"diagnostic"},"entities":[
            {"ei":"light.lamp","pl":"hue","di":"d1"},
            {"ei":"sensor.t","pl":"x","di":"d1","ai":"kitchen"},
            {"ei":"sensor.rssi","pl":"x","di":"d1","ec":1},
            {"ei":"switch.hidden","pl":"x","hb":true,"ai":"living"},
            {"ei":"light.alone","pl":"x"}
        ]}"""
    )
    private val devices = arr("""[{"id":"d1","area_id":"living","name":"Hub"},{"id":"d2","area_id":null}]""")
    private val areas = arr(
        """[{"area_id":"living","name":"Living room","icon":"mdi:sofa","floor_id":null},
            {"area_id":"kitchen","name":"Kitchen","icon":null}]"""
    )

    @Test
    fun `an entity is in its own area, or else in its device's`() {
        val registry = HaRegistry.parse(entities, devices, areas)
        assertEquals("living", registry.entities.getValue("light.lamp").areaId)
        assertEquals("kitchen", registry.entities.getValue("sensor.t").areaId)
        assertEquals(null, registry.entities.getValue("light.alone").areaId)
        assertEquals(setOf("light.lamp", "sensor.rssi", "switch.hidden"), registry.entitiesIn("living").toSet())
    }

    @Test
    fun `categories and hidden entities are still marked`() {
        val registry = HaRegistry.parse(entities, devices, areas)
        assertEquals("diagnostic", registry.entities.getValue("sensor.rssi").category)
        assertTrue(registry.entities.getValue("switch.hidden").secondary)
    }

    @Test
    fun `areas keep HA's order, with an icon only when it is an mdi one`() {
        assertEquals(
            listOf(Area("living", "Living room", "mdi:sofa"), Area("kitchen", "Kitchen", null)),
            HaRegistry.parse(entities, devices, areas).areas,
        )
    }

    @Test
    fun `an area brings the sensors HA shows its temperature and humidity with`() {
        val withSensors = arr(
            """[{"area_id":"living","name":"Living room","temperature_entity_id":"sensor.t","humidity_entity_id":null}]"""
        )
        assertEquals(
            listOf(Area("living", "Living room", temperatureSensor = "sensor.t", humiditySensor = null)),
            HaRegistry.parse(entities, devices, withSensors).areas,
        )
    }

    @Test
    fun `without devices and areas there are entities but no areas`() {
        val registry = HaRegistry.parse(entities, null, null)
        assertEquals(5, registry.entities.size)
        assertEquals(emptyList<Area>(), registry.areas)
        assertEquals(listOf("switch.hidden"), registry.entitiesIn("living"))
    }
}
