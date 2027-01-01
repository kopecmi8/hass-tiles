package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.data.ConfirmMode
import io.github.kopecmi8.hasstiles.data.ConnectionCondition
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.MemberSettings
import io.github.kopecmi8.hasstiles.data.StateCondition
import io.github.kopecmi8.hasstiles.data.GroupTile
import io.github.kopecmi8.hasstiles.data.TapMode
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorDraftTest {

    private val kitchen = WidgetItem("hasstiles_room.k1", name = "Kitchen", members = listOf("light.a", "light.b"))
    private val coffee = WidgetItem("switch.coffee")
    private val saved = WidgetConfig("Home", listOf(kitchen, coffee))

    @Test
    fun `an editor without edits shows what was saved elsewhere`() {
        val draft = EditorDraft.open(saved, null)
        val now = saved.copy(items = listOf(kitchen.copy(name = "Kitchen B"), coffee))
        draft.rebase(now)
        assertEquals(now, draft.edited())
        assertEquals(now, draft.base)
        assertFalse(draft.hasEdits)
    }

    @Test
    fun `when the widget was added stays and is no edit`() {
        val draft = EditorDraft.open(saved.copy(createdAt = 5), null)
        assertFalse(draft.hasEdits)
        draft.title = "Home Y"
        assertEquals(saved.copy(title = "Home Y", createdAt = 5), draft.edited())
    }

    @Test
    fun `the editor's own edits stay on top of what was saved elsewhere`() {
        // The issue #12 case: a title typed in the app's editor, then the group renamed from its sheet.
        val draft = EditorDraft.open(saved, null)
        draft.title = "Home Y"
        draft.rebase(saved.copy(items = listOf(kitchen.copy(name = "Kitchen B"), coffee)))
        assertEquals("Home Y", draft.title)
        assertEquals("Kitchen B", draft.items.first().name)
        // Saving writes just the title: the group stays as saved.
        assertEquals(WidgetConfig("Home Y", listOf(kitchen.copy(name = "Kitchen B"), coffee)), draft.edited())
    }

    @Test
    fun `hiding the name is an edit, kept when the widget is saved elsewhere and when the name is cleared`() {
        val named = saved.copy(title = "Solar")
        val draft = EditorDraft.open(named, null)
        draft.titleHidden = true
        assertTrue(draft.hasEdits)
        draft.rebase(named.copy(items = listOf(coffee)))
        assertEquals(named.copy(items = listOf(coffee), titleHidden = true), draft.edited())
        draft.title = " "
        assertEquals(saved.copy(title = null, items = listOf(coffee), titleHidden = true), draft.edited())

        // The app is killed with the field empty: the next name typed is still hidden.
        val restored = EditorDraft.restore(draft.snapshot())
        restored.title = "Garden"
        assertEquals(null, restored.edited().shownTitle)
    }

    @Test
    fun `a hidden name changed here stays hidden when it is cleared elsewhere`() {
        val hidden = saved.copy(title = "Solar", titleHidden = true)
        val draft = EditorDraft.open(hidden, null)
        draft.title = "Solar 2"
        val other = EditorDraft.open(hidden, null)
        other.title = ""
        draft.rebase(other.edited())
        assertEquals("Solar 2", draft.edited().title)
        assertEquals(null, draft.edited().shownTitle)
    }

    @Test
    fun `hiding the name elsewhere shows in the editor`() {
        val named = saved.copy(title = "Solar")
        val draft = EditorDraft.open(named, null)
        draft.rebase(named.copy(titleHidden = true))
        assertTrue(draft.titleHidden)
        assertFalse(draft.hasEdits)
    }

    @Test
    fun `a title being typed is left as typed when the title wasn't changed elsewhere`() {
        val draft = EditorDraft.open(saved, null)
        draft.title = "Home "
        draft.rebase(saved.copy(items = listOf(coffee)))
        assertEquals("Home ", draft.title)
    }

    @Test
    fun `an open group's editor shows what was saved elsewhere, with its edits on top`() {
        val draft = EditorDraft.open(saved, null)
        draft.openGroup(kitchen.entityId)
        val group = draft.group!!
        group.name = "Cuisine"
        draft.rebase(saved.copy(items = listOf(kitchen.copy(members = listOf("light.a", "light.b", "light.c")), coffee)))
        assertEquals("Cuisine", group.name)
        assertEquals(listOf("light.a", "light.b", "light.c"), group.members.toList())
        draft.closeGroup(keep = true)
        assertNull(draft.group)
        assertEquals(kitchen.copy(name = "Cuisine", members = listOf("light.a", "light.b", "light.c")), draft.items.first())
    }

    @Test
    fun `a group's tile setting changed elsewhere shows in its open editor`() {
        val draft = EditorDraft.open(saved, kitchen.entityId)
        assertTrue(draft.groupAlone)
        val tile = GroupTile(temperature = GroupTile.HIDDEN)
        draft.rebase(saved.copy(items = listOf(kitchen.copy(groupTile = tile), coffee)))
        assertEquals(tile, draft.group!!.tile)
        assertEquals(kitchen.copy(groupTile = tile), draft.group!!.base)
    }

    @Test
    fun `a group saved from the list's editor leaves nothing unsaved but the list's own edits`() {
        val draft = EditorDraft.open(saved, null)
        draft.title = "Home Y"
        draft.openGroup(kitchen.entityId)
        val group = draft.group!!
        group.settings["light.a"] = MemberSettings(groupSwitch = false)
        val savedGroup = group.edited()
        draft.closeGroup(keep = true)
        // The group was saved at once (saveItemEdits); the editor takes that save in.
        draft.rebase(saved.copy(items = listOf(savedGroup, coffee)))
        assertEquals(WidgetConfig("Home Y", listOf(savedGroup, coffee)), draft.edited())
        assertEquals(listOf(savedGroup, coffee), draft.base.items)
    }

    @Test
    fun `a cancelled group's editor leaves the list as it was`() {
        val draft = EditorDraft.open(saved, null)
        draft.openGroup(kitchen.entityId)
        draft.group!!.members.remove("light.b")
        draft.closeGroup(keep = false)
        assertEquals(saved, draft.edited())
    }

    @Test
    fun `a new group goes at the end of the list, with one id throughout`() {
        val draft = EditorDraft.open(saved, null)
        draft.openGroup(null)
        val group = draft.group!!
        assertNull(group.base)
        group.name = "Hall"
        group.members.add("light.hall")
        val id = group.edited().entityId
        assertEquals(id, group.edited().entityId)
        assertTrue(id.startsWith(WidgetItem.GROUP_PREFIX))
        draft.closeGroup(keep = true)
        assertEquals(WidgetItem(id, name = "Hall", members = listOf("light.hall")), draft.items.last())
    }

    @Test
    fun `a group has edits only once something is changed, also one saved in another form`() {
        // Defaults spelled out, which this editor saves as none.
        val spelledOut = kitchen.copy(tap = TapMode.CONTROLS, groupTile = GroupTile(), memberSettings = mapOf("light.a" to MemberSettings()))
        val group = GroupDraft(spelledOut)
        assertFalse(group.hasEdits)
        group.members.add("light.c")
        assertTrue(group.hasEdits)

        val new = GroupDraft(null)
        assertFalse(new.hasEdits)
        new.name = "Hall"
        assertTrue(new.hasEdits)
    }

    @Test
    fun `an item's dialog applies just its edits, onto the item as it is when it closes`() {
        val draft = EditorDraft.open(saved, null)
        val opened = draft.items[1]
        draft.rebase(saved.copy(items = listOf(kitchen, coffee.copy(name = "Coffee"))))
        draft.editItem(opened, opened.copy(style = ItemStyle.CHIP))
        assertEquals(coffee.copy(name = "Coffee", style = ItemStyle.CHIP), draft.items[1])
    }

    @Test
    fun `a member's dialog applies just its edits, onto the member as it is when it closes`() {
        // The review's case: the member renamed elsewhere while its dialog was open here.
        val draft = EditorDraft.open(saved, kitchen.entityId)
        val group = draft.group!!
        val opened = group.settings["light.a"] ?: MemberSettings()
        draft.rebase(saved.copy(items = listOf(kitchen.copy(memberSettings = mapOf("light.a" to MemberSettings(name = "Ceiling"))), coffee)))
        group.editMember("light.a", opened, opened.copy(groupSwitch = false))
        assertEquals(MemberSettings(name = "Ceiling", groupSwitch = false), group.settings["light.a"])
    }

    @Test
    fun `a member's dialog put back to default leaves no settings`() {
        val draft = EditorDraft.open(saved.copy(items = listOf(kitchen.copy(memberSettings = mapOf("light.a" to MemberSettings(name = "X"))))), kitchen.entityId)
        val group = draft.group!!
        group.editMember("light.a", MemberSettings(name = "X"), MemberSettings())
        assertNull(group.settings["light.a"])
    }

    @Test
    fun `an item removed elsewhere goes from an editor that didn't change it`() {
        val draft = EditorDraft.open(saved, null)
        draft.rebase(saved.copy(items = listOf(kitchen)))
        assertEquals(listOf(kitchen), draft.items.toList())
    }

    @Test
    fun `a group opened alone that isn't on the widget opens the list`() {
        val draft = EditorDraft.open(saved, "hasstiles_room.gone")
        assertNull(draft.group)
        assertFalse(draft.groupAlone)
    }

    @Test
    fun `the draft survives the process going, and follows what was saved meanwhile`() {
        val draft = EditorDraft.open(saved, null)
        draft.title = "Home Y"
        draft.openGroup(kitchen.entityId)
        draft.group!!.settings["light.a"] = MemberSettings(name = "Ceiling")
        val json = HaJson.encodeToString(EditorDraft.Snapshot.serializer(), draft.snapshot())

        val restored = EditorDraft.restore(HaJson.decodeFromString(EditorDraft.Snapshot.serializer(), json))
        restored.rebase(saved.copy(items = listOf(kitchen.copy(name = "Kitchen B"), coffee)))
        assertEquals("Home Y", restored.title)
        assertEquals("Kitchen B", restored.group!!.name)
        assertEquals(MemberSettings(name = "Ceiling"), restored.group!!.settings["light.a"])
    }

    @Test
    fun `a member's dialog turning on its confirmation keeps a name given elsewhere`() {
        val draft = EditorDraft.open(saved, kitchen.entityId)
        val group = draft.group!!
        val opened = group.settings["light.a"] ?: MemberSettings()
        draft.rebase(saved.copy(items = listOf(kitchen.copy(memberSettings = mapOf("light.a" to MemberSettings(name = "Ceiling"))), coffee)))
        group.editMember("light.a", opened, opened.copy(confirm = ConfirmMode.DIALOG))
        assertEquals(MemberSettings(name = "Ceiling", confirm = ConfirmMode.DIALOG), group.settings["light.a"])
        draft.closeGroup(keep = true)
        assertEquals(ConfirmMode.DIALOG, draft.items.first().member("light.a").confirm)
    }

    @Test
    fun `a member's dialog hiding its row button keeps a name given elsewhere`() {
        val group = GroupDraft(kitchen.copy(members = listOf("cover.blind")))
        val opened = group.settings["cover.blind"] ?: MemberSettings()
        group.settings["cover.blind"] = MemberSettings(name = "Blind")
        group.editMember("cover.blind", opened, opened.copy(rowButton = false))
        assertEquals(MemberSettings(name = "Blind", rowButton = false), group.settings["cover.blind"])
        assertFalse(group.edited().showsRowButton("cover.blind"))
    }

    @Test
    fun `an item's dialog turning on its confirmation applies onto the item as it is when it closes`() {
        val draft = EditorDraft.open(saved, null)
        val opened = draft.items[1]
        draft.rebase(saved.copy(items = listOf(kitchen, coffee.copy(name = "Coffee"))))
        draft.editItem(opened, opened.copy(confirm = ConfirmMode.DIALOG))
        assertEquals(coffee.copy(name = "Coffee", confirm = ConfirmMode.DIALOG), draft.items[1])
    }

    @Test
    fun `a group's area and its icon are kept, and follow what is saved elsewhere unless edited here`() {
        val saved = WidgetItem.group("Kitchen", "mdi:countertop", listOf("light.a"))
            .copy(areaId = "kitchen", areaIcon = "mdi:countertop", iconFromArea = true)
        val draft = GroupDraft(saved)
        // It shows its area's icon: none of its own.
        assertEquals("", draft.icon)
        assertEquals(saved, draft.edited())
        assertFalse(draft.hasEdits)

        // The area's icon changed in HA, saved meanwhile: the editor takes it.
        draft.rebase(saved.copy(icon = "mdi:stove", areaIcon = "mdi:stove"))
        assertEquals("mdi:stove", draft.areaIcon)
        assertEquals("", draft.icon)
        assertFalse(draft.hasEdits)

        // Filled in from another area here: that stays over what is saved meanwhile, icon and all.
        draft.areaId = "dining"
        draft.areaIcon = "mdi:table-chair"
        draft.rebase(saved.copy(icon = "mdi:fridge", areaIcon = "mdi:fridge"))
        assertEquals("dining", draft.edited().areaId)
        assertEquals("mdi:table-chair", draft.edited().areaIcon)
        assertEquals("mdi:table-chair", draft.edited().icon)

        // Its own icon picked here is saved as its own, even the area's.
        draft.icon = "mdi:lamp"
        assertEquals("mdi:lamp", draft.edited().icon)
        assertFalse(draft.edited().followsArea)
        draft.icon = "mdi:table-chair"
        assertFalse(draft.edited().followsArea)
        // Saved meanwhile with the area's icon changed: what was picked here stays in the field.
        draft.rebase(saved.copy(icon = "mdi:fridge", areaIcon = "mdi:fridge", name = "Kitchen 2"))
        assertEquals("mdi:table-chair", draft.icon)

        // No area: no area icon saved, and a blank icon is none.
        draft.icon = ""
        draft.areaId = null
        assertNull(draft.edited().areaIcon)
        assertNull(draft.edited().icon)
    }

    @Test
    fun `a group from an area saved by an earlier build without the area's icon as its own opens unedited`() {
        val earlier = WidgetItem.group("Kitchen", null, listOf("light.a")).copy(areaId = "kitchen", areaIcon = "mdi:countertop")
        val draft = GroupDraft(earlier)
        assertEquals("", draft.icon)
        assertFalse(draft.hasEdits)
    }

    @Test
    fun `a member's dialog changing its visibility applies onto the member as it is when it closes`() {
        val draft = EditorDraft.open(saved, kitchen.entityId)
        val group = draft.group!!
        val opened = group.settings["light.a"] ?: MemberSettings()
        draft.rebase(saved.copy(items = listOf(kitchen.copy(memberSettings = mapOf("light.a" to MemberSettings(name = "Ceiling"))), coffee)))
        val conditions = listOf(ConnectionCondition(home = true))
        group.editMember("light.a", opened, opened.copy(visibility = conditions))
        assertEquals(MemberSettings(name = "Ceiling", visibility = conditions), group.settings["light.a"])
    }

    @Test
    fun `a group's visibility is saved with it`() {
        val draft = EditorDraft.open(saved, kitchen.entityId)
        val conditions = listOf(StateCondition("person.michal", state = listOf("home")))
        draft.group!!.visibility = conditions
        draft.closeGroup(keep = true)
        assertEquals(conditions, draft.items.first { it.entityId == kitchen.entityId }.visibility)
    }

    @Test
    fun `a sensor picked for the tile by an older version is a chip in the group's editor, with no edits`() {
        val saved = WidgetItem.group("Hall", null, listOf("light.a")).copy(groupTile = GroupTile(temperature = "sensor.out"))
        val draft = GroupDraft(saved)
        assertFalse(draft.hasEdits)
        assertEquals(listOf("sensor.out", "light.a"), draft.members.toList())
        assertEquals(ItemStyle.CHIP, draft.settings["sensor.out"]?.style)

        // Saved elsewhere meanwhile: that comes in, and the chip isn't taken for an edit made here.
        draft.name = "Hallway"
        draft.rebase(saved.copy(members = listOf("light.a", "light.b")))
        assertEquals(listOf("sensor.out", "light.a", "light.b"), draft.members.toList())
        assertEquals("Hallway", draft.edited().name)
    }

    @Test
    fun `a member is made a chip and a row again`() {
        val draft = GroupDraft(WidgetItem.group("Hall", null, listOf("sensor.co2")))
        draft.setChip("sensor.co2", true)
        assertTrue(draft.hasEdits)
        assertEquals(listOf("sensor.co2"), draft.edited().chipMembers)
        // Its dialog keeps what it doesn't change.
        draft.editMember("sensor.co2", MemberSettings(style = ItemStyle.CHIP), MemberSettings(name = "Air", style = ItemStyle.CHIP))
        assertEquals(MemberSettings(name = "Air", style = ItemStyle.CHIP), draft.settings["sensor.co2"])
        draft.editMember("sensor.co2", MemberSettings(name = "Air", style = ItemStyle.CHIP), MemberSettings(style = ItemStyle.CHIP))
        draft.setChip("sensor.co2", false)
        assertFalse(draft.hasEdits)
    }
}
