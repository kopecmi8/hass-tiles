package io.github.kopecmi8.hasstiles.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.kopecmi8.hasstiles.data.ConfirmMode
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.MemberSettings
import io.github.kopecmi8.hasstiles.data.GroupTile
import io.github.kopecmi8.hasstiles.data.TapMode
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.widget.hasQuickAction
import kotlinx.serialization.Serializable

/**
 * The widget editor's one copy of what it is editing: the widget's list and, while one is open, a
 * group's editor. Each keeps the edits made in it on top of its [base], what it was taken from.
 *
 * When the widget is saved elsewhere (a group's sheet, the launcher's editor, ...), [rebase] puts
 * these edits on top of what is saved now, so the editor shows it, and saving later undoes nothing.
 */
internal class EditorDraft private constructor(base: WidgetConfig, edited: WidgetConfig) {

    /** The widget as saved when the edits here were last put on top of it. */
    var base: WidgetConfig by mutableStateOf(base)
        private set

    /** The title as typed; saved trimmed, and blank as none. */
    var title by mutableStateOf(edited.title.orEmpty())

    /** Whether the widget doesn't show the title. Kept also without one, for the next one typed. */
    var titleHidden by mutableStateOf(edited.titleHidden)

    /** What the tiles show. */
    var tileContent by mutableStateOf(edited.tileContent)

    /** What the wallpaper shows through. */
    var transparency by mutableStateOf(edited.transparency)

    /** The widget's items as edited here. */
    val items = mutableStateListOf(*edited.items.toTypedArray())

    /** The group's editor open now, if any. */
    var group by mutableStateOf<GroupDraft?>(null)
        private set

    /** Whether the group's editor was opened from the group's sheet, alone: it saves just the group. */
    var groupAlone by mutableStateOf(false)
        private set

    /** Whether what is here came from a backup ([load]). */
    private var loaded by mutableStateOf(false)

    /** The widget as it would be saved now. */
    fun edited(): WidgetConfig = base.copy(
        title = title.trim().ifBlank { null },
        titleHidden = titleHidden,
        items = items.toList(),
        tileContent = tileContent,
    ).withTransparency(transparency)

    /** Whether saving would change anything, or a group's editor is open. */
    val hasEdits: Boolean get() = edited() != base || group?.hasEdits == true

    /**
     * Whether the item [id] is on the widget as saved, so its own Save saves it at once. One just added
     * to the list, as all are when a widget is being added, is only added by the list's Save.
     * So is everything loaded from a backup, also an entity that the widget has too: its Save would put
     * the backup's settings on the widget before the user decided to.
     */
    fun isSaved(id: String): Boolean = !loaded && base.items.any { it.entityId == id }

    /** Opens the editor of the group [id], or of a new group when null. */
    fun openGroup(id: String?) {
        group = GroupDraft(id?.let { groupId -> items.firstOrNull { it.entityId == groupId && it.isGroup } })
    }

    /** Closes the group's editor; with [keep], its edits go into the list. */
    fun closeGroup(keep: Boolean) {
        val open = group ?: return
        if (keep) {
            val edited = open.edited()
            val index = items.indexOfFirst { it.entityId == edited.entityId }
            if (index >= 0) items[index] = edited else items.add(edited)
        }
        group = null
        groupAlone = false
    }

    /**
     * Puts the edits from the dialog of the item [before] (as the dialog got it) to [after] on top
     * of that item as it is here now, which may have been rebased while the dialog was open.
     */
    fun editItem(before: WidgetItem, after: WidgetItem) {
        val index = items.indexOfFirst { it.entityId == before.entityId }
        if (index >= 0) items[index] = items[index].withEdits(before, after)
    }

    /** Puts everything of [config], a widget from a backup, in place of what is here. Only saving changes the widget. */
    fun load(config: WidgetConfig) {
        title = config.title.orEmpty()
        titleHidden = config.titleHidden
        tileContent = config.tileContent
        transparency = config.transparency
        items.clear()
        items.addAll(config.items.map { it.copied() })
        loaded = true
    }

    /** Puts the edits made here on top of [saved], the widget as saved now. */
    fun rebase(saved: WidgetConfig) {
        if (saved == base) return
        val edited = edited()
        val rebased = saved.withEdits(base, edited)
        base = saved
        if (rebased.title != edited.title) title = rebased.title.orEmpty()
        if (rebased.titleHidden != edited.titleHidden) titleHidden = rebased.titleHidden
        tileContent = rebased.tileContent
        transparency = rebased.transparency
        if (rebased.items != edited.items) {
            items.clear()
            items.addAll(rebased.items)
        }
        // The group's editor goes on from the group as the list has it now. One removed elsewhere
        // keeps its edits: saving it puts it back, which is what the user asked for then.
        group?.let { open -> open.base?.let { was -> items.firstOrNull { it.entityId == was.entityId }?.let(open::rebase) } }
    }

    /** What survives the process going: enough to rebuild this, then [rebase] it on what is saved then. */
    fun snapshot() = Snapshot(base, edited(), group?.base, group?.edited(), groupAlone, loaded)

    @Serializable
    data class Snapshot(
        val base: WidgetConfig,
        val edited: WidgetConfig,
        val groupBase: WidgetItem? = null,
        val groupEdited: WidgetItem? = null,
        val groupAlone: Boolean = false,
        val loaded: Boolean = false,
    )

    companion object {
        /** The editor on [saved]; with [groupId], in that group's editor alone, if the widget has it. */
        fun open(saved: WidgetConfig, groupId: String?): EditorDraft = EditorDraft(saved, saved).apply {
            if (groupId != null && items.any { it.isGroup && it.entityId == groupId }) {
                openGroup(groupId)
                groupAlone = true
            }
        }

        fun restore(snapshot: Snapshot): EditorDraft = EditorDraft(snapshot.base, snapshot.edited).apply {
            loaded = snapshot.loaded
            snapshot.groupEdited?.let {
                group = GroupDraft(snapshot.groupBase, it)
                groupAlone = snapshot.groupAlone
            }
        }
    }
}

/**
 * A group's editor's copy of the group: [base] is the group it opened on (null for a new one), and the
 * fields its edits. [rebase] puts them on top of the group as it is now. A sensor picked for the
 * group's tile by an older version is a chip here ([WidgetItem.withPickedReadingsAsChips]).
 */
internal class GroupDraft(base: WidgetItem?, edited: WidgetItem? = base) {

    /** What the fields start from. */
    private val start: WidgetItem? = edited?.withPickedReadingsAsChips()

    var base: WidgetItem? = base
        private set

    /** Its id: a new group gets one now, so it keeps it through every edit. */
    private val id: String = start?.entityId ?: WidgetItem.group("", null, emptyList()).entityId

    /**
     * The name and the group's own icon as typed; saved trimmed. A blank icon is the default: the
     * area's icon for a group from an area, saved as its icon too ([WidgetItem.followsArea]).
     */
    var name by mutableStateOf(start?.name.orEmpty())
    var icon by mutableStateOf(start?.ownIcon.orEmpty())
    val members = mutableStateListOf(*start?.members.orEmpty().toTypedArray())
    val settings = mutableStateMapOf<String, MemberSettings>().apply { putAll(start?.memberSettings.orEmpty()) }
    var tile by mutableStateOf(start?.tile ?: GroupTile())
    var tap by mutableStateOf(start?.tapMode ?: TapMode.CONTROLS)

    /** When the group shows on the widget. */
    var visibility by mutableStateOf(start?.visibility.orEmpty())

    /** The Home Assistant area it was filled in from, and that area's icon as last read. */
    var areaId by mutableStateOf(start?.areaId)
    var areaIcon by mutableStateOf(start?.areaIcon)

    /** The group as it would be saved now, but for its name being required. */
    fun edited(): WidgetItem {
        val group = (base ?: WidgetItem(id))
            .copy(
                entityId = id,
                name = name.trim(),
                icon = icon.trim().ifBlank { null } ?: areaIcon.takeIf { areaId != null },
                iconFromArea = icon.isBlank() && areaId != null,
                groupTile = tile.withoutUnusedConfirm(members).takeUnless { it.isDefault },
                areaId = areaId,
                areaIcon = areaIcon.takeIf { areaId != null },
                visibility = visibility,
            )
            .withMembers(members.toList(), settings)
        return group.withTap(tap, hasQuickAction(group))
    }

    /** Whether [entityId] asks first: a member's own setting, and the tile's for an entity that isn't one. */
    private fun confirmOf(entityId: String): ConfirmMode =
        if (entityId in members) settings[entityId]?.confirm ?: ConfirmMode.NONE else tile.confirmOf(entityId)

    private fun setConfirm(entityId: String, mode: ConfirmMode) {
        if (entityId !in members) {
            tile = tile.withConfirm(entityId, mode)
            return
        }
        val edited = (settings[entityId] ?: MemberSettings()).copy(confirm = mode)
        if (edited.isDefault) settings.remove(entityId) else settings[entityId] = edited
    }

    /** Adds a member; one that asks first as the tile's main entity, say, goes on asking. */
    fun addMember(entityId: String) {
        val confirm = confirmOf(entityId)
        members.add(entityId)
        setConfirm(entityId, confirm)
    }

    /** Removes a member; still the tile's main entity or run by its icon, it goes on asking first if it did. */
    fun removeMember(entityId: String) {
        val confirm = confirmOf(entityId)
        members.remove(entityId)
        setConfirm(entityId, confirm)
    }

    /**
     * Makes [ids] the group's members instead of those it has, with default settings but for [chips].
     * A main entity that isn't among them goes too: it was the previous members'. What the tile
     * still has goes on asking first.
     */
    fun replaceMembers(ids: List<String>, chips: Set<String>) {
        val confirm = setOfNotNull(tile.main, tile.scene).associateWith(::confirmOf)
        members.clear()
        members.addAll(ids)
        settings.clear()
        chips.forEach { setChip(it, true) }
        if (tile.main !in ids) tile = tile.withMain(null)
        confirm.forEach(::setConfirm)
    }

    /** Makes the member [entityId] a chip at the top of the group's sheet, or a row again. */
    fun setChip(entityId: String, chip: Boolean) {
        val edited = (settings[entityId] ?: MemberSettings()).copy(style = if (chip) ItemStyle.CHIP else ItemStyle.TILE)
        if (edited.isDefault) settings.remove(entityId) else settings[entityId] = edited
    }

    /** Whether [entityId] is a member of the group as it was taken; one just added isn't. */
    fun hadMember(entityId: String): Boolean = base?.let { entityId in it.members } == true

    /** The group as it was taken, with just its member [entityId]'s settings as they are here; null if it had no such member. */
    fun savedWith(entityId: String): WidgetItem? = base?.takeIf { hadMember(entityId) && entityId in members }?.let { was ->
        was.withMembers(was.members, was.memberSettings + (entityId to (settings[entityId] ?: MemberSettings())))
    }

    /**
     * Whether leaving would lose anything. Compared as this editor saves the group, so one saved in
     * another form (by an older version, say) has no edits until something is changed; a new group has
     * some once anything is filled in.
     */
    val hasEdits: Boolean get() = edited() != (base?.let(::GroupDraft) ?: GroupDraft(WidgetItem(id))).edited()

    /**
     * Puts the edits from a member's dialog, from [before] (its settings as the dialog got them) to
     * [after], on top of that member's settings as they are here now: a setting the dialog left as
     * it was keeps what may have been saved elsewhere while it was open.
     */
    fun editMember(entityId: String, before: MemberSettings, after: MemberSettings) {
        val merged = (settings[entityId] ?: MemberSettings()).withEdits(before, after)
        if (merged.isDefault) settings.remove(entityId) else settings[entityId] = merged
    }

    /** Puts the edits made here on top of [now], the group as it is now. */
    fun rebase(now: WidgetItem) {
        val was = base ?: return
        if (now == was) return
        val edited = edited()
        // In this editor's form on both sides, so picked sensors turned chips don't count as edits.
        val rebased = now.withPickedReadingsAsChips().withEdits(was.withPickedReadingsAsChips(), edited)
        base = now
        if (rebased.name.orEmpty() != edited.name.orEmpty()) name = rebased.name.orEmpty()
        if (rebased.ownIcon != edited.ownIcon) icon = rebased.ownIcon.orEmpty()
        if (rebased.members != edited.members) {
            members.clear()
            members.addAll(rebased.members)
        }
        if (rebased.memberSettings != edited.memberSettings) {
            settings.clear()
            settings.putAll(rebased.memberSettings)
        }
        if (rebased.tile != edited.tile) tile = rebased.tile
        if (rebased.tapMode != edited.tapMode) tap = rebased.tapMode
        if (rebased.areaId != edited.areaId) areaId = rebased.areaId
        if (rebased.areaIcon != edited.areaIcon) areaIcon = rebased.areaIcon
        if (rebased.visibility != edited.visibility) visibility = rebased.visibility
    }
}
