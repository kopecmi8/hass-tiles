package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.data.ConfirmMode
import io.github.kopecmi8.hasstiles.data.ItemAction
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.TapMode
import io.github.kopecmi8.hasstiles.data.WidgetItem
import org.junit.Assert.assertEquals
import org.junit.Test

/** What an entity's dialog in the widget editor offers for its tap and icon, and what saving makes of it. */
class ActionChoicesTest {

    @Test
    fun `the dialog opens on what the item does now`() {
        assertEquals(TapChoice.CONTROLS, tapChoiceOf(WidgetItem("light.x"), true))
        assertEquals(TapChoice.QUICK, tapChoiceOf(WidgetItem("light.x", ItemStyle.CHIP), true))
        // A chip of a sensor has no quick action: it opens the controls.
        assertEquals(TapChoice.CONTROLS, tapChoiceOf(WidgetItem("sensor.t", ItemStyle.CHIP), false))
        assertEquals(TapChoice.ENTITY, tapChoiceOf(WidgetItem("sensor.t", tapAction = ItemAction.entity("script.x")), false))
        assertEquals(TapChoice.NONE, tapChoiceOf(WidgetItem("sensor.t", tapAction = ItemAction.NONE), false))
        assertEquals(IconChoice.QUICK, iconChoiceOf(WidgetItem("light.x"), true))
        assertEquals(IconChoice.CONTROLS, iconChoiceOf(WidgetItem("sensor.t"), false))
        assertEquals(IconChoice.ENTITY, iconChoiceOf(WidgetItem("sensor.t", iconAction = ItemAction.entity("script.x")), false))
    }

    @Test
    fun `left as it was, the item saves as it was`() {
        listOf(
            WidgetItem("light.x"),
            WidgetItem("light.x", ItemStyle.CHIP),
            WidgetItem("light.x", tap = TapMode.QUICK, iconAction = ItemAction.MORE_INFO),
            WidgetItem("sensor.t", ItemStyle.CHIP),
            WidgetItem("lock.door"),
            WidgetItem("lock.door", ItemStyle.CHIP),
            WidgetItem("lock.door", tap = TapMode.QUICK, iconAction = ItemAction.QUICK_ACTION),
        ).forEach { item ->
            val hasQuick = !item.entityId.startsWith("sensor.")
            assertEquals(
                item,
                item.withChoices(tapChoiceOf(item, hasQuick), null, iconChoiceOf(item, hasQuick), null, hasQuick),
            )
        }
    }

    @Test
    fun `a garage door's sensor set to press its button`() {
        val item = WidgetItem("binary_sensor.garage_door")
            .withChoices(TapChoice.ENTITY, "input_button.garage", IconChoice.ENTITY, "input_button.garage", false)
            .withConfirm(true)
        assertEquals(ItemAction.entity("input_button.garage").copy(confirm = ConfirmMode.DIALOG), item.tapAction)
        assertEquals(item.tapAction, item.iconAction)
        assertEquals(listOf("binary_sensor.garage_door", "input_button.garage"), item.entityIds)
    }

    @Test
    fun `running another entity with none picked keeps the default`() {
        val item = WidgetItem("sensor.t").withChoices(TapChoice.ENTITY, null, IconChoice.ENTITY, null, false)
        assertEquals(WidgetItem("sensor.t"), item)
        // For a lock that is opening its controls, not unlocking it.
        assertEquals(WidgetItem("lock.door"), WidgetItem("lock.door").withChoices(TapChoice.ENTITY, null, IconChoice.ENTITY, null, true))
    }

    @Test
    fun `the same entity picked again keeps how it asks`() {
        val item = WidgetItem("sensor.t", tapAction = ItemAction.entity("script.x").copy(confirm = ConfirmMode.DIALOG))
        val again = item.withChoices(TapChoice.ENTITY, "script.x", IconChoice.CONTROLS, null, false)
        assertEquals(ConfirmMode.DIALOG, again.tapAction?.confirm)
        val other = item.withChoices(TapChoice.ENTITY, "script.y", IconChoice.CONTROLS, null, false)
        assertEquals(ConfirmMode.NONE, other.tapAction?.confirm)
    }
}
