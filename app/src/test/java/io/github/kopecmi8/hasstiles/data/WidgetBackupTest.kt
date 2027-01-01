package io.github.kopecmi8.hasstiles.data

import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The backup file: what goes in comes back, and files from other versions. */
class WidgetBackupTest {

    private fun widgets(text: String) = (WidgetBackup.read(text) as WidgetBackup.Content.Widgets).widgets

    @Test
    fun `widgets come back as they were saved`() {
        val saved = listOf(FULL, WidgetConfig(items = listOf(WidgetItem("light.a"))))
        assertEquals(saved, widgets(WidgetBackup.write(saved.map(WidgetConfigStore::encode), "1.0")))
    }

    /** See [WidgetBackup]: a file like this one may be loaded years later. Never change it; add another one. */
    @Test
    fun `a backup from format 1 is read whole`() {
        val text = javaClass.getResource("/backups/format-1.json")!!.readText()
        assertEquals(listOf(FULL), widgets(text))
    }

    @Test
    fun `a backup with picked colors is read whole`() {
        val text = javaClass.getResource("/backups/format-1-colors.json")!!.readText()
        val group = WidgetItem(
            WidgetItem.GROUP_PREFIX + "1a2b3c4d", name = "Kitchen", color = "purple",
            members = listOf("switch.kettle"), memberSettings = mapOf("switch.kettle" to MemberSettings(color = "red")),
        )
        assertEquals(listOf(WidgetConfig(items = listOf(WidgetItem("switch.pump", color = "teal"), group))), widgets(text))
    }

    /** A setting none of the files has could be renamed without a test noticing, and be lost from old backups. */
    @Test
    fun `every setting is set in one of the files`() {
        val set = mutableSetOf<String>()
        fun collect(json: JsonElement) {
            when (json) {
                is JsonArray -> json.forEach(::collect)
                is JsonObject -> json.forEach { (name, value) ->
                    if (value != JsonNull && value != JsonArray(emptyList()) && value != JsonObject(emptyMap())) set += name
                    collect(value)
                }
                else -> Unit
            }
        }
        File(javaClass.getResource("/backups")!!.toURI()).listFiles()!!.forEach { collect(HaJson.parseToJsonElement(it.readText())) }
        listOf(WidgetConfig.serializer(), WidgetItem.serializer(), GroupTile.serializer(), MemberSettings.serializer(), ItemAction.serializer())
            .forEach { assertEquals(it.descriptor.serialName, emptySet<String>(), it.descriptor.elementNames.toSet() - set) }
    }

    @Test
    fun `what this version can't read is in the file too, and doesn't take the rest with it`() {
        val partly = """{"items":[{"entityId":"light.a"},{"entityId":["light.b"]}],"later":{"x":1}}"""
        val text = WidgetBackup.write(listOf(partly, "{"), null)
        assertTrue("light.b" in text && "later" in text)
        assertEquals(listOf(WidgetConfig(items = listOf(WidgetItem("light.a")))), widgets(text))
    }

    @Test
    fun `a file from a newer format, or another file, is told apart`() {
        val text = WidgetBackup.write(listOf(WidgetConfigStore.encode(FULL)), "1.0")
        assertTrue(WidgetBackup.read("\uFEFF$text") is WidgetBackup.Content.Widgets)
        assertEquals(WidgetBackup.Content.TooNew, WidgetBackup.read(text.replace("\"format\": 1", "\"format\": 2")))
        listOf("", "{", "[]", "{}", "hello", """{"app":"other","format":1,"widgets":[{}]}""", WidgetBackup.write(emptyList(), "1.0"), text.dropLast(20))
            .forEach { assertEquals(it, WidgetBackup.Content.NotBackup, WidgetBackup.read(it)) }
    }

    @Test
    fun `an entity that a file changed by hand has twice is loaded once`() {
        val group = WidgetItem.group("Hall", null, listOf("light.a", "light.b", "light.a"))
        val text = WidgetBackup.write(listOf(WidgetConfigStore.encode(WidgetConfig(items = listOf(group, WidgetItem("light.a"), WidgetItem("light.a"))))), null)
        assertEquals(listOf(group.copy(members = listOf("light.a", "light.b")), WidgetItem("light.a")), widgets(text).single().items)
    }

    @Test
    fun `a copied group has an id of its own`() {
        val group = FULL.items.first { it.isGroup }
        val copy = group.copied()
        assertTrue(copy.isGroup)
        assertFalse(copy.entityId == group.entityId)
        assertEquals(group, copy.copy(entityId = group.entityId))
        assertEquals(WidgetItem("light.a"), WidgetItem("light.a").copied())
    }

    private companion object {
        /** A widget with every kind of setting. */
        val FULL = WidgetConfig(
            title = "Home",
            titleHidden = true,
            tileContent = TileContent.NAME,
            transparentBackground = true,
            transparentTiles = true,
            createdAt = 1_798_000_000_000,
            items = listOf(
                WidgetItem("sensor.power", ItemStyle.CHIP, name = "Solar", icon = WidgetItem.NO_ICON, stateContent = listOf(WidgetItem.STATE, "voltage")),
                WidgetItem(
                    "binary_sensor.garage", icon = "mdi:garage", tap = TapMode.CONTROLS, confirm = ConfirmMode.DIALOG,
                    tapAction = ItemAction(ActionType.RUN_ENTITY, "button.garage", ConfirmMode.DIALOG), iconAction = ItemAction.NONE,
                    visibility = listOf(
                        StateCondition("person.a", state = listOf("home")),
                        StateCondition("sun.sun", attribute = "elevation", stateNot = listOf("0")),
                        ConnectionCondition(home = true),
                    ),
                ),
                WidgetItem(
                    WidgetItem.GROUP_PREFIX + "1a2b3c4d", name = "Kitchen", icon = "mdi:fridge",
                    members = listOf("light.kitchen", "switch.kettle"),
                    memberSettings = mapOf("switch.kettle" to MemberSettings(
                        name = "Kettle", icon = "mdi:kettle", tap = TapMode.CONTROLS, groupSwitch = true, confirm = ConfirmMode.DIALOG,
                        tapAction = ItemAction.NONE, iconAction = ItemAction(ActionType.RUN_ENTITY, "script.tea"),
                        stateContent = listOf("power"), visibility = listOf(StateCondition("person.a", state = listOf("home"))),
                        style = ItemStyle.CHIP, rowButton = false,
                    )),
                    groupTile = GroupTile(
                        showReadings = false, showLights = false, iconAction = GroupIconAction.ENTITY, scene = "cover.garage",
                        main = "light.kitchen", confirm = mapOf("cover.garage" to ConfirmMode.DIALOG),
                    ),
                    areaId = "kitchen", areaIcon = "mdi:fridge", iconFromArea = true,
                ),
            ),
        )
    }
}
