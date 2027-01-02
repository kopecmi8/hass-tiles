package io.github.kopecmi8.hasstiles.data

import io.github.kopecmi8.hasstiles.data.WidgetItem.Companion.groupSwitchDefault
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A group member has an item's settings. Adding one to [WidgetItem] or [MemberSettings] fails here
 * until it is added everywhere a member's would otherwise be lost without a word.
 */
class MemberSettingsTest {

    /** Every setting of a member, each other than its default. */
    private val all = MemberSettings(
        name = "Lamp",
        icon = "mdi:lamp",
        tap = TapMode.CONTROLS,
        groupSwitch = false,
        confirm = ConfirmMode.DIALOG,
        tapAction = ItemAction.entity("script.open"),
        iconAction = ItemAction.NONE,
        stateContent = listOf("brightness"),
        color = "teal",
        visibility = listOf(ConnectionCondition(home = true)),
        style = ItemStyle.CHIP,
        rowButton = false,
    )

    /** The saved names of what [settings] has other than the default. */
    private fun set(settings: MemberSettings): Set<String> =
        (Json { encodeDefaults = false }.encodeToJsonElement(settings) as JsonObject).keys

    private fun names(descriptor: SerialDescriptor) = descriptor.elementNames.toSet()

    @Test
    fun `these tests try every setting`() {
        assertEquals("add the new setting to `all` above", names(MemberSettings.serializer().descriptor), set(all))
    }

    @Test
    fun `a member has every setting of an item but those of a group`() {
        val ofGroups = setOf("members", "memberSettings", "groupTile", "areaId", "areaIcon", "iconFromArea")
        assertEquals(
            names(WidgetItem.serializer().descriptor) - ofGroups - "entityId",
            names(MemberSettings.serializer().descriptor) - "groupSwitch" - "rowButton",
        )
    }

    @Test
    fun `no setting is lost on the way to the dialog and back`() {
        assertTrue(groupSwitchDefault("light.a"))
        assertEquals(all, MemberSettings.of(all.toItem("light.a"), groupSwitch = false, rowButton = false))
        // The default isn't kept, so it can still change.
        assertEquals(all.copy(groupSwitch = null, rowButton = null), MemberSettings.of(all.toItem("light.a"), groupSwitch = true, rowButton = true))
    }

    @Test
    fun `edits take every setting changed, and only those`() {
        val none = MemberSettings()
        assertEquals(all, none.withEdits(none, all))
        assertEquals(none, all.withEdits(all, none))
        assertEquals(all, all.withEdits(none, none))
        assertEquals(all.copy(name = "Mine"), all.withEdits(none, none.copy(name = "Mine")))
    }

    @Test
    fun `an entity to run picked here is run, whatever the tap was set to do elsewhere`() {
        val base = MemberSettings(tapAction = ItemAction.entity("script.a"))
        val mine = MemberSettings(tapAction = ItemAction.entity("script.b"))
        val elsewhere = MemberSettings(name = "Lamp", tapAction = ItemAction.NONE)
        assertEquals(mine.copy(name = "Lamp"), elsewhere.withEdits(base, mine))
        // The same for an item on the widget itself.
        assertEquals(
            mine.copy(name = "Lamp").toItem("light.a"),
            elsewhere.toItem("light.a").withEdits(base.toItem("light.a"), mine.toItem("light.a")),
        )
    }

    @Test
    fun `asking first set on one side stays with the entity picked on the other`() {
        fun runs(entity: String, confirm: ConfirmMode) = MemberSettings(tapAction = ItemAction.entity(entity).copy(confirm = confirm))
        val base = runs("script.a", ConfirmMode.NONE)
        val asks = runs("script.a", ConfirmMode.DIALOG)
        val other = runs("script.b", ConfirmMode.NONE)
        val both = runs("script.b", ConfirmMode.DIALOG)
        assertEquals(both, asks.withEdits(base, other))
        assertEquals(both, other.withEdits(base, asks))
        assertEquals(both.toItem("light.a"), asks.toItem("light.a").withEdits(base.toItem("light.a"), other.toItem("light.a")))
        // A tap that does nothing has nothing to ask about.
        val nothing = MemberSettings(tapAction = ItemAction.NONE)
        assertEquals(nothing, asks.withEdits(base, nothing))
        assertEquals(nothing, nothing.withEdits(base, asks))
        // It asked already, and the entity picked here goes on asking, whatever was set elsewhere.
        assertEquals(both, nothing.withEdits(asks, both))
        assertEquals(both, both.withEdits(asks, base))
        // Set from the default on both sides.
        assertEquals(both, both.withEdits(MemberSettings(), other))
        // Turned off here, with nothing changed elsewhere, it is off.
        assertEquals(other, asks.withEdits(asks, other))
    }
}
