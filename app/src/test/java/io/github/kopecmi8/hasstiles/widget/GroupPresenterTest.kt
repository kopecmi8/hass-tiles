package io.github.kopecmi8.hasstiles.widget

import io.github.kopecmi8.hasstiles.data.ConfirmMode
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ConnectionCondition
import io.github.kopecmi8.hasstiles.data.ItemStyle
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
        GroupPresenter.present(group, states.associateBy { it.entityId }, home = null, str, plural = plural)

    @Test
    fun `a group without its own icon shows its area's, and the sofa without either`() {
        val fromArea = group("light.a").copy(areaId = "kitchen", areaIcon = "mdi:countertop")
        assertEquals("countertop", present(fromArea).icon)
        assertEquals("fridge", present(fromArea.copy(icon = "mdi:fridge")).icon)
        assertEquals(GroupPresenter.DEFAULT_ICON, present(fromArea.copy(areaIcon = null)).icon)
        assertEquals(GroupPresenter.DEFAULT_ICON, present(group("light.a", icon = " ")).icon)
        // Set to have none as a chip, it has the same one where an icon shows anyway.
        assertEquals("countertop", present(fromArea.copy(icon = WidgetItem.NO_ICON)).icon)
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
    fun `a thermostat's temperature has the unit Home Assistant uses`() {
        val thermostat = entity("climate.t", "heat", """{"current_temperature":19.5}""").copy(temperatureUnit = "°C")
        assertEquals("19.5 °C", present(group("climate.t"), thermostat).stateText)
        val chosen = group("light.a").copy(groupTile = GroupTile(temperature = "climate.t"))
        assertEquals("group_lights_off · 19.5 °C", present(chosen, entity("light.a", "off"), thermostat).stateText)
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

    private fun WidgetItem.chips(vararg ids: String) = withMembers(members, memberSettings + ids.associateWith { MemberSettings(style = ItemStyle.CHIP) })

    @Test
    fun `chips put what they read on the tile, in the group's order, but not what they switch or run`() {
        val group = group("light.a", "sensor.co2", "scene.film", "binary_sensor.w", "climate.t").chips("sensor.co2", "scene.film", "binary_sensor.w", "climate.t")
        val states = arrayOf(
            entity("light.a", "on"),
            entity("sensor.co2", "640", """{"device_class":"carbon_dioxide","unit_of_measurement":"ppm"}"""),
            entity("scene.film", "2026-12-24T09:00:00+00:00"),
            entity("binary_sensor.w", "on", """{"device_class":"window"}"""),
            entity("climate.t", "heat", """{"current_temperature":19.5}"""),
        )
        assertEquals("group_lights_on(1) · 640 ppm · state_open · 19.5°", present(group, *states).stateText)
        // Nothing to read: left out, instead of saying so on the tile.
        assertEquals("group_lights_on(1)", present(group.chips("sensor.co2"), states[0], entity("sensor.co2", "unavailable")).stateText)
    }

    @Test
    fun `the temperature and humidity shown by themselves stay next to chips, until a chip measures them`() {
        val group = group("sensor.t", "sensor.h", "sensor.t2", "sensor.co2")
        val states = arrayOf(
            entity("sensor.t", "21", temperature), entity("sensor.h", "45", humidity), entity("sensor.t2", "4", temperature), entity("sensor.co2", "640"),
        )
        // Chips first: they are what the user chose to see.
        assertEquals("640 · 21 °C · 45 %", present(group.chips("sensor.co2"), *states).stateText)
        assertEquals("21 °C · 45 %", present(group("sensor.h", "sensor.t").chips("sensor.t"), *states).stateText)
        assertEquals("4 °C · 45 %", present(group.chips("sensor.t2"), *states).stateText)
        assertEquals("21 °C · 45 %", present(group.chips("sensor.t", "sensor.h"), *states).stateText)
    }

    @Test
    fun `a chip set to show an attribute puts that on the tile, while it has a value`() {
        fun set(vararg content: String) = MemberSettings(style = ItemStyle.CHIP, stateContent = content.toList())
        val group = group("light.a", "climate.t", "sensor.t")
            .withMembers(listOf("light.a", "climate.t", "sensor.t"), mapOf("light.a" to set("brightness"), "climate.t" to set("temperature")))
        val climate = entity("climate.t", "heat", """{"temperature":22,"current_temperature":20}""").copy(temperatureUnit = "°C")
        val sensor = entity("sensor.t", "21", temperature)

        // The thermostat's chip shows its target, so the sensor still says how warm it is.
        assertEquals("group_lights_on(1) · 78 % · 22 °C · 21 °C", present(group, entity("light.a", "on", """{"brightness":200}"""), climate, sensor).stateText)
        assertEquals("22 °C · 21 °C", present(group, entity("light.a", "off"), climate, sensor).stateText.substringAfter(" · "))
        assertEquals("78 %", GroupPresenter.chipReading(entity("light.a", "on", """{"brightness":200}"""), listOf("brightness"), str))
        assertEquals(null, GroupPresenter.chipReading(entity("light.a", "off"), listOf("brightness"), str))
        assertEquals(null, GroupPresenter.chipReading(entity("light.a", "unavailable", """{"brightness":200}"""), listOf("brightness"), str))
    }

    @Test
    fun `a chip set to show something reads just that, and the group doesn't repeat it`() {
        fun tile(content: List<String>, climate: EntityState, vararg rows: EntityState): String {
            val members = listOf("climate.t") + rows.map { it.entityId }
            val group = group(*members.toTypedArray()).withMembers(members, mapOf("climate.t" to MemberSettings(style = ItemStyle.CHIP, stateContent = content)))
            return present(group, climate.copy(temperatureUnit = "°C"), *rows).stateText
        }
        val on = entity("climate.t", "heat", """{"temperature":22,"current_temperature":20,"current_humidity":45}""")
        val off = entity("climate.t", "off", """{"temperature":null,"current_temperature":20}""")
        val t = entity("sensor.t", "21", temperature)
        val h = entity("sensor.h", "47", humidity)

        assertEquals("state_heat · 21 °C", tile(listOf("state"), on, t))
        assertEquals("20 °C · 45 %", tile(listOf("current_temperature", "current_humidity"), on, t, h))
        assertEquals("20 °C · 47 %", tile(listOf("current_temperature"), on, t, h))
        // Without a target it doesn't pass what it measures off as one.
        assertEquals("21 °C", tile(listOf("temperature"), off, t))
        assertEquals("state_off · 21 °C", tile(listOf("state", "temperature"), off, t))
    }

    @Test
    fun `with the readings turned off, the tile leaves out those of all chips, too`() {
        val group = group("sensor.t", "sensor.h", "climate.c", "sensor.co2").chips("sensor.t", "sensor.h", "climate.c", "sensor.co2")
        val states = arrayOf(
            entity("sensor.t", "21", temperature), entity("sensor.h", "45", humidity),
            entity("climate.c", "heat", """{"current_temperature":19.5}"""), entity("sensor.co2", "640"),
        )
        fun text(tile: GroupTile) = present(group.copy(groupTile = tile), *states).stateText
        assertEquals("21 °C · 45 % · 19.5° · 640", text(GroupTile()))
        assertEquals("", text(GroupTile().withReadings(false)))
        assertEquals("21 °C · 45 % · 19.5° · 640", text(GroupTile().withReadings(false).withReadings(true)))
        // Just one hidden, as an older version could: that is about the one shown by itself, not a chip set since.
        assertEquals("21 °C · 45 % · 19.5° · 640", text(GroupTile(temperature = GroupTile.HIDDEN)))
        assertEquals("45 %", present(group("sensor.t", "sensor.h").copy(groupTile = GroupTile(temperature = GroupTile.HIDDEN)), *states).stateText)
    }

    @Test
    fun `a chip that shows nothing now leaves the temperature to another sensor in the group`() {
        val group = group("sensor.out", "sensor.t")
        val states = arrayOf(entity("sensor.t", "21", temperature), entity("sensor.out", "-3", temperature))
        assertEquals("-3 °C", present(group.chips("sensor.out"), *states).stateText)
        assertEquals("21 °C", present(group.chips("sensor.out"), states[0], entity("sensor.out", "unavailable", temperature)).stateText)
        // Shown only away: at home not on the tile, nor read as the group's own.
        val away = group.withMembers(
            group.members, mapOf("sensor.out" to MemberSettings(style = ItemStyle.CHIP, visibility = listOf(ConnectionCondition(home = false)))),
        )
        fun text(home: Boolean) = GroupPresenter.present(away, states.associateBy { it.entityId }, home, str, plural = plural).stateText
        assertEquals("21 °C", text(home = true))
        assertEquals("-3 °C", text(home = false))
    }

    @Test
    fun `a sensor picked by an older version whose row has conditions stays picked, and on the tile`() {
        val away = MemberSettings(visibility = listOf(ConnectionCondition(home = false)))
        val old = group("sensor.t", "sensor.out").withMembers(listOf("sensor.t", "sensor.out"), mapOf("sensor.out" to away))
            .copy(groupTile = GroupTile(temperature = "sensor.out"))
        assertEquals(old, old.withPickedReadingsAsChips())
        val states = listOf(entity("sensor.t", "21", temperature), entity("sensor.out", "-3", temperature)).associateBy { it.entityId }
        assertEquals("-3 °C", GroupPresenter.present(old, states, true, str, plural = plural).stateText)
    }

    @Test
    fun `a chip with an empty state adds nothing to the tile`() {
        val group = group("input_text.note", "sensor.t").chips("input_text.note")
        assertEquals("21 °C", present(group, entity("input_text.note", ""), entity("sensor.t", "21", temperature)).stateText)
    }

    @Test
    fun `a sensor picked by an older version stays on the tile next to a chip that measures the same`() {
        val group = group("sensor.t").chips("sensor.t").copy(groupTile = GroupTile(temperature = "sensor.out"))
        val states = arrayOf(entity("sensor.t", "21", temperature), entity("sensor.out", "-3", temperature))
        assertEquals("21 °C · -3 °C", present(group, *states).stateText)
        assertEquals("-3 °C · 21 °C", present(group.withPickedReadingsAsChips(), *states).stateText)
    }

    @Test
    fun `a chip hidden by its conditions is not on the tile either`() {
        val group = group("sensor.x").withMembers(
            listOf("sensor.x"),
            mapOf("sensor.x" to MemberSettings(style = ItemStyle.CHIP, visibility = listOf(ConnectionCondition(home = true)))),
        )
        fun text(home: Boolean?) = GroupPresenter.present(group, mapOf("sensor.x" to entity("sensor.x", "7")), home, str, plural = plural).stateText
        assertEquals("7", text(true))
        assertFalse("7" in text(false))
    }

    @Test
    fun `the sheet's line says what the tile does, but for the chips below it`() {
        fun line(group: WidgetItem, vararg states: EntityState) =
            GroupPresenter.sheetStateText(group, states.associateBy { it.entityId }, null, str, plural = plural)
        val states = arrayOf(entity("light.a", "off"), entity("sensor.t", "21", temperature))
        assertEquals("group_lights_off · 21 °C", line(group("light.a", "sensor.t"), *states))
        assertEquals("group_lights_off", line(group("light.a", "sensor.t").chips("sensor.t"), *states))
        assertEquals("", line(group("sensor.t").chips("sensor.t"), *states))
        assertEquals("", line(group("scene.film").chips("scene.film")))
        assertEquals("settings_widget_entities(1)", line(group("cover.c")))
    }

    @Test
    fun `sensors picked for the tile by an older version read the same as chips`() {
        val old = group("light.a", "sensor.h1").copy(groupTile = GroupTile(temperature = "climate.hall", humidity = "sensor.h2"))
        val states = arrayOf(
            entity("light.a", "off"), entity("sensor.h1", "40", humidity),
            entity("climate.hall", "heat", """{"current_temperature":20.5}"""), entity("sensor.h2", "55", humidity),
        )
        val chips = old.withPickedReadingsAsChips()
        assertEquals(null, chips.groupTile)
        assertEquals(listOf("climate.hall", "sensor.h2", "light.a", "sensor.h1"), chips.members)
        assertEquals(listOf("climate.hall", "sensor.h2"), chips.chipMembers)
        assertEquals("group_lights_off · 20.5° · 55 %", present(old, *states).stateText)
        assertEquals(present(old, *states), present(chips, *states))
        val hidden = group("sensor.t").copy(groupTile = GroupTile(temperature = GroupTile.HIDDEN))
        assertEquals(hidden, hidden.withPickedReadingsAsChips())
    }

    @Test
    fun `a group with a main entity has its state, color and quick action, and keeps its own name`() {
        val group = group("light.a", "sensor.t", "sensor.co2").chips("sensor.co2").let { it.copy(groupTile = GroupTile().withMain("cover.garage")) }
        val states = arrayOf(entity("light.a", "on"), entity("sensor.t", "21", temperature), entity("sensor.co2", "640"), entity("cover.garage", "open"))
        val p = present(group, *states)
        val cover = EntityPresenter.present(WidgetItem("cover.garage"), states.last(), str)
        assertEquals("Living room", p.name)
        // Neither the lights count nor the automatic temperature, but the chips.
        assertEquals("${cover.stateText} · 640", p.stateText)
        assertEquals(cover.color, p.color)
        assertEquals(cover.icon, p.icon)
        assertTrue(p.highlight)
        assertEquals(TapAction.Service("cover", "toggle", entityIds = listOf("cover.garage")), p.tap)
        assertTrue(GroupPresenter.hasQuickAction(group))
        assertTrue("cover.garage" in group.entityIds)
        assertEquals("fridge", present(group.copy(icon = "mdi:fridge"), *states).icon)
        assertEquals("countertop", present(group.copy(areaId = "k", areaIcon = "mdi:countertop"), *states).icon)
        // The sheet's switch still goes by the lights.
        assertEquals(AMBER, GroupPresenter.litColor(group, states.associateBy { it.entityId }))
    }

    @Test
    fun `a main entity without a quick action, unavailable or missing leaves the icon to open the group`() {
        val sensor = group("light.a").copy(groupTile = GroupTile().withMain("binary_sensor.windows"))
        assertEquals(TapAction.OpenApp, present(sensor, entity("light.a", "on"), entity("binary_sensor.windows", "on")).tap)
        assertFalse(GroupPresenter.hasQuickAction(sensor))
        val lamp = group("light.a").copy(groupTile = GroupTile().withMain("light.a"))
        assertEquals(TapAction.OpenApp, present(lamp, entity("light.a", "unavailable")).tap)
        assertEquals("state_missing", GroupPresenter.present(lamp, emptyMap(), null, str, missing = true, plural = plural).stateText)
    }

    @Test
    fun `a group's icon unlocks its main entity only when the lock is picked to run`() {
        val door = entity("lock.door", "locked")
        val main = group("light.a").copy(groupTile = GroupTile().withMain("lock.door"))
        assertEquals(TapAction.OpenApp, present(main, entity("light.a", "on"), door).tap)
        assertFalse(GroupPresenter.hasQuickAction(main))
        val picked = main.copy(groupTile = main.tile.withIconEntity("lock.door"))
        assertEquals(TapAction.Service("lock", "unlock", optimisticState = "unlocking", entityIds = listOf("lock.door")), present(picked, entity("light.a", "on"), door).tap)
        assertTrue(GroupPresenter.hasQuickAction(picked))
    }

    @Test
    fun `picking a main entity takes the icon along, unless it was set to something else`() {
        assertEquals(GroupIconAction.MAIN, GroupTile().withMain("lock.door").iconAction)
        assertEquals(GroupTile(), GroupTile().withMain("lock.door").withMain(null))
        val scene = GroupTile().withIconEntity("scene.film")
        assertEquals(GroupIconAction.SCENE, scene.withMain("lock.door").iconAction)
        assertEquals(GroupIconAction.ENTITY, GroupTile().withIconEntity("cover.garage").iconAction)
        // Once there is a main entity, switching the group is the user's own choice.
        val lights = GroupTile().withMain("binary_sensor.window").copy(iconAction = GroupIconAction.LIGHTS)
        assertEquals(GroupIconAction.LIGHTS, lights.withMain("binary_sensor.any_window").iconAction)
        assertEquals(lights, lights.withMain("binary_sensor.window"))
    }

    @Test
    fun `an icon running the main entity doesn't keep running it once another is the main one`() {
        val front = GroupTile().withMain("lock.front").withIconEntity("lock.front")
        assertEquals(front, front.withMain("lock.front"))
        assertEquals(GroupTile().withMain("lock.back"), front.withMain("lock.back"))
        assertEquals(GroupTile(), front.withMain(null))
        // One that runs something else stays.
        val gate = GroupTile().withMain("lock.front").withIconEntity("cover.gate")
        assertEquals("cover.gate", gate.withMain("lock.back").iconEntity)
    }

    @Test
    fun `each entity of the tile asks first by itself, whatever the icon does`() {
        val asks = GroupTile().withMain("cover.garage").withConfirm("cover.garage", ConfirmMode.DIALOG)
        for (tile in listOf(asks.withMain("cover.garage"), asks.copy(iconAction = GroupIconAction.NONE), asks.withIconEntity("switch.gate"))) {
            assertEquals(ConfirmMode.DIALOG, tile.confirmOf("cover.garage"))
            assertEquals(ConfirmMode.NONE, tile.confirmOf("switch.gate"))
        }
        assertEquals(GroupTile().withMain("cover.gate"), asks.withMain("cover.gate").withoutUnusedConfirm(emptyList()))
        assertEquals(GroupTile().withMain("cover.garage"), asks.withoutUnusedConfirm(listOf("cover.garage")))
        assertEquals(asks, asks.withoutUnusedConfirm(listOf("light.a")))
    }

    @Test
    fun `asking names the entity the icon runs, and an unknown main entity only opens the group`() {
        val group = group("light.a").copy(groupTile = GroupTile().withMain("cover.garage"))
        val door = entity("cover.garage", "unknown", """{"friendly_name":"Garage door"}""")
        assertEquals("Garage door", GroupPresenter.iconEntityName(group, mapOf(door.entityId to door)))
        assertEquals("cover.garage", GroupPresenter.iconEntityName(group, emptyMap()))
        assertEquals(null, GroupPresenter.iconEntityName(group.copy(groupTile = null), emptyMap()))
        assertEquals(TapAction.OpenApp, present(group, door).tap)
    }

    @Test
    fun `the widget asks before the icon runs an entity set so, the group's sheet doesn't, a member as it is set itself`() {
        val group = group("light.a").copy(groupTile = GroupTile().withMain("cover.garage").withConfirm("cover.garage", ConfirmMode.DIALOG))
        fun widget(group: WidgetItem) = group.confirmFor(listOf("cover.garage"), "toggle")
        fun sheet(group: WidgetItem) = group.member("cover.garage").confirmFor(listOf("cover.garage"), "open_cover")
        assertEquals(ConfirmMode.DIALOG, widget(group))
        assertEquals(ConfirmMode.NONE, sheet(group))
        val member = group.withMembers(listOf("cover.garage"), emptyMap())
        assertEquals(listOf(ConfirmMode.NONE, ConfirmMode.NONE), listOf(widget(member), sheet(member)))
        val asking = group.withMembers(listOf("cover.garage"), mapOf("cover.garage" to MemberSettings(confirm = ConfirmMode.DIALOG)))
        assertEquals(listOf(ConfirmMode.DIALOG, ConfirmMode.DIALOG), listOf(widget(asking), sheet(asking)))
    }

    @Test
    fun `the icon runs another entity's quick action, and a fan can be on the group's switch`() {
        val group = group("fan.a", "light.a").copy(groupTile = GroupTile().withIconEntity("input_button.gate"))
        assertEquals(TapAction.Service("input_button", "press", entityIds = listOf("input_button.gate")), present(group, entity("input_button.gate", "unknown")).tap)
        val fan = group("fan.a", "light.a").withMembers(listOf("fan.a", "light.a"), mapOf("fan.a" to MemberSettings(groupSwitch = true)))
        assertEquals(
            TapAction.Service("homeassistant", "turn_on", optimisticState = "on", entityIds = listOf("fan.a", "light.a")),
            present(fan, entity("fan.a", "off"), entity("light.a", "off")).tap,
        )
        assertFalse(group("fan.a").inGroupSwitch("fan.a"))
    }
}
