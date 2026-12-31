package io.github.kopecmi8.hasstiles.widget

import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.WidgetItem
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

/** An attribute shown instead of an entity's state, or with it: its value, its unit, and which there are to pick. */
class AttributeTextTest {

    /** String resources come back as their names. */
    private val names: Map<Int, String> = R.string::class.java.fields.associate { it.getInt(null) to it.name }
    private val str: (Int) -> String = { names.getValue(it) }

    private val defaultLocale = Locale.getDefault()
    private val defaultZone = TimeZone.getDefault()

    @Before
    fun setUp() {
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Prague"))
    }

    @After
    fun tearDown() {
        Locale.setDefault(defaultLocale)
        TimeZone.setDefault(defaultZone)
    }

    private fun entity(id: String, state: String, attributes: String = "{}") =
        EntityState(id, state, HaJson.parseToJsonElement(attributes) as JsonObject)

    private fun value(id: String, attribute: String, json: String, state: String = "on") =
        AttributeText.text(entity(id, state, """{"$attribute": $json}"""), attribute, str)

    /** What the item shows for its state, set to show [content]. */
    private fun shown(s: EntityState, vararg content: String) =
        EntityPresenter.present(WidgetItem(s.entityId, stateContent = content.toList()), s, str).stateText

    private val heating = entity("climate.x", "heat", """{"hvac_action": "heating", "current_temperature": 20.5, "temperature": 21}""")

    @Test
    fun `an attribute alone, or after the state`() {
        assertEquals("21°", shown(heating, "temperature"))
        assertEquals("state_heat · 21°", shown(heating, "state", "temperature"))
        assertEquals("state_heating · 21°", shown(heating, "hvac_action", "temperature"))
        // In Home Assistant's unit once it is known.
        assertEquals("state_heat · 21 °C", shown(heating.copy(temperatureUnit = "°C"), "state", "temperature"))
    }

    @Test
    fun `a thermostat's mode and what it does now aren't the same twice`() {
        assertEquals("state_heat · state_heating", shown(heating, "state", "hvac_action"))
        assertEquals("state_heat · state_heating · 21° · 20.5°", shown(heating, "state", "hvac_action", "temperature", "current_temperature"))
        assertEquals("state_off", shown(entity("climate.x", "off", """{"hvac_action": "off"}"""), "state", "hvac_action"))
        // Different in Home Assistant, the same in words.
        assertEquals("state_dry", shown(entity("climate.x", "dry", """{"hvac_action": "drying"}"""), "state", "hvac_action"))
        // Two attributes that happen to be equal are still two.
        assertEquals("20° · 20°", shown(entity("climate.x", "heat", """{"temperature": 20, "current_temperature": 20}"""), "temperature", "current_temperature"))
    }

    @Test
    fun `a humidifier's mode and what it does are in words`() {
        val s = entity("humidifier.x", "on", """{"humidity": 50, "mode": "sleep", "action": "drying"}""")
        assertEquals("state_dehumidifying · humidifier_mode_sleep", shown(s, "action", "mode"))
        // A mode of the integration's own.
        assertEquals("Super dry", value("humidifier.x", "mode", "\"super_dry\""))
        assertEquals("state_off", shown(entity("humidifier.x", "off", """{"action": "off"}"""), "state", "action"))
        // Just switched from the app, with the action from before.
        assertEquals("state_off", shown(entity("humidifier.x", "off", """{"action": "humidifying"}"""), "state", "action"))
        assertEquals("state_on", shown(entity("humidifier.x", "on", """{"action": "off"}"""), "action"))
        assertEquals(listOf("humidity", "mode", "action"), AttributeText.choices("humidifier.x", s))
        assertEquals("attribute_mode", AttributeText.name("humidifier.x", "mode", str))
        // Under this key others have something else, such as a remote's pressed button.
        assertEquals("Action", AttributeText.name("sensor.x", "action", str))
        assertEquals("sleep", value("sensor.x", "action", "\"sleep\""))
    }

    @Test
    fun `without a setting the state is as before`() {
        assertEquals("state_heating · 20.5°", EntityPresenter.present(WidgetItem("climate.x"), heating, str).stateText)
        assertEquals("state_heating · 20.5°", shown(heating))
    }

    @Test
    fun `the state comes without the attribute it has by default`() {
        assertEquals("state_on · 78 %", shown(entity("light.x", "on", """{"brightness": 200}"""), "state", "brightness"))
        assertEquals("state_on · 40 %", shown(entity("fan.x", "on", """{"percentage": 40}"""), "state", "percentage"))
        assertEquals("state_open · 40 %", shown(entity("cover.x", "open", """{"current_position": 40}"""), "state", "current_position"))
        assertEquals(
            "state_playing · 30 %",
            shown(entity("media_player.x", "playing", """{"media_title": "News", "volume_level": 0.3}"""), "state", "volume_level"),
        )
    }

    @Test
    fun `the state alone never says what an attribute does`() {
        val attributes = """{"brightness": 200, "percentage": 40, "hvac_action": "heating", "current_temperature": 20.5, "current_position": 40,
            "media_title": "News", "temperature": 3.4}"""
        listOf("light" to "on", "fan" to "on", "climate" to "heat", "cover" to "open", "valve" to "open", "media_player" to "playing", "weather" to "rainy")
            .forEach { (domain, state) ->
                val s = entity("$domain.x", state, attributes)
                val alone = shown(s, "state")
                assertNotEquals(domain, EntityPresenter.stateText(s, str), alone)
                AttributeText.choices(s.entityId, s).forEach { assertNotEquals("$domain $it", AttributeText.text(s, it, str), alone) }
            }
    }

    @Test
    fun `an attribute called state is not to pick, it would be taken for the state`() {
        assertEquals(listOf("battery"), AttributeText.choices("sensor.x", entity("sensor.x", "on", """{"state": "ok", "battery": 80}""")))
    }

    @Test
    fun `an attribute without a value now leaves the state`() {
        val off = entity("light.x", "off", """{"brightness": null}""")
        assertEquals("state_off", shown(off, "brightness"))
        assertEquals("state_off", shown(off, "state", "brightness"))
        assertEquals("state_heating · 20.5°", shown(heating, "gone"))
    }

    @Test
    fun `a light switched off from the widget doesn't go on showing its brightness`() {
        assertEquals("state_off", shown(entity("light.x", "off", """{"brightness": 200}"""), "brightness"))
    }

    @Test
    fun `an unavailable entity says so`() {
        assertEquals("state_unavailable", shown(entity("sensor.x", "unavailable", """{"battery": 80}"""), "battery"))
    }

    @Test
    fun `an entity Home Assistant no longer has says so, not its attribute`() {
        val item = WidgetItem("climate.x", stateContent = listOf("temperature"))
        assertEquals("state_missing", EntityPresenter.present(item, null, str, missing = true).stateText)
        assertEquals("state_loading", EntityPresenter.present(item, null, str).stateText)
    }

    @Test
    fun `icon, color and tap still follow the state`() {
        val light = entity("light.x", "on", """{"brightness": 200}""")
        val plain = EntityPresenter.present(WidgetItem("light.x"), light, str)
        val set = EntityPresenter.present(WidgetItem("light.x", stateContent = listOf("brightness")), light, str)
        assertEquals(plain.copy(stateText = "78 %"), set)
    }

    @Test
    fun `known attributes have their unit`() {
        assertEquals("1 %", value("light.x", "brightness", "1"))
        assertEquals("100 %", value("light.x", "brightness", "255"))
        assertEquals("2,700 K", value("light.x", "color_temp_kelvin", "2700"))
        assertEquals("44 %", value("climate.x", "current_humidity", "44"))
        assertEquals("85 %", value("vacuum.x", "battery_level", "85"))
        assertEquals("85 %", value("device_tracker.x", "battery", "\"85\""))
        assertEquals("12.5°", value("sun.sun", "elevation", "12.46"))
    }

    @Test
    fun `weather has its own units`() {
        val weather = entity(
            "weather.x", "sunny",
            """{"temperature": 3.4, "temperature_unit": "°C", "humidity": 81, "pressure": 1013, "pressure_unit": "hPa", "wind_speed": 7.2}""",
        )
        assertEquals("weather_sunny · 3.4 °C · 81 %", shown(weather, "state", "temperature", "humidity"))
        assertEquals("1,013 hPa", shown(weather, "pressure"))
        assertEquals("7.2", shown(weather, "wind_speed"))
    }

    @Test
    fun `other values are shown as they are, or in words`() {
        assertEquals("3.14", value("sensor.x", "ratio", "3.14159"))
        assertEquals("value_yes", value("sensor.x", "charging", "true"))
        assertEquals("value_no", value("sensor.x", "charging", "false"))
        assertEquals("state_heating", value("climate.x", "hvac_action", "\"heating\""))
        assertEquals("eco", value("climate.x", "preset_mode", "\"eco\""))
        assertEquals("home", value("media_player.x", "media_title", "\"home\""))
        assertNull(value("sensor.x", "note", "\" \""))
        assertNull(value("climate.x", "hvac_modes", "[\"off\"]"))
    }

    @Test
    fun `times are in the phone's time zone`() {
        // Newer JDKs put a narrow no-break space before AM.
        fun time(json: String) = value("sun.sun", "next_rising", json)?.replace('\u202f', ' ')
        assertEquals("12/24/26, 7:56 AM", time("\"2026-12-24T06:56:00+00:00\""))
        assertEquals("12/24/26, 6:56 AM", time("\"2026-12-24T06:56:00\""))
        assertEquals("12/24/26", time("\"2026-12-24\""))
        assertEquals("2026-12-24 or so", time("\"2026-12-24 or so\""))
    }

    @Test
    fun `the common attributes come first, what an entity is or can do isn't offered`() {
        val light = entity(
            "light.x", "off",
            """{"friendly_name": "Lamp", "supported_features": 0, "supported_color_modes": ["brightness"], "min_color_temp_kelvin": 2000,
                "a_note": "x", "brightness": null}""",
        )
        assertEquals(listOf("brightness", "a_note"), AttributeText.choices("light.x", light))
        assertTrue(AttributeText.choices("switch.x", entity("switch.x", "on", """{"friendly_name": "Plug", "icon": "mdi:power"}""")).isEmpty())
    }

    @Test
    fun `an entity whose attributes aren't known offers the common ones`() {
        assertTrue("brightness" in AttributeText.choices("light.x", null))
        assertTrue("volume_level" in AttributeText.choices("media_player.x", entity("media_player.x", "off")))
        assertFalse("brightness" in AttributeText.choices("light.x", entity("light.x", "on")))
    }

    @Test
    fun `an attribute is called by its name in words`() {
        assertEquals("attribute_target_temperature", AttributeText.name("climate.x", "temperature", str))
        assertEquals("attribute_temperature", AttributeText.name("weather.x", "temperature", str))
        assertEquals("Link quality", AttributeText.name("sensor.x", "link_quality", str))
    }
}
