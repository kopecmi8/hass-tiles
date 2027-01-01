package io.github.kopecmi8.hasstiles.data

import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import io.github.kopecmi8.hasstiles.widget.TapAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What tapping an item, and its tile's icon, does when set to something else than the default. */
class ItemActionTest {

    private val decode = WidgetConfigStore::decode

    /** A garage door's sensor on the tile; tapping it presses the button that opens the door. */
    private val garage = WidgetItem(
        "binary_sensor.garage_door",
        tapAction = ItemAction.entity("input_button.garage").copy(confirm = ConfirmMode.DIALOG),
    )

    @Test
    fun `an item with actions reads back as saved`() {
        val config = WidgetConfig(
            items = listOf(
                garage.copy(iconAction = ItemAction.MORE_INFO),
                WidgetItem("light.x", ItemStyle.CHIP, tap = TapMode.CONTROLS, tapAction = ItemAction.NONE),
            ),
        )
        assertEquals(config, decode(WidgetConfigStore.encode(config)))
    }

    @Test
    fun `actions are saved with Home Assistant's names`() {
        val saved = WidgetConfigStore.encode(WidgetConfig(items = listOf(garage)))
        assertTrue(saved, saved.contains(""""tapAction":{"action":"run-entity","entity":"input_button.garage","confirm":"DIALOG"}"""))
    }

    @Test
    fun `an item saved before actions has none and taps as before`() {
        val saved = """{"title":null,"items":[{"entityId":"cover.blinds","style":"TILE","name":null,"icon":null,"tap":"QUICK"}]}"""
        val item = decode(saved).items.single()
        assertNull(item.tapAction)
        assertNull(item.iconAction)
        assertEquals(ItemAction.QUICK_ACTION, item.effectiveTapAction)
        assertEquals(ItemAction.QUICK_ACTION, item.effectiveIconAction)
        assertEquals(ItemAction.MORE_INFO, WidgetItem("sensor.t").effectiveTapAction)
        assertEquals(ItemAction.QUICK_ACTION, WidgetItem("light.x", ItemStyle.CHIP).effectiveTapAction)
    }

    @Test
    fun `an action this version doesn't know opens the controls, triggering nothing`() {
        val saved = """{"items":[{"entityId":"binary_sensor.door","tapAction":{"action":"perform-action","entity":"script.x"}}]}"""
        val item = decode(saved).items.single()
        assertEquals(ActionType.MORE_INFO, item.effectiveTapAction.action)
        assertTrue(item.actionTargets.isEmpty())
    }

    @Test
    fun `running another entity without one named opens the controls`() {
        val item = WidgetItem("binary_sensor.door", tapAction = ItemAction(ActionType.RUN_ENTITY))
        assertEquals(ItemAction.MORE_INFO, item.effectiveTapAction)
        assertEquals(listOf("binary_sensor.door"), item.entityIds)
    }

    @Test
    fun `the entities an item runs are followed with it`() {
        val item = garage.copy(iconAction = ItemAction.entity("script.garage"))
        assertEquals(listOf("binary_sensor.garage_door", "input_button.garage", "script.garage"), item.entityIds)
    }

    @Test
    fun `a group has no actions of its own`() {
        val group = WidgetItem.group("Hall", null, listOf("light.a")).copy(tapAction = ItemAction.entity("script.x"))
        assertEquals(ItemAction.MORE_INFO, group.effectiveTapAction)
        assertFalse("script.x" in group.entityIds)
    }

    @Test
    fun `another entity run by a tap asks as its action is set`() {
        assertEquals(ConfirmMode.DIALOG, garage.confirmFor(listOf("input_button.garage"), "press"))
        assertEquals(ConfirmMode.NONE, garage.copy(tapAction = ItemAction.entity("input_button.garage")).confirmFor(listOf("input_button.garage"), "press"))
        // Not the item's own entity, which isn't set to ask.
        assertEquals(ConfirmMode.NONE, WidgetItem("cover.garage", tapAction = garage.tapAction).confirmFor(listOf("cover.garage"), "toggle"))
        // Stopping a door never waits for a dialog.
        val stopping = WidgetItem("binary_sensor.g", tapAction = ItemAction.entity("cover.g").copy(confirm = ConfirmMode.DIALOG))
        assertEquals(ConfirmMode.NONE, stopping.confirmFor(listOf("cover.g"), "stop_cover"))
    }

    @Test
    fun `asking first is set for the entities a tap runs too, those that can ask`() {
        val item = WidgetItem("binary_sensor.door", tapAction = ItemAction.entity("script.open"), iconAction = ItemAction.entity("light.porch"))
        val asking = item.withConfirm(true)
        assertEquals(ConfirmMode.DIALOG, asking.tapAction?.confirm)
        assertEquals(ConfirmMode.NONE, asking.iconAction?.confirm)
        assertEquals(ConfirmMode.NONE, asking.confirm)
        assertTrue(asking.asksFirst)
        assertEquals(item, asking.withConfirm(false))
        assertFalse(item.asksFirst)
    }

    @Test
    fun `a tap running another entity is saved as opening the controls for older versions`() {
        val chip = WidgetItem("binary_sensor.door", ItemStyle.CHIP).withTapAction(ItemAction.entity("script.open"), hasQuickAction = false)
        assertEquals(TapMode.CONTROLS, chip.tap)
        val tile = WidgetItem("binary_sensor.door").withTapAction(ItemAction.entity("script.open"), hasQuickAction = false)
        // Saved for a tile too: made a chip later, an older version still only opens it.
        assertEquals(TapMode.CONTROLS, tile.tap)
        assertEquals(TapMode.CONTROLS, tile.copy(style = ItemStyle.CHIP).tapMode)
        // Back to a default: kept in tap, as before.
        val back = tile.withTapAction(ItemAction.MORE_INFO, hasQuickAction = false)
        assertEquals(WidgetItem("binary_sensor.door"), back)
        assertEquals(WidgetItem("light.x", tap = TapMode.QUICK), WidgetItem("light.x", tapAction = ItemAction.NONE).withTapAction(ItemAction.QUICK_ACTION, true))
    }

    @Test
    fun `what is shown for the state is saved, for a member too, and not at all when it isn't set`() {
        val group = WidgetItem.group("Bath", null, emptyList())
            .withMembers(listOf("climate.x"), mapOf("climate.x" to MemberSettings(stateContent = listOf("temperature"))))
        val config = WidgetConfig(items = listOf(WidgetItem("climate.x", stateContent = listOf("state", "temperature")), group))
        val read = WidgetConfigStore.decode(WidgetConfigStore.encode(config))
        assertEquals(config, read)
        assertEquals(listOf("temperature"), read.items[1].member("climate.x").shownContent)
        assertFalse("stateContent" in WidgetConfigStore.encode(WidgetConfig(items = listOf(WidgetItem("climate.x")))))
    }

    @Test
    fun `a picked color is saved, for a member too, and not at all when it isn't set`() {
        val group = WidgetItem.group("Bath", null, emptyList())
            .withMembers(listOf("switch.x"), mapOf("switch.x" to MemberSettings(color = "red")))
        val config = WidgetConfig(items = listOf(WidgetItem("switch.x", color = "teal"), group))
        val read = WidgetConfigStore.decode(WidgetConfigStore.encode(config))
        assertEquals(config, read)
        assertEquals("red", read.items[1].member("switch.x").color)
        assertFalse("color" in WidgetConfigStore.encode(WidgetConfig(items = listOf(WidgetItem("switch.x")))))
    }

    @Test
    fun `what is shown for the state merges with what was saved meanwhile`() {
        val base = WidgetItem("climate.x")
        val renamed = base.copy(name = "Bath")
        assertEquals(renamed.copy(stateContent = listOf("temperature")), renamed.withEdits(base, base.copy(stateContent = listOf("temperature"))))
        val set = renamed.copy(stateContent = listOf("temperature"))
        assertEquals(renamed, set.withEdits(base.copy(stateContent = listOf("temperature")), base))
    }

    @Test
    fun `the icon's default is saved as none`() {
        assertNull(WidgetItem("light.x").withIconAction(ItemAction.QUICK_ACTION, true).iconAction)
        assertEquals(ItemAction.MORE_INFO, WidgetItem("light.x").withIconAction(ItemAction.MORE_INFO, true).iconAction)
        // Without a quick action, the icon opens the controls anyway.
        assertNull(WidgetItem("sensor.t").withIconAction(ItemAction.MORE_INFO, false).iconAction)
        assertEquals(ItemAction.entity("script.x"), WidgetItem("sensor.t").withIconAction(ItemAction.entity("script.x"), false).iconAction)
    }

    @Test
    fun `a lock or a robot opens its controls until a tap is set to act`() {
        for (id in listOf("lock.door", "vacuum.robot", "lawn_mower.garden")) {
            val saved = """{"items":[{"entityId":"$id","style":"TILE"},{"entityId":"$id","style":"CHIP"}]}"""
            decode(saved).items.forEach {
                assertEquals(ItemAction.MORE_INFO, it.effectiveTapAction)
                assertEquals(ItemAction.MORE_INFO, it.effectiveIconAction)
            }
            for (style in ItemStyle.entries) {
                val item = WidgetItem(id, style)
                val set = item.withTapAction(ItemAction.QUICK_ACTION, true).withIconAction(ItemAction.QUICK_ACTION, true)
                val read = decode(WidgetConfigStore.encode(WidgetConfig(items = listOf(set)))).items.single()
                assertEquals(ItemAction.QUICK_ACTION, read.effectiveTapAction)
                assertEquals(ItemAction.QUICK_ACTION, read.effectiveIconAction)
                // Back to opening the controls, it is saved as before it was set.
                assertEquals(item, read.withTapAction(ItemAction.MORE_INFO, true).withIconAction(ItemAction.MORE_INFO, true))
            }
            val group = WidgetItem.group("Hall", null, listOf(id)).withMembers(listOf(id), mapOf(id to MemberSettings(style = ItemStyle.CHIP)))
            assertEquals(ItemAction.MORE_INFO, group.member(id).effectiveTapAction)
        }
    }

    @Test
    fun `an action set in the editor merges into the item as saved meanwhile`() {
        val base = WidgetItem("binary_sensor.door")
        val edited = base.copy(tapAction = ItemAction.entity("script.open"))
        val savedMeanwhile = base.copy(name = "Door")
        assertEquals(savedMeanwhile.copy(tapAction = ItemAction.entity("script.open")), savedMeanwhile.withEdits(base, edited))
    }

    @Test
    fun `a group's member taps as its settings say, and what it runs is followed with the group`() {
        val settings = MemberSettings(tapAction = ItemAction.entity("input_button.garage"), iconAction = ItemAction.MORE_INFO)
        val group = WidgetItem.group("Garage", null, listOf("binary_sensor.garage_door", "light.garage"))
            .withMembers(listOf("binary_sensor.garage_door", "light.garage"), mapOf("binary_sensor.garage_door" to settings))
        val door = group.member("binary_sensor.garage_door")
        assertEquals(ItemAction.entity("input_button.garage"), door.effectiveTapAction)
        assertEquals(ItemAction.MORE_INFO, door.effectiveIconAction)
        assertEquals(listOf("binary_sensor.garage_door", "light.garage", "input_button.garage"), group.entityIds)
        assertEquals(group, decode(WidgetConfigStore.encode(WidgetConfig(items = listOf(group)))).items.single())
    }

    @Test
    fun `a member's action asks as it is set`() {
        val settings = MemberSettings(tapAction = ItemAction.entity("script.open").copy(confirm = ConfirmMode.DIALOG))
        val group = WidgetItem.group("Hall", null, listOf("binary_sensor.door")).withMembers(listOf("binary_sensor.door"), mapOf("binary_sensor.door" to settings))
        assertEquals(ConfirmMode.DIALOG, group.member("binary_sensor.door").confirmFor(listOf("script.open"), "toggle"))
    }

    @Test
    fun `a member without actions saves as before`() {
        val saved = WidgetConfigStore.encode(WidgetConfig(items = listOf(WidgetItem.group("Hall", null, listOf("light.a")).withMembers(listOf("light.a"), mapOf("light.a" to MemberSettings(name = "Lamp"))))))
        assertTrue(saved, saved.contains(""""light.a":{"name":"Lamp","icon":null,"tap":null,"groupSwitch":null,"confirm":"NONE"}"""))
    }

    @Test
    fun `another entity's quick action runs only once its state is known and it is available`() {
        assertEquals(
            TapAction.Service("input_button", "press", entityIds = listOf("input_button.garage")),
            EntityPresenter.quickActionOf("input_button.garage", EntityState("input_button.garage", "unknown")),
        )
        // Not in Home Assistant (removed, or not read yet): the tap opens the controls instead.
        assertNull(EntityPresenter.quickActionOf("script.gone", null))
        assertNull(EntityPresenter.quickActionOf("script.x", EntityState("script.x", "unavailable")))
        assertNull(EntityPresenter.quickActionOf("sensor.t", EntityState("sensor.t", "20")))
    }
}
