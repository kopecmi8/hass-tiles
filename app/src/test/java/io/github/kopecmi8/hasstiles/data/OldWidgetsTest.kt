package io.github.kopecmi8.hasstiles.data

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Widgets saved up to 0.9.3, when groups were still saved as rooms and their tiles had a temperature and a humidity. */
class OldWidgetsTest {

    @Test
    fun `only the names change, the settings stay, and what isn't known too`() {
        assertEquals(NEW, OldWidgets.updated(OLD))
        assertEquals(NEW, OldWidgets.updated(NEW))
        val group = WidgetConfigStore.decode(OldWidgets.updated(OLD)).items[1]
        assertTrue(group.isGroup)
        assertEquals(GroupTile(showLights = false), group.groupTile)
        assertEquals(mapOf("switch.room" to MemberSettings(name = "roomSwitch", groupSwitch = true)), group.memberSettings)
    }

    @Test
    fun `an editor's draft from before the update is renamed too`() {
        assertEquals("""{"base":$NEW,"groupBase":{"entityId":"hasstiles_group.a"}}""", OldWidgets.updated("""{"base":$OLD,"groupBase":{"entityId":"hasstiles_room.a"}}"""))
    }

    /** A group's tile settings and the rest of it, saved by an older version, as they are read now. */
    private fun group(tile: String, rest: String = """"members":["light.a","sensor.t"]"""): WidgetItem {
        val updated = OldWidgets.updated("""{"items":[{"entityId":"hasstiles_group.a",$rest,"groupTile":$tile}]}""")
        assertEquals("once is enough", updated, OldWidgets.updated(updated))
        assertFalse("\"temperature\"" in updated || "\"humidity\"" in updated)
        return WidgetConfigStore.decode(updated).items.single()
    }

    @Test
    fun `a tile's temperature and humidity become one setting, off when both were`() {
        val off = group("""{"temperature":"none","humidity":"none","showLights":false,"iconAction":"NONE","scene":null,"main":"light.a"}""")
        assertEquals(GroupTile(showReadings = false, showLights = false, iconAction = GroupIconAction.NONE, main = "light.a"), off.groupTile)
        assertEquals(listOf("light.a", "sensor.t"), off.members)
        listOf("""{"temperature":null,"humidity":null}""", """{"temperature":"none","humidity":null}""", """{"humidity":"none"}""")
            .forEach { assertEquals(GroupTile(), group(it).groupTile) }
    }

    @Test
    fun `sensors picked for a tile become chips, first in the group when they weren't in it`() {
        val outside = group("""{"temperature":"climate.hall","humidity":"sensor.h"}""")
        assertEquals(listOf("climate.hall", "sensor.h", "light.a", "sensor.t"), outside.members)
        assertEquals(listOf("climate.hall", "sensor.h"), outside.chipMembers)
        assertEquals(GroupTile(), outside.groupTile)

        val inside = group(
            """{"temperature":"sensor.t","humidity":"none"}""",
            """"members":["light.a","sensor.t"],"memberSettings":{"sensor.t":{"name":"Air"},"light.a":{"name":"Lamp"}}""",
        )
        assertEquals(listOf("light.a", "sensor.t"), inside.members)
        assertEquals(mapOf("sensor.t" to MemberSettings(name = "Air", style = ItemStyle.CHIP), "light.a" to MemberSettings(name = "Lamp")), inside.memberSettings)
        assertTrue(inside.tile.showReadings)
    }

    @Test
    fun `a picked sensor whose row has conditions stays a row`() {
        val away = MemberSettings(visibility = listOf(ConnectionCondition(home = false)))
        val group = group(
            """{"temperature":"sensor.t","humidity":null}""",
            """"members":["light.a","sensor.t"],"memberSettings":{"sensor.t":{"visibility":[{"condition":"connection","home":false}]}}""",
        )
        assertEquals(mapOf("sensor.t" to away), group.memberSettings)
        assertEquals(GroupTile(), group.groupTile)
    }

    @Test
    fun `what can't be read stays as it is`() {
        listOf("", "{", "room", "[\"room\"]", """{"title":"room"}""", """{"items":["room",{"entityId":["hasstiles_room.a"],"memberSettings":"room"}]}""")
            .forEach { assertEquals(it, OldWidgets.updated(it)) }
    }

    @Test
    fun `all saved widgets are renamed once, copies kept aside too`() = runBlocking {
        val old = preferencesOf(
            stringPreferencesKey("widget_1") to OLD,
            stringPreferencesKey("widget_2") to NEW,
            stringPreferencesKey("widget_3") to "{room",
            stringPreferencesKey("unreadable_widget_2") to OLD,
            booleanPreferencesKey("other") to true,
        )
        assertTrue(OldWidgetsMigration.shouldMigrate(old))

        val migrated = OldWidgetsMigration.migrate(old)

        assertEquals(
            mapOf("widget_1" to NEW, "widget_2" to NEW, "widget_3" to "{room", "unreadable_widget_2" to NEW, "other" to true),
            migrated.asMap().mapKeys { it.key.name },
        )
        assertFalse(OldWidgetsMigration.shouldMigrate(migrated))
    }

    private companion object {
        const val OLD = """{"title":"My room","items":[{"entityId":"light.room","name":"roomTile","roomTile":null},""" +
            """{"entityId":"hasstiles_room.ab12cd34","style":"CHIP","members":["switch.room"],""" +
            """"memberSettings":{"switch.room":{"name":"roomSwitch","roomSwitch":true}},"roomTile":{"showLights":false},"later":{"x":1.50}}],"more":1}"""
        const val NEW = """{"title":"My room","items":[{"entityId":"light.room","name":"roomTile","groupTile":null},""" +
            """{"entityId":"hasstiles_group.ab12cd34","style":"CHIP","members":["switch.room"],""" +
            """"memberSettings":{"switch.room":{"name":"roomSwitch","groupSwitch":true}},"groupTile":{"showLights":false},"later":{"x":1.50}}],"more":1}"""
    }
}
