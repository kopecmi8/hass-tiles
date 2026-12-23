package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ServerSettings
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.SaverScope
import org.junit.Test

class VisibilityChoicesTest {

    private fun named(id: String, name: String, state: String = "zoning") =
        EntityState(id, state, buildJsonObject { put("friendly_name", name) })

    @Test
    fun `a person offers home, away and the zones, but not the home zone again`() {
        val michal = EntityState("person.michal", "not_home")
        val all = listOf(michal, named("zone.home", "Home"), named("zone.work", "Work"), named("zone.gym", "Gym"))
        assertEquals(listOf("not_home", "home", "Gym", "Work", "unavailable"), stateChoices(michal, michal.entityId, all))
    }

    @Test
    fun `a select offers its options`() {
        val mode = EntityState("input_select.mode", "Day", buildJsonObject { putJsonArray("options") { add("Day"); add("Night"); add("Away") } })
        assertEquals(listOf("Day", "Night", "Away", "unavailable"), stateChoices(mode, mode.entityId, emptyList()))
    }

    @Test
    fun `an entity not known yet still offers its domain's states`() {
        assertEquals(listOf("on", "off", "unavailable"), stateChoices(null, "binary_sensor.door", emptyList()))
    }

    @Test
    fun `attributes that say nothing are left out`() {
        val climate = EntityState(
            "climate.living", "heat",
            buildJsonObject {
                put("friendly_name", "Living room")
                put("hvac_action", "heating")
                put("preset_mode", "eco")
                putJsonArray("preset_modes") { add("eco"); add("comfort") }
                put("supported_features", 17)
                put("min_temp", 7)
                put("target_temp_step", 0.5)
            },
        )
        assertEquals(listOf("hvac_action", "preset_mode"), attributeChoices(climate))
        assertEquals(listOf("eco", "comfort"), attributeValueChoices(climate, "preset_mode"))
        assertEquals(
            listOf("heating", "off", "idle", "cooling", "drying", "fan", "preheating", "defrosting"),
            attributeValueChoices(climate, "hvac_action"),
        )
    }

    @Test
    fun `people come first when picking an entity`() {
        val all = listOf(named("light.michal_lamp", "Michal lamp", "on"), named("person.michal", "Michal", "home"))
        assertEquals(listOf("person.michal", "light.michal_lamp"), conditionCandidates(all, "michal").map { it.entityId })
    }

    @Test
    fun `buttons, scenes and events aren't offered, scripts and dates are`() {
        val all = listOf(
            named("input_button.doorbell", "Doorbell button", "2026-12-23T10:00:00+00:00"),
            named("button.restart", "Restart", "2026-12-23T10:00:00+00:00"),
            named("scene.evening", "Evening", "2026-12-23T10:00:00+00:00"),
            named("event.doorbell", "Doorbell", "2026-12-23T10:00:00+00:00"),
            named("image.doorbell", "Doorbell snapshot", "2026-12-23T10:00:00+00:00"),
            named("script.goodnight", "Goodnight", "off"),
            named("input_datetime.wake_up", "Wake up", "07:00:00"),
        )
        assertEquals(listOf("script.goodnight", "input_datetime.wake_up"), conditionCandidates(all, "").map { it.entityId })
    }

    @Test
    fun `home or away is offered only with two different addresses`() {
        assertFalse(offersConnection(ServerSettings(homeUrl = "", token = "t")))
        assertTrue(offersConnection(ServerSettings(homeUrl = "http://192.168.1.5:8123", remoteUrl = "https://x.ui.nabu.casa", token = "t")))
        assertFalse(offersConnection(ServerSettings(homeUrl = "https://ha.example.com", remoteUrl = "https://ha.example.com", token = "t")))
    }


    @Test
    fun `every entity is offered, not just the first few`() {
        val all = (1..300).map { named("sensor.s$it", "Sensor $it", "1") }
        assertEquals(300, conditionCandidates(all, "").size)
    }

    @Test
    fun `values all cleared stay cleared when the dialog is restored`() {
        val saved = with(StringListSaver) { SaverScope { true }.save(mutableStateListOf()) }
        assertEquals(emptyList<String>(), saved?.let { StringListSaver.restore(it) }?.toList())
    }

    @Test
    fun `a value typed as the widget shows it is the value it stands for, an exact one first`() {
        val names = mapOf("on" to "Open", "off" to "Closed", "standby" to "Off")
        val label = { v: String -> names.getValue(v) }
        assertEquals("on", typedValue(" open ", listOf("on", "off"), label))
        // "Off" is off itself, not standby that reads the same.
        assertEquals("off", typedValue("Off", listOf("standby", "off")) { "Off" })
        assertEquals("Ajar", typedValue("Ajar", listOf("on", "off"), label))
    }

    @Test
    fun `values that would read the same say which they are`() {
        val labels = valueLabels(listOf("off", "standby", "on")) { mapOf("off" to "Off", "standby" to "Off", "on" to "On").getValue(it) }
        assertEquals(mapOf("off" to "Off", "standby" to "Off (standby)", "on" to "On"), labels)
    }
}
