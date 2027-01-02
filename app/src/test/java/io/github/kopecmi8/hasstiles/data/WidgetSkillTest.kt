package io.github.kopecmi8.hasstiles.data

import io.github.kopecmi8.hasstiles.widget.TileColor
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** `skills/hass-tiles-widget`, from which an AI agent writes a backup file, has to keep up with the app. */
class WidgetSkillTest {
    // Tests run in the module's folder.
    private val skill = File("../skills/hass-tiles-widget/SKILL.md").readText()
    private fun block(language: String) = skill.substringAfter("\n```$language\n").substringBefore("\n```")

    @Test
    fun `the example loads with everything in it`() {
        val example = HaJson.parseToJsonElement(block("json")) as JsonObject
        val widget = (WidgetBackup.read(block("json")) as WidgetBackup.Content.Widgets).widgets.single()
        assertKept((example.getValue("widgets") as JsonArray).single(), HaJson.parseToJsonElement(WidgetConfigStore.encode(widget)), "widget")
    }

    @Test
    fun `the check knows every setting`() {
        val check = block("python")
        listOf(
            WidgetConfig.serializer(), WidgetItem.serializer(), GroupTile.serializer(), MemberSettings.serializer(),
            ItemAction.serializer(), StateCondition.serializer(), ConnectionCondition.serializer(),
        ).flatMap { it.descriptor.elementNames }.forEach { assertTrue("$it is missing", "\"$it\"" in check) }
        (TileContent.entries + GroupIconAction.entries + ItemStyle.entries + TapMode.entries + ConfirmMode.entries)
            .forEach { assertTrue("$it is missing", "\"$it\"" in check) }
        TileColor.entries.forEach { assertTrue("${it.id} is missing", "\"${it.id}\"" in check) }
        ActionType.serializer().descriptor.elementNames.forEach { assertTrue("$it is missing", "\"$it\"" in check) }
    }

    /** That [loaded] has all of [written]: a setting the app doesn't know is skipped without an error. */
    private fun assertKept(written: JsonElement, loaded: JsonElement?, where: String) {
        when (written) {
            is JsonObject -> written.forEach { (key, value) -> assertKept(value, (loaded as? JsonObject)?.get(key), "$where.$key") }
            is JsonArray -> {
                assertEquals(where, written.size, (loaded as? JsonArray)?.size)
                written.forEachIndexed { index, value -> assertKept(value, (loaded as JsonArray)[index], "$where[$index]") }
            }
            else -> assertEquals(where, written, loaded)
        }
    }
}
