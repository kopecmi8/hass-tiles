package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.ha.Area
import io.github.kopecmi8.hasstiles.ha.Registry
import io.github.kopecmi8.hasstiles.ha.RegistryInfo
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class EntityFilterTest {

    private val all = listOf("light.a", "light.b", "switch.a", "sensor.a", "automation.x", "sun.sun")
        .map { EntityState(it, "on", JsonObject(emptyMap())) }
    private val registry = Registry(
        mapOf(
            "light.a" to RegistryInfo(null, false, areaId = "living"),
            "light.b" to RegistryInfo(null, false, areaId = "kitchen"),
            "switch.a" to RegistryInfo(null, false, areaId = "living"),
            "sensor.a" to RegistryInfo(null, false, areaId = "living"),
            "automation.x" to RegistryInfo(null, false),
        ),
        listOf(Area("living", "Living room"), Area("kitchen", "Kitchen")),
    )

    private fun ids(filter: EntityFilter, query: String = "") =
        rankCandidates(searchEntries(all, registry), query, registry, filter).map { it.entityId }.toSet()

    @Test
    fun `a type and an area narrow the list, alone, together and with a search`() {
        assertEquals(6, ids(EntityFilter()).size)
        assertEquals(setOf("light.a", "light.b"), ids(EntityFilter(EntityType.LIGHTS)))
        assertEquals(setOf("light.a", "switch.a", "sensor.a"), ids(EntityFilter(area = "living")))
        assertEquals(setOf("light.a"), ids(EntityFilter(EntityType.LIGHTS, "living")))
        assertEquals(setOf("switch.a"), ids(EntityFilter(area = "living"), "switch"))
        assertEquals(setOf("sun.sun"), ids(EntityFilter(EntityType.OTHER)))
    }

    @Test
    fun `no area has the entities without one, also those not in the registry`() {
        assertEquals(setOf("automation.x", "sun.sun"), ids(EntityFilter(area = EntityFilter.NO_AREA)))
    }

    @Test
    fun `an area the registry doesn't have doesn't empty the list`() {
        val filter = EntityFilter(EntityType.LIGHTS, "attic")
        assertEquals(EntityFilter(EntityType.LIGHTS), filter.knownIn(registry))
        assertEquals(EntityFilter(), EntityFilter(area = EntityFilter.NO_AREA).knownIn(Registry(emptyMap())))
        assertEquals(EntityFilter(area = EntityFilter.NO_AREA), EntityFilter(area = EntityFilter.NO_AREA).knownIn(registry))
        assertEquals(EntityFilter(area = "living"), EntityFilter(area = "living").knownIn(registry))
    }

    @Test
    fun `every domain has one type`() {
        val domains = EntityType.entries.flatMap { it.domains.toList() }
        assertEquals(domains.distinct(), domains)
    }
}
