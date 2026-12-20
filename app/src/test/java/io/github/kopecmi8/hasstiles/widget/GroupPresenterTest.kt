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

    private fun group(vararg members: String, name: String? = "Living room", icon: String? = null) =
        WidgetItem.group(name ?: "", icon, members.toList()).let { if (name == null) it.copy(name = null) else it }

    private fun present(group: WidgetItem, vararg states: EntityState) =
        GroupPresenter.present(group, states.associateBy { it.entityId }, str, plural)

    @Test
    fun `a group without its own icon shows its area's, and the sofa without either`() {
        val fromArea = group("light.a").copy(areaId = "kitchen", areaIcon = "mdi:countertop")
        assertEquals("countertop", present(fromArea).icon)
        assertEquals("fridge", present(fromArea.copy(icon = "mdi:fridge")).icon)
        assertEquals(GroupPresenter.DEFAULT_ICON, present(fromArea.copy(areaIcon = null)).icon)
        assertEquals(GroupPresenter.DEFAULT_ICON, present(group("light.a", icon = " ")).icon)
    }

    @Test
    fun `lights on, temperature and humidity sum the group up`() {
        val p = present(
            group("light.a", "light.b", "light.c", "sensor.t", "sensor.h"),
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
        val group = group("light.a", "light.b", "switch.fan")
        assertEquals(
            TapAction.Service("light", "turn_off", optimisticState = "off", entityIds = listOf("light.b")),
            present(group, entity("light.a", "off"), entity("light.b", "on")).tap,
        )
        assertEquals(
            TapAction.Service("light", "turn_on", optimisticState = "on", entityIds = listOf("light.a", "light.b")),
            present(group, entity("light.a", "off"), entity("light.b", "off")).tap,
        )
        assertTrue(GroupPresenter.hasQuickAction(group))
    }

    @Test
    fun `all on leaves out unavailable and unknown lights, so their optimistic on never sticks`() {
        val group = group("light.a", "light.b", "light.c", "light.d")
        val states = arrayOf(entity("light.a", "off"), entity("light.b", "unavailable"), entity("light.c", "unknown"))
        assertEquals(
            TapAction.Service("light", "turn_on", optimisticState = "on", entityIds = listOf("light.a", "light.d")),
            present(group, *states).tap,
        )
        assertEquals(listOf("light.a", "light.d"), GroupPresenter.groupSwitched(group, states.associateBy { it.entityId }))
    }

    @Test
    fun `with every light unavailable the icon opens the group instead`() {
        assertEquals(TapAction.OpenApp, present(group("light.a"), entity("light.a", "unavailable")).tap)
    }

    @Test
    fun `a group without lights has no quick action and says nothing about lights`() {
        val group = group("switch.x", "sensor.t")
        val p = present(group, entity("switch.x", "off"), entity("sensor.t", "20", """{"device_class":"temperature","unit_of_measurement":"°C"}"""))
        assertEquals(TapAction.OpenApp, p.tap)
        assertEquals("20 °C", p.stateText)
        assertFalse(GroupPresenter.hasQuickAction(group))
    }

    @Test
    fun `all lights off is said, and the group stays plain`() {
        val p = present(group("light.a"), entity("light.a", "off"))
        assertEquals("group_lights_off", p.stateText)
        assertFalse(p.highlight)
        assertEquals(GRAY, p.color)
    }

    @Test
    fun `with no light on, an open window, open blinds, a plug that is on or a heating thermostat leave the group plain`() {
        val p = present(
            group("light.a", "binary_sensor.w", "cover.blinds", "switch.plug", "climate.t"),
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
        val p = present(group("climate.t"), entity("climate.t", "heat", """{"current_temperature":19.5}"""))
        assertEquals("19.5°", p.stateText)
    }

    @Test
    fun `nothing to sum up gives the number of entities, also before states arrive`() {
        assertEquals("settings_widget_entities(2)", present(group("switch.x", "lock.y")).stateText)
    }

    @Test
    fun `a custom icon and a missing name`() {
        val p = present(group("switch.x", name = null, icon = "mdi:bed"))
        assertEquals("bed", p.icon)
        assertEquals("group", p.name)
    }

    @Test
    fun `a member's name drops the group's name in front, as a whole word only`() {
        val strip = GroupPresenter::withoutGroupName
        assertEquals("Ceiling light", strip("Kitchen ceiling light", "Kitchen"))
        assertEquals("Lamp", strip("Living room - lamp", "Living room"))
        assertEquals("Lamp", strip("living room lamp", "Living Room"))
        assertEquals("Lamp", strip("Kitchen: lamp", "Kitchen"))
        // Not a whole word, nothing after it, another group or no group: unchanged.
        assertEquals("Bedroom lamp", strip("Bedroom lamp", "Bed"))
        assertEquals("Kitchen's lamp", strip("Kitchen's lamp", "Kitchen"))
        assertEquals("Kitchen (main)", strip("Kitchen (main)", "Kitchen"))
        assertEquals("Kitchen - ", strip("Kitchen - ", "Kitchen"))
        assertEquals("Kitchen", strip("Kitchen", "Kitchen"))
        assertEquals("Hall lamp", strip("Hall lamp", "Kitchen"))
        assertEquals("Kitchen lamp", strip("Kitchen lamp", null))
    }

    @Test
    fun `a member's own name is kept, and without one it shows Home Assistant's without the group's`() {
        val lamp = entity("light.k", "on", """{"friendly_name":"Kitchen lamp"}""")
        assertEquals("Lamp", GroupPresenter.shownMember("Kitchen", WidgetItem("light.k"), lamp).name)
        assertEquals("Over the sink", GroupPresenter.shownMember("Kitchen", WidgetItem("light.k", name = "Over the sink"), lamp).name)
        assertEquals(null, GroupPresenter.shownMember("Hall", WidgetItem("light.k"), lamp).name)
        assertEquals(null, GroupPresenter.shownMember("Kitchen", WidgetItem("light.k"), null).name)
    }

    private val temperature = """{"device_class":"temperature","unit_of_measurement":"°C"}"""
    private val humidity = """{"device_class":"humidity","unit_of_measurement":"%"}"""

    @Test
    fun `the tile shows the sensors picked for it, even ones that aren't in the group`() {
        val group = group("light.a", "sensor.t1", "sensor.h1")
            .copy(groupTile = GroupTile(temperature = "sensor.t2", humidity = "sensor.h2"))
        val p = present(
            group,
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
        val group = group("light.a").copy(groupTile = GroupTile(temperature = "climate.hall", humidity = "sensor.h"))
        val p = present(
            group,
            entity("light.a", "off"),
            entity("climate.hall", "heat", """{"current_temperature":20.5}"""),
            entity("sensor.h", "unavailable", humidity),
        )
        assertEquals("group_lights_off · 20.5°", p.stateText)
    }

    @Test
    fun `a reading or the lights count can be left off the tile`() {
        val group = group("light.a", "sensor.t", "sensor.h")
            .copy(groupTile = GroupTile(temperature = GroupTile.HIDDEN, showLights = false))
        val p = present(group, entity("light.a", "on"), entity("sensor.t", "21", temperature), entity("sensor.h", "45", humidity))
        assertEquals("45 %", p.stateText)
        // Still lit by its light.
        assertTrue(p.highlight)
    }

    private fun readings(group: WidgetItem, vararg states: EntityState) =
        GroupPresenter.readings(group, states.associateBy { it.entityId }, str)

    private fun sheetStateText(group: WidgetItem, vararg states: EntityState) =
        GroupPresenter.sheetStateText(group, states.associateBy { it.entityId }, str, plural)

    @Test
    fun `each reading names the member sensor it comes from, the first with a number`() {
        val group = group("light.a", "sensor.t0", "sensor.t1", "sensor.h1")
        assertEquals(
            listOf(
                GroupPresenter.Reading(GroupPresenter.ReadingKind.TEMPERATURE, "21 °C", "sensor.t1"),
                GroupPresenter.Reading(GroupPresenter.ReadingKind.HUMIDITY, "45 %", "sensor.h1"),
            ),
            readings(
                group,
                entity("light.a", "on"),
                entity("sensor.t0", "unavailable", temperature),
                entity("sensor.t1", "21", temperature),
                entity("sensor.h1", "45", humidity),
            ),
        )
    }

    @Test
    fun `a reading from a picked sensor outside the group or a thermostat names that entity`() {
        val picked = group("light.a", "sensor.t1").copy(groupTile = GroupTile(temperature = "sensor.outside", humidity = "sensor.h2"))
        assertEquals(
            listOf(
                GroupPresenter.Reading(GroupPresenter.ReadingKind.TEMPERATURE, "22 °C", "sensor.outside"),
                GroupPresenter.Reading(GroupPresenter.ReadingKind.HUMIDITY, "55 %", "sensor.h2"),
            ),
            readings(
                picked,
                entity("sensor.t1", "19", temperature),
                entity("sensor.outside", "22", temperature),
                entity("sensor.h2", "55", humidity),
            ),
        )

        val climate = """{"current_temperature":20.5}"""
        val thermostat = GroupPresenter.Reading(GroupPresenter.ReadingKind.TEMPERATURE, "20.5°", "climate.hall")
        // Picked, or standing in for a missing temperature sensor in the group.
        assertEquals(
            listOf(thermostat),
            readings(group("light.a").copy(groupTile = GroupTile(temperature = "climate.hall")), entity("climate.hall", "heat", climate)),
        )
        assertEquals(listOf(thermostat), readings(group("light.a", "climate.hall"), entity("climate.hall", "heat", climate)))
    }

    @Test
    fun `a hidden reading or one without a number has nothing to open`() {
        val group = group("sensor.t", "sensor.h").copy(groupTile = GroupTile(temperature = GroupTile.HIDDEN, humidity = "sensor.gone"))
        assertEquals(emptyList<GroupPresenter.Reading>(), readings(group, entity("sensor.t", "21", temperature), entity("sensor.h", "45", humidity)))
        assertEquals(emptyList<GroupPresenter.Reading>(), readings(group, entity("sensor.gone", "unavailable", humidity)))
    }

    @Test
    fun `the sheet writes the lights under the group's name and leaves the readings to their buttons`() {
        val states = arrayOf(entity("light.a", "on"), entity("sensor.t", "21", temperature))
        assertEquals("group_lights_on(1)", sheetStateText(group("light.a", "sensor.t"), *states))
        // Readings only: nothing written, not the number of entities.
        assertEquals("", sheetStateText(group("switch.x", "sensor.t"), entity("sensor.t", "21", temperature)))
        // Nothing to sum up: as on the tile.
        assertEquals("settings_widget_entities(2)", sheetStateText(group("cover.c", "cover.d")))
        val off = group("light.a", "sensor.t").copy(groupTile = GroupTile(temperature = GroupTile.HIDDEN, showLights = false))
        assertEquals("", sheetStateText(off, *states))
    }

    @Test
    fun `the icon can run a scene or script, or do nothing`() {
        val group = group("light.a")
        val scene = group.copy(groupTile = GroupTile(iconAction = GroupIconAction.SCENE, scene = "scene.evening"))
        assertEquals(
            TapAction.Service("scene", "turn_on", entityIds = listOf("scene.evening")),
            present(scene, entity("light.a", "on")).tap,
        )
        assertTrue(GroupPresenter.hasQuickAction(scene))
        val script = group.copy(groupTile = GroupTile(iconAction = GroupIconAction.SCENE, scene = "script.goodnight"))
        assertEquals(TapAction.Service("script", "turn_on", entityIds = listOf("script.goodnight")), present(script).tap)

        val none = group.copy(groupTile = GroupTile(iconAction = GroupIconAction.NONE))
        assertEquals(TapAction.OpenApp, present(none, entity("light.a", "on")).tap)
        assertFalse(GroupPresenter.hasQuickAction(none))
        val noScene = group.copy(groupTile = GroupTile(iconAction = GroupIconAction.SCENE))
        assertEquals(TapAction.OpenApp, present(noScene).tap)
        assertFalse(GroupPresenter.hasQuickAction(noScene))
    }

    @Test
    fun `with everything turned off the tile shows nothing, while a group with nothing to sum up counts its entities`() {
        val group = group("light.a", "sensor.t", "cover.c")
            .copy(groupTile = GroupTile(temperature = GroupTile.HIDDEN, humidity = GroupTile.HIDDEN, showLights = false))
        assertEquals("", present(group, entity("light.a", "on"), entity("sensor.t", "21", temperature)).stateText)
        assertEquals("settings_widget_entities(2)", present(group("cover.c", "cover.d")).stateText)
    }

    @Test
    fun `the icon switches only the members in the group's switch, a mix through Home Assistant's own turn_on`() {
        val group = group("light.main", "light.lamp", "switch.plug").withMembers(
            listOf("light.main", "light.lamp", "switch.plug"),
            mapOf("light.lamp" to MemberSettings(groupSwitch = false), "switch.plug" to MemberSettings(groupSwitch = true)),
        )
        // The lamp alone is on: the switch is off, so the icon turns the main light and the plug on.
        val lampOn = present(group, entity("light.main", "off"), entity("light.lamp", "on"), entity("switch.plug", "off"))
        assertEquals(
            TapAction.Service("homeassistant", "turn_on", optimisticState = "on", entityIds = listOf("light.main", "switch.plug")),
            lampOn.tap,
        )
        // The count and the color still go by every light.
        assertEquals("group_lights_on(1)", lampOn.stateText)
        assertTrue(lampOn.highlight)

        val mainOn = present(group, entity("light.main", "on"), entity("light.lamp", "on"), entity("switch.plug", "off"))
        assertEquals(TapAction.Service("light", "turn_off", optimisticState = "off", entityIds = listOf("light.main")), mainOn.tap)
        assertEquals(listOf("light.main"), GroupPresenter.groupSwitchedOn(group, mapOf("light.main" to entity("light.main", "on"))))
    }

    @Test
    fun `with no member in the group's switch the icon only opens the group`() {
        val group = group("light.lamp", "switch.plug").withMembers(
            listOf("light.lamp", "switch.plug"),
            mapOf("light.lamp" to MemberSettings(groupSwitch = false)),
        )
        assertFalse(GroupPresenter.hasQuickAction(group))
        assertEquals(TapAction.OpenApp, present(group, entity("light.lamp", "on")).tap)
        assertEquals(emptyList<String>(), GroupPresenter.groupSwitched(group, emptyMap()))
    }
}
