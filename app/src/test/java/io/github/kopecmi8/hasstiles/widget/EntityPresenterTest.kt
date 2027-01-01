package io.github.kopecmi8.hasstiles.widget

import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.TapMode
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.widget.EntityPresenter.AMBER
import io.github.kopecmi8.hasstiles.widget.EntityPresenter.DEEP_ORANGE
import io.github.kopecmi8.hasstiles.widget.EntityPresenter.GRAY
import io.github.kopecmi8.hasstiles.widget.EntityPresenter.GREEN
import io.github.kopecmi8.hasstiles.widget.EntityPresenter.ORANGE
import io.github.kopecmi8.hasstiles.widget.EntityPresenter.RED
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

class EntityPresenterTest {

    /** String resources come back as their names, so "state_on · 50 %" reads like the resource used. */
    private val names: Map<Int, String> = R.string::class.java.fields.associate { it.getInt(null) to it.name }
    private val str: (Int) -> String = { names.getValue(it) }

    private val defaultLocale = Locale.getDefault()

    @Before
    fun setUp() = Locale.setDefault(Locale.US)

    @After
    fun tearDown() = Locale.setDefault(defaultLocale)

    private fun entity(id: String, state: String, attributes: String = "{}") =
        EntityState(id, state, HaJson.parseToJsonElement(attributes) as JsonObject)

    private fun present(s: EntityState?, item: WidgetItem = WidgetItem(s?.entityId ?: "light.x")) =
        EntityPresenter.present(item, s, str)

    private fun text(id: String, state: String, attributes: String = "{}") =
        EntityPresenter.stateText(entity(id, state, attributes), str)

    @Test
    fun `an entity without a state is loading, or missing from Home Assistant`() {
        val item = WidgetItem("light.x", icon = "mdi:lamp")
        val loading = EntityPresenter.present(item, null, str)
        assertEquals("state_loading", loading.stateText)
        assertEquals("lamp", loading.icon)

        val missing = EntityPresenter.present(item, null, str, missing = true)
        assertEquals("state_missing", missing.stateText)
        assertEquals("alert-circle-outline", missing.icon)
        assertEquals(TapAction.OpenApp, missing.tap)
    }

    // ---- the color picked for an item ----

    @Test
    fun `the picked color shows while the entity is on, and what is off or unavailable stays gray`() {
        val plug = WidgetItem("switch.pump", color = "teal")
        val on = present(entity("switch.pump", "on"), plug)
        assertEquals(TileColor.TEAL.argb, on.color)
        assertTrue(on.highlight)
        assertEquals(GRAY, present(entity("switch.pump", "off"), plug).color)
        assertEquals(GRAY, present(entity("switch.pump", "unavailable"), plug).color)
        // A color of a later version: the entity's own.
        assertEquals(EntityPresenter.BLUE, present(entity("switch.pump", "on"), plug.copy(color = "magenta")).color)
    }

    @Test
    fun `a warning stays red, but a light shining red has the picked color`() {
        val battery = """{"device_class":"battery"}"""
        val sensor = WidgetItem("sensor.battery", color = "purple")
        assertEquals(RED, present(entity("sensor.battery", "12", battery), sensor).color)
        assertEquals(TileColor.PURPLE.argb, present(entity("sensor.battery", "90", battery), sensor).color)
        val lock = WidgetItem("lock.door", color = "blue")
        assertEquals(RED, present(entity("lock.door", "unlocked"), lock).color)
        assertEquals(TileColor.BLUE.argb, present(entity("lock.door", "locked"), lock).color)
        val light = entity("light.x", "on", """{"rgb_color":[244,67,54]}""")
        assertEquals(RED, present(light).color)
        assertEquals(GREEN, present(light, WidgetItem("light.x", color = "green")).color)
    }

    // ---- what a tap does ----

    private fun tap(id: String, state: String) = EntityPresenter.tapAction(entity(id, state))

    @Test
    fun `switchable things toggle and show the opposite state at once`() {
        listOf("light", "switch", "fan", "input_boolean", "automation", "humidifier", "siren").forEach { domain ->
            assertEquals(TapAction.Service(domain, "toggle", "off"), tap("$domain.x", "on"))
            assertEquals(TapAction.Service(domain, "toggle", "on"), tap("$domain.x", "off"))
        }
    }

    @Test
    fun `no state is guessed when the current one is neither on nor off`() {
        assertEquals(TapAction.Service("light", "toggle", null), tap("light.x", "unknown"))
        assertEquals(TapAction.Service("valve", "toggle", null), tap("valve.x", "opening"))
    }

    @Test
    fun `other quick actions`() {
        assertEquals(TapAction.Service("valve", "toggle", "closed"), tap("valve.x", "open"))
        assertEquals(TapAction.Service("valve", "toggle", "open"), tap("valve.x", "closed"))
        assertEquals(TapAction.Service("cover", "toggle"), tap("cover.x", "open"))
        assertEquals(TapAction.Service("media_player", "media_play_pause"), tap("media_player.x", "playing"))
        assertEquals(TapAction.Service("scene", "turn_on"), tap("scene.x", "scening"))
        assertEquals(TapAction.Service("script", "toggle"), tap("script.x", "off"))
        assertEquals(TapAction.Service("button", "press"), tap("button.x", "unknown"))
        assertEquals(TapAction.Service("input_button", "press"), tap("input_button.x", "unknown"))
    }

    @Test
    fun `alarms and climate never act on one tap`() {
        listOf("alarm_control_panel", "climate", "water_heater").forEach { domain ->
            assertEquals(domain, TapAction.OpenApp, tap("$domain.x", "idle"))
            assertFalse(domain, EntityPresenter.hasQuickAction("$domain.x"))
        }
        assertEquals(TapAction.OpenApp, tap("alarm_control_panel.home", "armed_away"))
    }

    @Test
    fun `a lock's quick action locks it, or unlocks it when it is locked`() {
        assertEquals(TapAction.Service("lock", "unlock", optimisticState = "unlocking"), tap("lock.front_door", "locked"))
        listOf("unlocked", "open", "jammed").forEach {
            assertEquals(it, TapAction.Service("lock", "lock", optimisticState = "locking"), tap("lock.front_door", it))
        }
        // On its way, or not known: a tap must not send it the wrong way, nor from another entity's tile.
        listOf("locking", "unlocking", "opening", "unknown", "unavailable").forEach {
            assertEquals(it, TapAction.OpenApp, present(entity("lock.front_door", it)).tap)
            assertEquals(it, null, EntityPresenter.quickActionOf("lock.front_door", entity("lock.front_door", it)))
        }
    }

    @Test
    fun `a robot starts or goes on, pauses at work, and otherwise opens its controls`() {
        fun service(id: String, state: String, features: Int) =
            (EntityPresenter.tapAction(entity(id, state, """{"supported_features": $features}""")) as? TapAction.Service)
                ?.also { assertEquals(id.substringBefore('.'), it.domain); assertEquals(null, it.optimisticState) }?.service
        val vacuum = 4 or 16 or 4096 or 8192
        listOf("docked", "idle", "paused").forEach {
            assertEquals(it, "start", service("vacuum.x", it, vacuum))
            assertEquals(it, "start_mowing", service("lawn_mower.x", it, 7))
            // An old vacuum with one command for both: a second tap would undo the first.
            assertEquals(it, null, service("vacuum.x", it, 4))
        }
        assertEquals("pause", service("vacuum.x", "cleaning", vacuum))
        assertEquals("pause", service("lawn_mower.x", "mowing", 7))
        listOf("returning", "error", "unknown", "unavailable").forEach {
            assertEquals(it, null, service("vacuum.x", it, vacuum))
            assertEquals(it, null, service("lawn_mower.x", it, 7))
        }
        // Many vacuums can't pause, only stop (13368 is a real one's).
        assertEquals("stop", service("vacuum.x", "cleaning", 13368))
        assertEquals("start", service("vacuum.x", "paused", 13368))
        assertEquals("stop", service("lawn_mower.x", "mowing", 1 or 8))
        // One that can do neither isn't started again.
        assertEquals(null, service("vacuum.x", "cleaning", 8192))
        assertEquals(null, service("lawn_mower.x", "mowing", 1))
        assertEquals(null, service("lawn_mower.x", "docked", 4))
    }

    @Test
    fun `an entity offers a quick action exactly when a tap has one`() {
        listOf(
            "light", "switch", "fan", "input_boolean", "automation", "humidifier", "siren", "cover", "valve",
            "media_player", "scene", "script", "button", "input_button", "lock", "alarm_control_panel", "climate",
            "water_heater", "vacuum", "lawn_mower", "sensor", "binary_sensor", "person", "device_tracker", "number",
            "input_number", "select", "input_select", "weather", "sun", "camera", "update", "event", "counter",
        ).forEach { domain ->
            // Robots only do what they say they support.
            val acts = EntityPresenter.tapAction(entity("$domain.x", "idle", """{"supported_features": 8197}""")) is TapAction.Service
            assertEquals(domain, acts, EntityPresenter.hasQuickAction("$domain.x"))
        }
    }

    @Test
    fun `an unavailable entity only opens the app`() {
        listOf("unavailable", "unknown").forEach {
            val p = present(entity("light.x", it))
            assertEquals(TapAction.OpenApp, p.tap)
            assertFalse(p.active)
            assertEquals(GRAY, p.color)
        }
    }

    @Test
    fun `a button or scene never used yet still presses or runs`() {
        // Their state is when they were last used, unknown until the first time.
        assertEquals(TapAction.Service("input_button", "press"), present(entity("input_button.x", "unknown")).tap)
        assertEquals(TapAction.Service("button", "press"), present(entity("button.x", "unknown")).tap)
        assertEquals(TapAction.Service("scene", "turn_on"), present(entity("scene.x", "unknown")).tap)
        assertEquals("state_press", text("input_button.x", "unknown"))
        assertEquals("state_scene", text("scene.x", "unknown"))
        assertEquals(TapAction.OpenApp, present(entity("input_button.x", "unavailable")).tap)
        assertEquals("state_unavailable", text("button.x", "unavailable"))
    }

    @Test
    fun `a chip taps quickly and a tile opens controls unless set otherwise`() {
        assertEquals(TapMode.QUICK, WidgetItem("light.x", style = ItemStyle.CHIP).tapMode)
        assertEquals(TapMode.CONTROLS, WidgetItem("light.x").tapMode)
        assertEquals(TapMode.QUICK, WidgetItem("light.x", tap = TapMode.QUICK).tapMode)
        assertEquals(TapMode.CONTROLS, WidgetItem("light.x", style = ItemStyle.CHIP, tap = TapMode.CONTROLS).tapMode)
    }

    // ---- name, icon and color ----

    @Test
    fun `an entity not loaded yet shows a placeholder`() {
        val p = present(null, WidgetItem("light.x", icon = "mdi:sofa"))
        assertEquals("light.x", p.name)
        assertEquals("state_loading", p.stateText)
        assertEquals("sofa", p.icon)
        assertEquals(TapAction.OpenApp, p.tap)
        assertEquals("help-circle-outline", present(null).icon)
    }

    @Test
    fun `a mower is green while it is out, gray at home and red in an error`() {
        listOf("mowing", "paused", "returning").forEach {
            val p = present(entity("lawn_mower.x", it))
            assertEquals(it, "robot-mower", p.icon)
            assertEquals(it, EntityPresenter.GREEN, p.color)
            assertTrue(it, p.highlight)
        }
        listOf("docked", "idle").forEach { assertEquals(it, GRAY, present(entity("lawn_mower.x", it)).color) }
        listOf("lawn_mower.x", "vacuum.x").forEach {
            val stuck = present(entity(it, "error"))
            assertEquals(it, EntityPresenter.RED, stuck.color)
            assertTrue(it, stuck.highlight)
        }
        assertEquals("state_mowing", text("lawn_mower.x", "mowing"))
    }

    @Test
    fun `the name set on the widget wins unless blank`() {
        val s = entity("light.x", "on", """{"friendly_name": "Kitchen"}""")
        assertEquals("Mine", present(s, WidgetItem("light.x", name = "Mine")).name)
        assertEquals("Kitchen", present(s, WidgetItem("light.x", name = " ")).name)
        assertEquals("light.y", present(entity("light.y", "on")).name)
    }

    @Test
    fun `icons come from the widget, then from Home Assistant, then by domain`() {
        val s = entity("light.x", "on", """{"icon": "mdi:ceiling-light"}""")
        assertEquals("sofa", present(s, WidgetItem("light.x", icon = "mdi:sofa")).icon)
        assertEquals("ceiling-light", present(s, WidgetItem("light.x", icon = WidgetItem.NO_ICON)).icon)
        assertEquals("ceiling-light", present(s).icon)
        assertEquals("lightbulb", present(entity("light.x", "on", """{"icon": "hass:ceiling-light"}""")).icon)
        assertEquals("lightbulb-off", present(entity("light.x", "off")).icon)
        assertEquals("door-open", present(entity("binary_sensor.x", "on", """{"device_class": "door"}""")).icon)
        assertEquals("lock", present(entity("lock.x", "locked")).icon)
        assertEquals("lock-open-variant", present(entity("lock.x", "unlocked")).icon)
    }

    @Test
    fun `a light shows its color unless it is nearly white`() {
        assertEquals(0xFFFF0000.toInt(), present(entity("light.x", "on", """{"rgb_color": [255, 0, 0]}""")).color)
        assertEquals(0xFF102030.toInt(), present(entity("light.x", "on", """{"rgb_color": [16, 32, 48]}""")).color)
        assertEquals(AMBER, present(entity("light.x", "on", """{"rgb_color": [255, 250, 240]}""")).color)
        assertEquals(AMBER, present(entity("light.x", "on", """{"rgb_color": [255, 0]}""")).color)
        assertEquals(AMBER, present(entity("light.x", "on")).color)
        assertEquals(GRAY, present(entity("light.x", "off", """{"rgb_color": [255, 0, 0]}""")).color)
    }

    @Test
    fun `a lock is green when locked and red otherwise`() {
        assertEquals(GREEN, present(entity("lock.x", "locked")).color)
        assertEquals(RED, present(entity("lock.x", "unlocked")).color)
        assertEquals(RED, present(entity("lock.x", "jammed")).color)
    }

    @Test
    fun `battery level colors`() {
        fun color(level: String) = present(entity("sensor.b", level, """{"device_class": "battery"}""")).color
        assertEquals(RED, color("20"))
        assertEquals(ORANGE, color("21"))
        assertEquals(ORANGE, color("50"))
        assertEquals(GREEN, color("51"))
        assertEquals(GREEN, color("charging"))
    }

    @Test
    fun `climate follows what it is doing`() {
        assertEquals(DEEP_ORANGE, present(entity("climate.x", "auto", """{"hvac_action": "heating"}""")).color)
        val off = present(entity("climate.x", "off"))
        assertEquals(GRAY, off.color)
        assertFalse(off.active)
    }

    @Test
    fun `only things switched on and alerts tint the tile`() {
        assertTrue(present(entity("light.x", "on")).highlight)
        assertFalse(present(entity("light.x", "off")).highlight)
        assertTrue(present(entity("binary_sensor.x", "on", """{"device_class": "door"}""")).highlight)
        assertFalse(present(entity("binary_sensor.x", "on", """{"device_class": "motion"}""")).highlight)
        assertFalse(present(entity("sensor.t", "21", """{"device_class": "temperature"}""")).highlight)
        assertFalse(present(entity("lock.x", "unlocked")).highlight)
    }

    // ---- state text ----

    @Test
    fun `unavailable and unknown in words`() {
        assertEquals("state_unavailable", text("sensor.x", "unavailable"))
        assertEquals("state_unknown", text("light.x", "unknown"))
    }

    @Test
    fun `lights and fans show how much`() {
        assertEquals("state_on · 50 %", text("light.x", "on", """{"brightness": 128}"""))
        assertEquals("state_on · 100 %", text("light.x", "on", """{"brightness": 255}"""))
        assertEquals("state_on", text("light.x", "on"))
        assertEquals("state_off", text("light.x", "off", """{"brightness": 128}"""))
        assertEquals("state_on · 33 %", text("fan.x", "on", """{"percentage": 33}"""))
    }

    @Test
    fun `climate shows what it is doing and the temperature`() {
        assertEquals("state_heating · 21.5°", text("climate.x", "heat", """{"hvac_action": "heating", "current_temperature": 21.46}"""))
        assertEquals("state_heat", text("climate.x", "heat"))
    }

    @Test
    fun `climate shows the unit Home Assistant uses, once it is known`() {
        val thermostat = entity("climate.x", "heat", """{"current_temperature": 21.46}""")
        assertEquals("state_heat · 21.5 °C", EntityPresenter.stateText(thermostat.copy(temperatureUnit = "°C"), str))
        assertEquals("state_heat · 21.5 °F", EntityPresenter.stateText(thermostat.copy(temperatureUnit = "°F"), str))
    }

    @Test
    fun `covers show a position only partway open`() {
        assertEquals("state_open · 40 %", text("cover.x", "open", """{"current_position": 40}"""))
        assertEquals("state_open", text("cover.x", "open", """{"current_position": 100}"""))
        assertEquals("state_closed", text("cover.x", "closed", """{"current_position": 0}"""))
        assertEquals("state_open · 25 %", text("valve.x", "open", """{"current_position": 25}"""))
    }

    @Test
    fun `sensors show their reading with the unit`() {
        assertEquals("21.5 °C", text("sensor.t", "21.456", """{"unit_of_measurement": "°C"}"""))
        assertEquals("1,235 W", text("sensor.p", "1234.5", """{"unit_of_measurement": "W"}"""))
        assertEquals("0.12", text("sensor.x", "0.123"))
        assertEquals("high", text("sensor.x", "high"))
        assertEquals("2026-12-17T10:00:00+00:00", text("sensor.x", "2026-12-17T10:00:00+00:00"))
        assertEquals("7", text("counter.x", "7"))
    }

    @Test
    fun `binary sensors read the way their device class means it`() {
        assertEquals("state_unlocked", text("binary_sensor.x", "on", """{"device_class": "lock"}"""))
        assertEquals("state_locked", text("binary_sensor.x", "off", """{"device_class": "lock"}"""))
        assertEquals("state_wet", text("binary_sensor.x", "on", """{"device_class": "moisture"}"""))
        assertEquals("state_closed", text("binary_sensor.x", "off", """{"device_class": "door"}"""))
        assertEquals("state_detected", text("binary_sensor.x", "on", """{"device_class": "motion"}"""))
        assertEquals("state_problem", text("binary_sensor.x", "on", """{"device_class": "smoke"}"""))
        assertEquals("state_on", text("binary_sensor.x", "on"))
    }

    @Test
    fun `other domains`() {
        assertEquals("5 °C", text("weather.x", "sunny", """{"temperature": 5.0, "temperature_unit": "°C"}"""))
        assertEquals("5", text("weather.x", "sunny", """{"temperature": 5}"""))
        assertEquals("weather_sunny", text("weather.x", "sunny"))
        assertEquals("tornado", text("weather.x", "tornado"))
        assertEquals("state_armed", text("alarm_control_panel.x", "armed_away"))
        assertEquals("state_disarmed", text("alarm_control_panel.x", "disarmed"))
        assertEquals("Song", text("media_player.x", "playing", """{"media_title": "Song"}"""))
        assertEquals("state_playing", text("media_player.x", "playing"))
        assertEquals("state_off", text("media_player.x", "standby"))
        assertEquals("state_running", text("script.x", "on"))
        assertEquals("state_script", text("script.x", "off"))
        assertEquals("state_scene", text("scene.x", "2026-12-17T10:00:00+00:00"))
        assertEquals("state_press", text("button.x", "2026-12-17T10:00:00+00:00"))
        assertEquals("state_not_home", text("person.x", "not_home"))
        assertEquals("Work", text("person.x", "Work"))
    }

    // ---- numbers ----

    @Test
    fun `fewer decimals for bigger numbers`() {
        fun us(value: Double) = EntityPresenter.formatNumber(value, Locale.US)
        assertEquals("0.12", us(0.123))
        assertEquals("21.5", us(21.46))
        assertEquals("100", us(99.95))
        assertEquals("1,235", us(1234.5))
        assertEquals("-0.13", us(-0.125))
        assertEquals("0", us(0.0))
    }

    @Test
    fun `numbers follow the phone's language`() {
        Locale.setDefault(Locale.forLanguageTag("cs-CZ"))
        fun cs(value: Double) = EntityPresenter.formatNumber(value).replace(Regex("[\\s\\u00A0\\u202F]"), " ")
        assertEquals("21,5", cs(21.46))
        assertEquals("1 235", cs(1234.5))
        assertEquals("21,5 °C", text("sensor.t", "21.46", """{"unit_of_measurement": "°C"}"""))
    }
}
