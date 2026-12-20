package io.github.kopecmi8.hasstiles.widget

import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.MemberSettings
import io.github.kopecmi8.hasstiles.data.GroupIconAction
import io.github.kopecmi8.hasstiles.data.GroupTile
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.widget.EntityPresenter.AMBER
import io.github.kopecmi8.hasstiles.widget.EntityPresenter.GRAY
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

class GroupPresenterTest {

    private val names: Map<Int, String> =
        (R.string::class.java.fields + R.plurals::class.java.fields).associate { it.getInt(null) to it.name }
    private val str: (Int) -> String = { names.getValue(it) }
    /** Plurals come back as "name(count)". */
    private val plural: (Int, Int) -> String = { id, n -> "${names.getValue(id)}($n)" }

    private val defaultLocale = Locale.getDefault()

    @Before
    fun setUp() = Locale.setDefault(Locale.US)

    @After
    fun tearDown() = Locale.setDefault(defaultLocale)

    private fun entity(id: String, state: String, attributes: String = "{}") =
        EntityState(id, state, HaJson.parseToJsonElement(attributes) as JsonObject)

    private fun room(vararg members: String, name: String? = "Living room", icon: String? = null) =
        WidgetItem.group(name ?: "", icon, members.toList()).let { if (name == null) it.copy(name = null) else it }

    private fun present(room: WidgetItem, vararg states: EntityState) =
        GroupPresenter.present(room, states.associateBy { it.entityId }, str, plural)

    @Test
    fun `a room without its own icon shows its area's, and the sofa without either`() {
        val fromArea = room("light.a").copy(areaId = "kitchen", areaIcon = "mdi:countertop")
        assertEquals("countertop", present(fromArea).icon)
        assertEquals("fridge", present(fromArea.copy(icon = "mdi:fridge")).icon)
        assertEquals(GroupPresenter.DEFAULT_ICON, present(fromArea.copy(areaIcon = null)).icon)
        assertEquals(GroupPresenter.DEFAULT_ICON, present(room("light.a", icon = " ")).icon)
    }

    @Test
    fun `lights on, temperature and humidity sum the room up`() {
        val p = present(
            room("light.a", "light.b", "light.c", "sensor.t", "sensor.h"),
            entity("light.a", "on"),
            entity("light.b", "on"),
            entity("light.c", "off"),
            entity("sensor.t", "21.46", """{"device_class":"temperature","unit_of_measurement":"°C"}"""),
            entity("sensor.h", "45", """{"device_class":"humidity","unit_of_measurement":"%"}"""),
        )
        assertEquals("group_lights_on(2) · 21.5 °C · 45 %", p.stateText)
        assertEquals("Living room", p.name)
        assertEquals(GroupPresenter.DEFAULT_ICON, p.icon)
        assertTrue(p.highlight)
        assertEquals(AMBER, p.color)
    }

    @Test
    fun `the icon turns off the lights that are on, or turns all of them on`() {
        val room = room("light.a", "light.b", "switch.fan")
        assertEquals(
            TapAction.Service("light", "turn_off", optimisticState = "off", entityIds = listOf("light.b")),
            present(room, entity("light.a", "off"), entity("light.b", "on")).tap,
        )
        assertEquals(
            TapAction.Service("light", "turn_on", optimisticState = "on", entityIds = listOf("light.a", "light.b")),
            present(room, entity("light.a", "off"), entity("light.b", "off")).tap,
        )
        assertTrue(GroupPresenter.hasQuickAction(room))
    }

    @Test
    fun `all on leaves out unavailable and unknown lights, so their optimistic on never sticks`() {
        val room = room("light.a", "light.b", "light.c", "light.d")
        val states = arrayOf(entity("light.a", "off"), entity("light.b", "unavailable"), entity("light.c", "unknown"))
        assertEquals(
            TapAction.Service("light", "turn_on", optimisticState = "on", entityIds = listOf("light.a", "light.d")),
            present(room, *states).tap,
        )
        assertEquals(listOf("light.a", "light.d"), GroupPresenter.groupSwitched(room, states.associateBy { it.entityId }))
    }

    @Test
    fun `with every light unavailable the icon opens the room instead`() {
        assertEquals(TapAction.OpenApp, present(room("light.a"), entity("light.a", "unavailable")).tap)
    }

    @Test
    fun `a room without lights has no quick action and says nothing about lights`() {
        val room = room("switch.x", "sensor.t")
        val p = present(room, entity("switch.x", "off"), entity("sensor.t", "20", """{"device_class":"temperature","unit_of_measurement":"°C"}"""))
        assertEquals(TapAction.OpenApp, p.tap)
        assertEquals("20 °C", p.stateText)
        assertFalse(GroupPresenter.hasQuickAction(room))
    }

    @Test
    fun `all lights off is said, and the room stays plain`() {
        val p = present(room("light.a"), entity("light.a", "off"))
        assertEquals("group_lights_off", p.stateText)
        assertFalse(p.highlight)
        assertEquals(GRAY, p.color)
    }

    @Test
    fun `with no light on, an open window, open blinds, a plug that is on or a heating thermostat leave the room plain`() {
        val p = present(
            room("light.a", "binary_sensor.w", "cover.blinds", "switch.plug", "climate.t"),
            entity("light.a", "off"),
            entity("binary_sensor.w", "on", """{"device_class":"window"}"""),
            entity("cover.blinds", "open"),
            entity("switch.plug", "on"),
            entity("climate.t", "heat"),
        )
        assertFalse(p.highlight)
        assertEquals(GRAY, p.color)
    }

    @Test
    fun `a thermostat stands in for a missing temperature sensor`() {
        val p = present(room("climate.t"), entity("climate.t", "heat", """{"current_temperature":19.5}"""))
        assertEquals("19.5°", p.stateText)
    }

    @Test
    fun `nothing to sum up gives the number of entities, also before states arrive`() {
        assertEquals("settings_widget_entities(2)", present(room("switch.x", "lock.y")).stateText)
    }

    @Test
    fun `a custom icon and a missing name`() {
        val p = present(room("switch.x", name = null, icon = "mdi:bed"))
        assertEquals("bed", p.icon)
        assertEquals("group", p.name)
    }

    @Test
    fun `a member's name drops the room's name in front, as a whole word only`() {
        val strip = GroupPresenter::withoutGroupName
        assertEquals("Ceiling light", strip("Kitchen ceiling light", "Kitchen"))
        assertEquals("Lamp", strip("Living room - lamp", "Living room"))
        assertEquals("Lamp", strip("living room lamp", "Living Room"))
        assertEquals("Lamp", strip("Kitchen: lamp", "Kitchen"))
        // Not a whole word, nothing after it, another room or no room: unchanged.
        assertEquals("Bedroom lamp", strip("Bedroom lamp", "Bed"))
        assertEquals("Kitchen's lamp", strip("Kitchen's lamp", "Kitchen"))
        assertEquals("Kitchen (main)", strip("Kitchen (main)", "Kitchen"))
        assertEquals("Kitchen - ", strip("Kitchen - ", "Kitchen"))
        assertEquals("Kitchen", strip("Kitchen", "Kitchen"))
        assertEquals("Hall lamp", strip("Hall lamp", "Kitchen"))
        assertEquals("Kitchen lamp", strip("Kitchen lamp", null))
    }

    @Test
    fun `a member's own name is kept, and without one it shows Home Assistant's without the room's`() {
        val lamp = entity("light.k", "on", """{"friendly_name":"Kitchen lamp"}""")
        assertEquals("Lamp", GroupPresenter.shownMember("Kitchen", WidgetItem("light.k"), lamp).name)
        assertEquals("Over the sink", GroupPresenter.shownMember("Kitchen", WidgetItem("light.k", name = "Over the sink"), lamp).name)
        assertEquals(null, GroupPresenter.shownMember("Hall", WidgetItem("light.k"), lamp).name)
        assertEquals(null, GroupPresenter.shownMember("Kitchen", WidgetItem("light.k"), null).name)
    }

    private val temperature = """{"device_class":"temperature","unit_of_measurement":"°C"}"""
    private val humidity = """{"device_class":"humidity","unit_of_measurement":"%"}"""

    @Test
    fun `the tile shows the sensors picked for it, even ones that aren't in the room`() {
        val room = room("light.a", "sensor.t1", "sensor.h1")
            .copy(groupTile = GroupTile(temperature = "sensor.t2", humidity = "sensor.h2"))
        val p = present(
            room,
            entity("light.a", "off"),
            entity("sensor.t1", "19", temperature),
            entity("sensor.h1", "40", humidity),
            entity("sensor.t2", "22", temperature),
            entity("sensor.h2", "55", humidity),
        )
        assertEquals("group_lights_off · 22 °C · 55 %", p.stateText)
    }

    @Test
    fun `a picked thermostat shows its current temperature, and a picked sensor without a number nothing`() {
        val room = room("light.a").copy(groupTile = GroupTile(temperature = "climate.hall", humidity = "sensor.h"))
        val p = present(
            room,
            entity("light.a", "off"),
            entity("climate.hall", "heat", """{"current_temperature":20.5}"""),
            entity("sensor.h", "unavailable", humidity),
        )
        assertEquals("group_lights_off · 20.5°", p.stateText)
    }

    @Test
    fun `a reading or the lights count can be left off the tile`() {
        val room = room("light.a", "sensor.t", "sensor.h")
            .copy(groupTile = GroupTile(temperature = GroupTile.HIDDEN, showLights = false))
        val p = present(room, entity("light.a", "on"), entity("sensor.t", "21", temperature), entity("sensor.h", "45", humidity))
        assertEquals("45 %", p.stateText)
        // Still lit by its light.
        assertTrue(p.highlight)
    }

    @Test
    fun `the icon can run a scene or script, or do nothing`() {
        val room = room("light.a")
        val scene = room.copy(groupTile = GroupTile(iconAction = GroupIconAction.SCENE, scene = "scene.evening"))
        assertEquals(
            TapAction.Service("scene", "turn_on", entityIds = listOf("scene.evening")),
            present(scene, entity("light.a", "on")).tap,
        )
        assertTrue(GroupPresenter.hasQuickAction(scene))
        val script = room.copy(groupTile = GroupTile(iconAction = GroupIconAction.SCENE, scene = "script.goodnight"))
        assertEquals(TapAction.Service("script", "turn_on", entityIds = listOf("script.goodnight")), present(script).tap)

        val none = room.copy(groupTile = GroupTile(iconAction = GroupIconAction.NONE))
        assertEquals(TapAction.OpenApp, present(none, entity("light.a", "on")).tap)
        assertFalse(GroupPresenter.hasQuickAction(none))
        val noScene = room.copy(groupTile = GroupTile(iconAction = GroupIconAction.SCENE))
        assertEquals(TapAction.OpenApp, present(noScene).tap)
        assertFalse(GroupPresenter.hasQuickAction(noScene))
    }

    @Test
    fun `with everything turned off the tile shows nothing, while a room with nothing to sum up counts its entities`() {
        val room = room("light.a", "sensor.t", "cover.c")
            .copy(groupTile = GroupTile(temperature = GroupTile.HIDDEN, humidity = GroupTile.HIDDEN, showLights = false))
        assertEquals("", present(room, entity("light.a", "on"), entity("sensor.t", "21", temperature)).stateText)
        assertEquals("settings_widget_entities(2)", present(room("cover.c", "cover.d")).stateText)
    }

    @Test
    fun `the icon switches only the members in the room's switch, a mix through Home Assistant's own turn_on`() {
        val room = room("light.main", "light.lamp", "switch.plug").withMembers(
            listOf("light.main", "light.lamp", "switch.plug"),
            mapOf("light.lamp" to MemberSettings(groupSwitch = false), "switch.plug" to MemberSettings(groupSwitch = true)),
        )
        // The lamp alone is on: the switch is off, so the icon turns the main light and the plug on.
        val lampOn = present(room, entity("light.main", "off"), entity("light.lamp", "on"), entity("switch.plug", "off"))
        assertEquals(
            TapAction.Service("homeassistant", "turn_on", optimisticState = "on", entityIds = listOf("light.main", "switch.plug")),
            lampOn.tap,
        )
        // The count and the color still go by every light.
        assertEquals("group_lights_on(1)", lampOn.stateText)
        assertTrue(lampOn.highlight)

        val mainOn = present(room, entity("light.main", "on"), entity("light.lamp", "on"), entity("switch.plug", "off"))
        assertEquals(TapAction.Service("light", "turn_off", optimisticState = "off", entityIds = listOf("light.main")), mainOn.tap)
        assertEquals(listOf("light.main"), GroupPresenter.groupSwitchedOn(room, mapOf("light.main" to entity("light.main", "on"))))
    }

    @Test
    fun `with no member in the room's switch the icon only opens the room`() {
        val room = room("light.lamp", "switch.plug").withMembers(
            listOf("light.lamp", "switch.plug"),
            mapOf("light.lamp" to MemberSettings(groupSwitch = false)),
        )
        assertFalse(GroupPresenter.hasQuickAction(room))
        assertEquals(TapAction.OpenApp, present(room, entity("light.lamp", "on")).tap)
        assertEquals(emptyList<String>(), GroupPresenter.groupSwitched(room, emptyMap()))
    }
}
