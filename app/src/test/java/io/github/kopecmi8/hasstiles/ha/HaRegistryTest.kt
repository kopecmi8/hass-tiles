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
    fun `an entity of a part of a device is in the part's area, or else in the whole device's`() {
        val parts = arr(
            """[{"id":"strip","area_id":"living"},
                {"id":"d1","area_id":null,"parent_device_id":"strip"},
                {"id":"d2","area_id":"kitchen","parent_device_id":"strip"},
                {"id":"d3","area_id":null,"parent_device_id":"gone"}]"""
        )
        val sockets = obj("""{"entities":[{"ei":"switch.a","di":"d1"},{"ei":"switch.b","di":"d2"},{"ei":"switch.c","di":"d3"}]}""")
        assertEquals(
            listOf("living", "kitchen", null),
            HaRegistry.parse(sockets, parts, areas).entities.values.map { it.areaId },
        )
    }

    @Test
    fun `a robot's battery sensors are told by their class, the user's before the integration's`() {
        val entries = obj(
            """{"sensor.garden_error":{"original_device_class":"enum"},"sensor.gone":null,
                "sensor.garden_old":{"device_class":"power","original_device_class":"battery"},
                "binary_sensor.garden_low":{"device_class":null,"original_device_class":"battery"},
                "sensor.renamed":{"device_class":null,"original_device_class":"battery"},
                "binary_sensor.plugged":{"original_device_class":"battery_charging"}}"""
        )
        assertEquals(BatteryEntities("sensor.renamed", "binary_sensor.plugged"), HaRegistry.parseBatteryEntities(entries))
        assertEquals(BatteryEntities(null, null), HaRegistry.parseBatteryEntities(obj("{}")))
    }

    @Test
    fun `the same device's other entities, diagnostic and in another area too`() {
        val registry = HaRegistry.parse(entities, devices, areas)
        assertEquals(setOf("sensor.t", "sensor.rssi"), registry.sameDevice("light.lamp").toSet())
        assertEquals(emptyList<String>(), registry.sameDevice("light.alone"))
        assertEquals(emptyList<String>(), registry.sameDevice("light.unknown"))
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

    private val homeAreas = arr(
        """[{"area_id":"hallway","name":"Hallway","icon":null},
            {"area_id":"kitchen","name":"Kitchen","icon":"mdi:stove"},
            {"area_id":"living","name":"Living room","icon":"mdi:sofa"},
            {"area_id":"bedroom","name":"Bedroom","icon":null}]"""
    )

    @Test
    fun `a vacuum cleans the areas its segments are mapped to, in HA's area order`() {
        val entry = obj(
            """{"entity_id":"vacuum.robert","options":{"conversation":{"should_expose":true},
                "vacuum":{"area_mapping":{"living":["1"],"bedroom":["3","4"],"kitchen":["2"],"hallway":[]},
                "last_seen_segments":[{"id":"1","name":"Living"}]}}}"""
        )
        val areas = HaRegistry.parseVacuumAreas(entry, homeAreas)
        assertTrue(areas.configured)
        // The hallway has no segment, so the vacuum can't clean it.
        assertEquals(listOf("kitchen", "living", "bedroom"), areas.mapped.map { it.id })
        assertEquals("mdi:stove", areas.mapped.first().icon)
    }

    @Test
    fun `an area mapped but since removed from HA is left out`() {
        val entry = obj("""{"options":{"vacuum":{"area_mapping":{"garage":["9"],"kitchen":["2"]}}}}""")
        assertEquals(listOf("kitchen"), HaRegistry.parseVacuumAreas(entry, homeAreas).mapped.map { it.id })
    }

    @Test
    fun `a vacuum without an area mapping is not set up yet`() {
        val notMapped = HaRegistry.parseVacuumAreas(obj("""{"options":{"conversation":{}}}"""), homeAreas)
        assertEquals(VacuumAreas(emptyList(), configured = false), notMapped)
        // Not in the entity registry at all: the same.
        assertEquals(notMapped, HaRegistry.parseVacuumAreas(obj("{}"), homeAreas))
    }

    @Test
    fun `an empty mapping, or segments that aren't a list, leave nothing to clean`() {
        val empty = HaRegistry.parseVacuumAreas(obj("""{"options":{"vacuum":{"area_mapping":{}}}}"""), homeAreas)
        assertEquals(VacuumAreas(emptyList(), configured = true), empty)
        val odd = HaRegistry.parseVacuumAreas(obj("""{"options":{"vacuum":{"area_mapping":{"kitchen":"2","living":["1"]}}}}"""), homeAreas)
        assertEquals(listOf("living"), odd.mapped.map { it.id })
    }

    @Test
    fun `only a vacuum HA doesn't know counts as not mapped, other errors as not read`() {
        val areas = Answer(homeAreas)
        assertEquals(
            VacuumAreas(emptyList(), configured = false),
            HaRegistry.vacuumAreasFrom(Answer(null, "not_found"), areas),
        )
        assertEquals(null, HaRegistry.vacuumAreasFrom(Answer(null, "unknown_error"), areas))
        // The connection dropped before the answer came.
        assertEquals(null, HaRegistry.vacuumAreasFrom(null, areas))
        assertEquals(null, HaRegistry.vacuumAreasFrom(Answer(obj("""{"options":{}}""")), null))
        assertEquals(
            listOf("kitchen"),
            HaRegistry.vacuumAreasFrom(Answer(obj("""{"options":{"vacuum":{"area_mapping":{"kitchen":["2"]}}}}""")), areas)?.mapped?.map { it.id },
        )
    }
}
