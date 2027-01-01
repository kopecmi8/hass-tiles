package io.github.kopecmi8.hasstiles.data

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Widgets saved up to 0.9.3, when groups were still saved as rooms. */
class RoomNamesTest {

    @Test
    fun `only the names change, the settings stay, and what isn't known too`() {
        assertEquals(NEW, RoomNames.renamed(OLD))
        assertEquals(NEW, RoomNames.renamed(NEW))
        val group = WidgetConfigStore.decode(RoomNames.renamed(OLD)).items[1]
        assertTrue(group.isGroup)
        assertEquals(GroupTile(showLights = false), group.groupTile)
        assertEquals(mapOf("switch.room" to MemberSettings(name = "roomSwitch", groupSwitch = true)), group.memberSettings)
    }

    @Test
    fun `an editor's draft from before the update is renamed too`() {
        assertEquals("""{"base":$NEW,"groupBase":{"entityId":"hasstiles_group.a"}}""", RoomNames.renamed("""{"base":$OLD,"groupBase":{"entityId":"hasstiles_room.a"}}"""))
    }

    @Test
    fun `what can't be read stays as it is`() {
        listOf("", "{", "room", "[\"room\"]", """{"title":"room"}""", """{"items":["room",{"entityId":["hasstiles_room.a"],"memberSettings":"room"}]}""")
            .forEach { assertEquals(it, RoomNames.renamed(it)) }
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
        assertTrue(RoomNamesMigration.shouldMigrate(old))

        val migrated = RoomNamesMigration.migrate(old)

        assertEquals(
            mapOf("widget_1" to NEW, "widget_2" to NEW, "widget_3" to "{room", "unreadable_widget_2" to NEW, "other" to true),
            migrated.asMap().mapKeys { it.key.name },
        )
        assertFalse(RoomNamesMigration.shouldMigrate(migrated))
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
