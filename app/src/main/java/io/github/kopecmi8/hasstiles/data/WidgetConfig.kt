package io.github.kopecmi8.hasstiles.data

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.kopecmi8.hasstiles.ha.Area
import io.github.kopecmi8.hasstiles.widget.HassTilesWidgetReceiver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import java.util.UUID

@Serializable
enum class ItemStyle { TILE, CHIP }

/** What tapping a tile (or chip) does: open the control sheet, or the quick action (toggle, run, press). */
@Serializable
enum class TapMode { CONTROLS, QUICK }

/**
 * What an [ItemAction] does. [MORE_INFO] and [NONE] are named as in Home Assistant's `tap_action`; the other two
 * say what the app does, which is not always a toggle:
 * - [MORE_INFO] opens the item's controls;
 * - [QUICK_ACTION] does the item's own quick action (toggle, run, press), or opens its controls if it has none;
 * - [RUN_ENTITY] does the quick action of another entity, [ItemAction.entity]: a garage door's
 *   sensor on the tile, a script or button run by the tap;
 * - [NONE] does nothing.
 * A value this version doesn't know (one saved by a newer version) reads as [MORE_INFO], which
 * triggers nothing ([ItemAction.action]'s default, through the lenient reading of saved widgets).
 */
@Serializable
enum class ActionType {
    @SerialName("more-info") MORE_INFO,
    @SerialName("quick-action") QUICK_ACTION,
    @SerialName("run-entity") RUN_ENTITY,
    @SerialName("none") NONE,
}

/**
 * What tapping an item, or its icon, does when set to something else than the default
 * ([WidgetItem.tapAction], [WidgetItem.iconAction]). [entity] is the entity an
 * [ActionType.RUN_ENTITY] runs, and [confirm] whether running it asks first.
 */
@Serializable
data class ItemAction(
    val action: ActionType = ActionType.MORE_INFO,
    val entity: String? = null,
    val confirm: ConfirmMode = ConfirmMode.NONE,
) {
    /** The other entity this runs; null for any other action, or one saved without its entity. */
    val target: String? get() = entity?.takeIf { action == ActionType.RUN_ENTITY && it.isNotBlank() }

    /** This action as it is carried out: one that runs another entity but names none opens the controls. */
    val effective: ItemAction get() = if (action == ActionType.RUN_ENTITY && target == null) MORE_INFO else this

    /** This action asking before it runs its entity, or not, as [WidgetItem.withConfirm] does it for the item's own. */
    fun withConfirm(askFirst: Boolean): ItemAction = copy(
        confirm = when {
            !askFirst || target?.let { WidgetItem.confirmable(it) } != true -> ConfirmMode.NONE
            confirm != ConfirmMode.NONE -> confirm
            else -> ConfirmMode.DIALOG
        },
    )

    companion object {
        val MORE_INFO = ItemAction(ActionType.MORE_INFO)
        val QUICK_ACTION = ItemAction(ActionType.QUICK_ACTION)
        val NONE = ItemAction(ActionType.NONE)

        /** Runs [entityId]'s quick action. */
        fun entity(entityId: String) = ItemAction(ActionType.RUN_ENTITY, entityId)
    }
}

/**
 * Whether triggering an entity (a tap's quick action, a button or switch in its controls) asks the
 * user first: not at all, or in a dialog. Kept a mode rather than a yes/no so a stronger one (the
 * screen lock, say) can be added; it goes last, since [WidgetItem.confirmFor] takes the strictest.
 * A version that doesn't know a saved mode asks with a dialog ([ConfirmModeSerializer]).
 */
@Serializable(with = ConfirmModeSerializer::class)
enum class ConfirmMode { NONE, DIALOG }

/**
 * Saves a [ConfirmMode] by its name. A name this version doesn't know (a stronger mode saved by a
 * newer version, before a downgrade) reads as [ConfirmMode.DIALOG]: still asking, never less.
 */
internal object ConfirmModeSerializer : KSerializer<ConfirmMode> {
    override val descriptor = PrimitiveSerialDescriptor("ConfirmMode", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: ConfirmMode) = encoder.encodeString(value.name)
    override fun deserialize(decoder: Decoder): ConfirmMode =
        decoder.decodeString().let { name -> ConfirmMode.entries.firstOrNull { it.name == name } } ?: ConfirmMode.DIALOG
}

/**
 * One entity placed on a widget. [name] and [icon] override what Home Assistant reports.
 * [tap] null follows the style: a tile opens its controls (its icon does the quick action), a chip
 * does the quick action straight away. A lock or a robot opens its controls either way until set otherwise
 * ([quickByDefault]).
 *
 * A group is an item of its own: [entityId] starts with [GROUP_PREFIX] (no Home Assistant entity
 * does) and [members] are the entities the user put in it, in the order the group shows them. Its
 * tile sums them up, and tapping it, chip or tile, opens a sheet with just those. [memberSettings]
 * holds a member's own name, icon and tap, for the members that have any. [groupTile] says what the
 * group's tile shows and what its icon does; null, as for a group saved before it existed, is the
 * default. [tapAction] and [iconAction], for an entity's item, are what tapping it and its tile's
 * icon do when set to something else than the default: e.g. a garage door's sensor on the tile
 * whose tap presses the button that opens it. [tap] says what tapping it does otherwise; with a
 * [tapAction] it is saved as opening the controls, which is what a version that doesn't know
 * [tapAction] then does, so it never triggers the item's own entity instead. [confirm] is whether triggering the entity asks first ([confirmFor]). [areaId] is the
 * Home Assistant area the group was filled in from, and [areaIcon] that area's icon as last read. A
 * group that shows its area's icon ([followsArea], marked by [iconFromArea]) has it in [icon] too,
 * kept up to date: a version that doesn't know areas, or drops them when it saves, still shows it.
 * [visibility] is when the item shows on the widget ([isShown]); a member's is in its settings.
 * [stateContent] is what an entity's item shows for its state, named as the tile card's `state_content`
 * in Home Assistant is: [STATE] and attributes by name, in the order shown. Null is the state as the
 * app words it, which has an attribute with it for some (a light's brightness).
 * [color] is the color it has while it is on, a [TileColor] by its id; null is the one it has by its state.
 *
 * The names of these fields are what is saved, in backups too ([WidgetBackup]): never rename one.
 */
@Serializable
data class WidgetItem(
    val entityId: String,
    val style: ItemStyle = ItemStyle.TILE,
    val name: String? = null,
    val icon: String? = null,
    val tap: TapMode? = null,
    val confirm: ConfirmMode = ConfirmMode.NONE,
    val members: List<String> = emptyList(),
    val memberSettings: Map<String, MemberSettings> = emptyMap(),
    val groupTile: GroupTile? = null,
    val areaId: String? = null,
    val areaIcon: String? = null,
    val iconFromArea: Boolean = false,
    // Not saved while unset, so a widget without actions saves as before them.
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val tapAction: ItemAction? = null,
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val iconAction: ItemAction? = null,
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val stateContent: List<String>? = null,
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val color: String? = null,
    // Left out while empty, so a widget without conditions is saved as before them.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER) val visibility: List<VisibilityCondition> = emptyList(),
) {
    /**
     * Whether this is one of the app's groups ([GROUP_PREFIX]). Not Home Assistant's `group.`
     * entities (group helpers, light groups): those are entities like any other here.
     */
    val isGroup: Boolean get() = entityId.startsWith(GROUP_PREFIX)

    /**
     * Whether this group shows its area's icon, following it as it changes in HA: no icon of its own.
     * Marked as such, not told by its icon being the area's: one picked for the group itself can be
     * the same. A group from an area saved without its icon (by a build before it was kept) has none.
     */
    val followsArea: Boolean get() = areaId != null && (icon == null || iconFromArea)

    /** The icon picked for this item itself; null when it shows its area's, or the default. */
    val ownIcon: String? get() = icon.takeUnless { followsArea }

    /** The name of the icon set for this item, without `mdi:`; null for the default one, also when it is set to have none. */
    val iconName: String? get() = icon?.trim()?.removePrefix("mdi:")?.takeUnless { it.isBlank() || it == NO_ICON }

    /**
     * Whether this chip is set to be just its text ([NO_ICON]). Only a chip can be: one made a tile again
     * has the default icon there, and stays without one if it is a chip later.
     */
    val hidesIcon: Boolean get() = style == ItemStyle.CHIP && icon == NO_ICON

    /**
     * This item for another widget than it was made on: a group gets an id of its own, as a group is
     * looked up by it among all the widgets ([WidgetConfigStore.findGroup]).
     */
    fun copied(): WidgetItem = if (isGroup) copy(entityId = newGroupId()) else this

    /** This item as saved now: a group that shows its area's icon has it as its icon, marked so. */
    internal fun withAreaIconSaved(): WidgetItem = when {
        followsArea -> if (icon == areaIcon && iconFromArea) this else copy(icon = areaIcon, iconFromArea = true)
        iconFromArea -> copy(iconFromArea = false)
        else -> this
    }

    /** The members of this group shown as chips at the top of its sheet, as the widget's own chips are. */
    val chipMembers: List<String> get() = members.filter { memberSettings[it]?.style == ItemStyle.CHIP }

    /** The entity whose state this item shows: its own, or a group's main one ([GroupTile.main]); a group without one only has its id. */
    val stateEntityId: String get() = groupTile?.main?.takeIf { isGroup } ?: entityId

    /** A group's tile settings, the default ones if it has none. */
    val tile: GroupTile get() = groupTile ?: GroupTile()

    /**
     * What this item shows: the group's members and the entities its tile uses without them being
     * members, or the entity itself.
     */
    val entityIds: List<String>
        get() = (
            (
                if (isGroup) members + tile.entityIds + members.flatMap { member(it).actionTargets }
                else listOf(entityId) + actionTargets
            ) +
                visibility.flatMap { it.entityIds } +
                memberSettings.filterKeys { it in members }.values.flatMap { s -> s.visibility.flatMap { it.entityIds } }
            ).distinct()

    /**
     * Whether this item shows now, with the entities' [states] as last known and [home] whether Home
     * Assistant is reached at home (null while not known); see [VisibilityCondition].
     */
    fun isShown(states: Map<String, EntityState>, home: Boolean?): Boolean = visibility.allMet(states, home)

    /** Whether any condition of this item, or of a member, looks at where the app connects from. */
    val followsConnection: Boolean
        get() = (visibility + memberSettings.values.flatMap { it.visibility }).any { it is ConnectionCondition }

    /**
     * The actions set for this item ([tapAction], [iconAction]); a group has none of its own: its
     * tile has [groupTile].
     */
    private val customActions: List<ItemAction> get() = if (isGroup) emptyList() else listOfNotNull(tapAction, iconAction)

    /**
     * The other entities tapping this item runs, so their names and states are kept at hand; a
     * group's members' are in [entityIds].
     */
    val actionTargets: List<String> get() = customActions.mapNotNull { it.target }.distinct()

    /** What tapping this item (a tile or chip) does: as set, otherwise as [tapMode] says. */
    val effectiveTapAction: ItemAction
        get() = tapAction?.takeUnless { isGroup }?.effective
            ?: if (tapMode == TapMode.QUICK) ItemAction.QUICK_ACTION else ItemAction.MORE_INFO

    /** What tapping this tile's icon does: as set, otherwise [defaultIconAction]. */
    val effectiveIconAction: ItemAction get() = iconAction?.takeUnless { isGroup }?.effective ?: defaultIconAction

    /** What tapping this tile's icon does unless set: the quick action, or for a lock or a robot ([quickByDefault]) opens the controls. */
    val defaultIconAction: ItemAction get() = if (quickByDefault(entityId)) ItemAction.QUICK_ACTION else ItemAction.MORE_INFO

    /**
     * This item, tapped, doing [action]: the default (open the controls, or the quick action, as
     * [tap] says) is kept in [tap] as before, any other action in [tapAction]. With one, [tap] is
     * saved as opening the controls, also for a tile, so that a version that doesn't know
     * [tapAction] opens the controls, even after the tile is made a chip.
     */
    fun withTapAction(action: ItemAction, hasQuickAction: Boolean): WidgetItem = when (action.effective.action) {
        ActionType.MORE_INFO -> copy(tapAction = null).withTap(TapMode.CONTROLS, hasQuickAction)
        ActionType.QUICK_ACTION -> copy(tapAction = null).withTap(TapMode.QUICK, hasQuickAction)
        // Saved even where it is the style's default: made a chip later, it still opens the controls there.
        ActionType.RUN_ENTITY, ActionType.NONE -> copy(tapAction = action, tap = TapMode.CONTROLS)
    }

    /**
     * This tile's icon doing [action]; the default, [defaultIconAction] (or opening the controls for
     * an entity without a quick action), is saved as none.
     */
    fun withIconAction(action: ItemAction, hasQuickAction: Boolean): WidgetItem = copy(
        iconAction = when (action.effective.action) {
            ActionType.QUICK_ACTION, ActionType.MORE_INFO ->
                action.effective.takeIf { hasQuickAction && it.action != defaultIconAction.action }
            ActionType.RUN_ENTITY, ActionType.NONE -> action
        },
    )

    /** What this item shows for its state when set to something else than the default: [stateContent]. */
    val shownContent: List<String>? get() = stateContent?.takeUnless { isGroup || it.isEmpty() }

    val defaultTap: TapMode get() = if (style == ItemStyle.CHIP && !isGroup && quickByDefault(entityId)) TapMode.QUICK else TapMode.CONTROLS
    val tapMode: TapMode get() = tap ?: defaultTap

    /**
     * This item tapping as [mode]. The style's default is stored as null, so it keeps following
     * the style; so is anything for an entity without a quick action, which only opens controls.
     */
    fun withTap(mode: TapMode, hasQuickAction: Boolean): WidgetItem =
        copy(tap = mode.takeIf { hasQuickAction && it != defaultTap })

    /**
     * Whether this group asks before it triggers [entityId]: a member as it is set itself, another one
     * its tile's icon runs as the tile says ([GroupTile.confirm]).
     */
    private fun groupConfirm(entityId: String): ConfirmMode =
        if (entityId in members) memberSettings[entityId]?.confirm ?: ConfirmMode.NONE else tile.confirmOf(entityId)

    /**
     * A member of this group as an item of its own, with its style, name, icon, tap, actions,
     * confirmation, content and visibility. The main entity its sheet opens without being a member has none of
     * those: [GroupTile.confirm] is against a tap on the widget by mistake, not in an open sheet.
     */
    fun member(entityId: String): WidgetItem = (memberSettings[entityId] ?: MemberSettings()).toItem(entityId)

    /**
     * This item asking before it is triggered, or not, as an editor's switch says: on keeps a mode
     * the switch doesn't offer (a stronger one), off is [ConfirmMode.NONE]; an entity [confirmable]
     * says can't ask never does.
     */
    fun withConfirm(askFirst: Boolean): WidgetItem = copy(
        confirm = when {
            !askFirst || !confirmable(entityId) -> ConfirmMode.NONE
            confirm != ConfirmMode.NONE -> confirm
            else -> ConfirmMode.DIALOG
        },
        tapAction = tapAction?.withConfirm(askFirst),
        iconAction = iconAction?.withConfirm(askFirst),
    )

    /** Whether this item asks before anything it triggers: its own entity, or another one it runs. */
    val asksFirst: Boolean get() = confirm != ConfirmMode.NONE || customActions.any { it.confirm != ConfirmMode.NONE }

    /**
     * How the user confirms [service] called on [entityIds] from this item: as the entity is set,
     * or for a group (its switch, its tile's icon) as the strictest of the members called on, or as its tile
     * is set for an entity that isn't one ([GroupTile.confirm]); another
     * entity a tap on the item runs ([tapAction], [iconAction]) as that action is set. Only entities
     * that [confirmable] says can ask; stopping a cover, a valve or a robot never does.
     */
    fun confirmFor(entityIds: List<String>, service: String): ConfirmMode {
        return entityIds.filter { confirmable(it) && "${it.substringBefore('.')}.$service" !in NEVER_CONFIRMED }.maxOfOrNull { id ->
            when {
                isGroup -> groupConfirm(id)
                else -> maxOf(
                    if (id == entityId) confirm else ConfirmMode.NONE,
                    customActions.filter { it.target == id }.maxOfOrNull { it.confirm } ?: ConfirmMode.NONE,
                )
            }
        } ?: ConfirmMode.NONE
    }

    /**
     * This group with [ids] as its members, in that order, and their [settings]; only the settings
     * of members that differ from the defaults are kept.
     */
    fun withMembers(ids: List<String>, settings: Map<String, MemberSettings>): WidgetItem = copy(
        members = ids,
        memberSettings = ids.mapNotNull { id -> settings[id]?.takeUnless { it.isDefault }?.let { id to it } }.toMap(),
    )

    /**
     * Whether [entityId]'s row in the group's sheet has its button (play / pause, open / close, press...),
     * when it has one: unless the member is set not to.
     */
    fun showsRowButton(entityId: String): Boolean = memberSettings[entityId]?.rowButton ?: true

    /**
     * Whether the group's switch (in its sheet, and its tile's icon) turns [entityId] on and off:
     * as the member is set, otherwise lights do and the others that can (a plug, a fan) don't.
     */
    fun inGroupSwitch(entityId: String): Boolean =
        groupSwitchable(entityId) && (memberSettings[entityId]?.groupSwitch ?: groupSwitchDefault(entityId))

    /**
     * The edits an editor made to this item, from [base] to [edited], applied to this item as saved
     * now: each setting the editor changed is as it has it, the rest as saved, down to a group
     * member's own settings and the group tile's; e.g. a group made a chip in the editor keeps the
     * members its sheet gave it meanwhile, with their names. Goes by the saved form, so a setting
     * added later is merged too.
     */
    fun withEdits(base: WidgetItem, edited: WidgetItem): WidgetItem {
        if (edited == base) return this
        // A group showing its area's icon may have it saved in its icon or not (a build before that
        // was kept); compared alike, only a real change of icon counts as one.
        @Suppress("NAME_SHADOWING") val base = base.withAreaIconSaved()
        @Suppress("NAME_SHADOWING") val edited = edited.withAreaIconSaved()
        if (edited == base) return this
        // Defaults aren't saved: a default group tile is null, and a member with default settings
        // has none. Spelled out (for every member any side has), their settings merge one by one
        // too, and settings put back to default aren't taken as removed.
        val everyMember = base.members + edited.members + members
        fun form(item: WidgetItem) = HaJson.encodeToJsonElement(
            item.copy(
                groupTile = item.tile,
                memberSettings = everyMember.associateWith { item.memberSettings[it] ?: MemberSettings() },
            )
        )
        val merged = mergeEdits(form(base), form(edited), form(this)) ?: return this
        val item = HaJson.decodeFromJsonElement<WidgetItem>(merged).let {
            it.copy(groupTile = it.groupTile?.takeUnless(GroupTile::isDefault))
        }.let { it.withAreaEdits(base, edited) }
        // Settings only for members: one the editor removed may have got settings meanwhile.
        return if (item.isGroup) item.withMembers(item.members, item.memberSettings) else item
    }

    /**
     * A group's area, its icon and whether the group shows it go together, so the field-by-field merge
     * of [withEdits] is put right here: a group the editor set to show its area's icon (filled in from
     * an area, or back to the default) shows that area's icon as last read, not an icon saved
     * meanwhile for another area or for the group itself; one filled in from another area takes
     * that area's icon; one given its own icon here has that one, even when it is the area's.
     */
    private fun withAreaEdits(base: WidgetItem, edited: WidgetItem): WidgetItem {
        val areaChanged = edited.areaId != base.areaId
        val followChanged = edited.followsArea != base.followsArea
        if (!areaChanged && !followChanged) return this
        val areaIcon = if (areaChanged) edited.areaIcon else areaIcon
        return if (edited.followsArea) {
            copy(areaId = edited.areaId, areaIcon = areaIcon, icon = areaIcon, iconFromArea = true)
        } else {
            // Its own icon picked here, which may be the area's icon as it was: that one.
            copy(areaIcon = areaIcon, iconFromArea = false, icon = if (followChanged) edited.icon else icon)
        }
    }

    /**
     * This group with its area's icon as [areas] (Home Assistant's, now) have it; one whose area
     * isn't there keeps the icon it had. A group saved before groups kept their area is linked to the
     * area it has the name of and, if it has one, the icon of (filled in from an area, it copied
     * the area's icon, or had none when the area had none): it then shows the area's icon, so it
     * follows HA. The icon stays saved in [icon] either way, for versions that don't know areas.
     */
    fun withAreas(areas: List<Area>): WidgetItem {
        if (!isGroup) return this
        if (areaId != null) {
            val area = areas.firstOrNull { it.id == areaId } ?: return this
            val updated = copy(areaIcon = area.icon).let { if (followsArea) it.withAreaIconSaved() else it }
            return if (updated == this) this else updated
        }
        val area = areas.firstOrNull { it.name == name && (icon == null || it.icon == icon) } ?: return this
        return copy(areaId = area.id, areaIcon = area.icon, icon = area.icon, iconFromArea = true)
    }

    companion object {
        /** The state itself in [stateContent], among attributes by name; Home Assistant's tile card calls it so too. */
        const val STATE = "state"

        /**
         * Starts a group's id; a domain no Home Assistant integration uses, so it can't be taken for
         * an entity, HA's own `group.` ones included. It
         * is in every saved group's id, so never change it.
         */
        const val GROUP_PREFIX = "hasstiles_group."

        /** What [icon] is for a chip without an icon; no Material Design Icon has this name. */
        const val NO_ICON = "none"

        private fun newGroupId() = GROUP_PREFIX + UUID.randomUUID().toString().take(8)

        fun group(name: String, icon: String?, members: List<String>): WidgetItem =
            WidgetItem(newGroupId(), name = name, icon = icon, members = members)

        /** The domains a group's switch can turn on and off. */
        private val GROUP_SWITCH_DOMAINS = setOf("light", "switch", "fan", "humidifier", "input_boolean")

        /** Whether a group's switch can turn [entityId] on and off, if set so. */
        fun groupSwitchable(entityId: String): Boolean = entityId.substringBefore('.') in GROUP_SWITCH_DOMAINS

        /**
         * Whether a group's switch turns [entityId] on and off unless set otherwise: lights yes, as
         * before this could be set; a switch may power a fridge, so that and the rest only when the user says.
         */
        fun groupSwitchDefault(entityId: String): Boolean = entityId.substringBefore('.') == "light"

        /**
         * The domains whose entities can ask before they are triggered: what opens, unlocks, runs
         * or presses something, or sends a robot out. A switch is there too: a garage door is often a relay's switch.
         */
        private val CONFIRM_DOMAINS = setOf("cover", "valve", "lock", "switch", "button", "input_button", "scene", "script", "vacuum", "lawn_mower")

        /** Domains whose quick action a tap does only when set to, see [quickByDefault]. */
        private val QUICK_WHEN_SET_DOMAINS = setOf("lock", "vacuum", "lawn_mower")

        /**
         * Whether [entityId]'s quick action, if it has one, is what a tap on its icon or chip does
         * unless set otherwise. Not a lock's or a robot's: a stray tap must not unlock a
         * door or start a mower, and those placed before they had a quick action keep opening their controls.
         */
        fun quickByDefault(entityId: String): Boolean = entityId.substringBefore('.') !in QUICK_WHEN_SET_DOMAINS

        /**
         * Calls that never ask, as domain.service: stopping a moving door, a robot or a script must not wait for a
         * dialog, and the rest set nothing off.
         */
        private val NEVER_CONFIRMED = setOf(
            "cover.stop_cover", "valve.stop_valve",
            "vacuum.pause", "vacuum.stop", "vacuum.return_to_base", "vacuum.locate", "vacuum.set_fan_speed",
            "lawn_mower.pause", "lawn_mower.stop", "lawn_mower.dock",
            "script.turn_off",
        )

        /** Whether [entityId] can be set to ask before it is triggered. */
        fun confirmable(entityId: String): Boolean = entityId.substringBefore('.') in CONFIRM_DOMAINS
    }
}

/**
 * What a group's tile shows and what its icon does. [showReadings] is whether the tile shows what
 * the group's sensors read: its chips, and the first temperature and humidity among its other
 * members. The chips in the group's sheet don't depend on it. With [iconAction]
 * [GroupIconAction.SCENE] the icon runs [scene], a scene or script, and with [GroupIconAction.ENTITY]
 * it does the quick action of any other entity in [scene]; [confirm] is which of [main]
 * and [scene] the icon asks before running when they aren't members, kept for each while the icon
 * does something else; a member asks as it is set itself.
 *
 * [main] is the entity the tile stands for, in the group or not: the tile has its state, color and,
 * without an icon of the group's own, its icon. Null sums the group up instead.
 */
@Serializable
data class GroupTile(
    val showReadings: Boolean = true,
    val showLights: Boolean = true,
    val iconAction: GroupIconAction = GroupIconAction.LIGHTS,
    val scene: String? = null,
    // Not saved while unset, so a group without them saves as before.
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val main: String? = null,
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val confirm: Map<String, ConfirmMode> = emptyMap(),
) {
    /** The entities the tile follows besides the group's members. */
    val entityIds: List<String>
        get() = listOfNotNull(
            scene?.takeIf { iconAction == GroupIconAction.SCENE || iconAction == GroupIconAction.ENTITY },
            main,
        )

    /**
     * The one entity the icon runs, if it runs one: the main entity, or the one picked. The icon goes
     * with the main entity by itself ([withMain]), so not for one that has to be set to act on a tap
     * ([WidgetItem.quickByDefault]): a lock is picked as the entity to run.
     */
    val iconEntity: String?
        get() = when (iconAction) {
            GroupIconAction.MAIN -> main?.takeIf(WidgetItem::quickByDefault)
            GroupIconAction.SCENE, GroupIconAction.ENTITY -> scene
            GroupIconAction.LIGHTS, GroupIconAction.NONE -> null
        }

    /**
     * This tile standing for [entityId], or summing the group up when null. The icon goes with the
     * first one unless it was set to something else than switching the group: a tap on a lock's icon
     * that turned the lights off would surprise. With a main entity already there, an icon that
     * switches the group was set so, and stays. One picked to run the main entity itself, as a lock
     * has to be, ran it for being the main one: it starts anew with the next, or the tile would show
     * one door and unlock another.
     */
    fun withMain(entityId: String?): GroupTile = if (main != null && entityId != main && iconEntity == main && iconAction != GroupIconAction.MAIN) {
        copy(iconAction = GroupIconAction.MAIN, scene = null).withMain(entityId)
    } else copy(
        main = entityId,
        iconAction = when (iconAction) {
            GroupIconAction.LIGHTS -> if (main == null && entityId != null) GroupIconAction.MAIN else GroupIconAction.LIGHTS
            GroupIconAction.MAIN -> if (entityId != null) GroupIconAction.MAIN else GroupIconAction.LIGHTS
            else -> iconAction
        },
    )

    /** This tile with its icon running [entityId]. Scenes and scripts are saved as before other entities could be run, for older versions. */
    fun withIconEntity(entityId: String): GroupTile = copy(
        iconAction = if (entityId.substringBefore('.') in setOf("scene", "script")) GroupIconAction.SCENE else GroupIconAction.ENTITY,
        scene = entityId,
    )

    /** Whether the icon asks before running [entityId], which isn't a member. */
    fun confirmOf(entityId: String): ConfirmMode = confirm[entityId] ?: ConfirmMode.NONE

    fun withConfirm(entityId: String, mode: ConfirmMode): GroupTile =
        copy(confirm = if (mode == ConfirmMode.NONE) confirm - entityId else confirm + (entityId to mode))

    /** This tile without [confirm] of entities it no longer has, and of [members], which have their own. */
    fun withoutUnusedConfirm(members: List<String>): GroupTile =
        copy(confirm = confirm.filterKeys { (it == main || it == scene) && it !in members })

    val isDefault: Boolean get() = this == GroupTile()

    /** Whether the user turned off something the tile would show. */
    val hidesSome: Boolean get() = !showReadings || !showLights
}

/**
 * What a group tile's icon does: switch the group's lights (or the members in its switch), run a
 * scene or script, nothing but open the group, or do the quick action of the group's main entity
 * ([GroupTile.main]) or of another one. A version that doesn't know one reads it as [LIGHTS].
 */
@Serializable
enum class GroupIconAction { LIGHTS, SCENE, NONE, MAIN, ENTITY }

/**
 * A group member's own name, icon and tap, whether the group's switch turns it on and off, and
 * whether triggering it asks first; null follows Home Assistant, the default tap, or
 * [WidgetItem.groupSwitchDefault]. [tapAction] and [iconAction] are what tapping its row in the
 * group's sheet, and its icon, do when set to something else than the default, as for an item.
 * [stateContent] is what its row shows for its state, and [color] its color while it is on, as an item's.
 * [visibility] is when it shows in the group's sheet. A member hidden by it still counts on the
 * group's tile and for its switch: it is in the group, just not shown now. [style] is whether it is
 * a row in the sheet, or a chip at its top, whose reading is on the group's tile too while it shows.
 * [rowButton] is whether the row has its button, null for the default, which is to have it.
 */
@Serializable
data class MemberSettings(
    val name: String? = null,
    val icon: String? = null,
    val tap: TapMode? = null,
    val groupSwitch: Boolean? = null,
    val confirm: ConfirmMode = ConfirmMode.NONE,
    // As an item's ([WidgetItem.tapAction]); not saved while unset.
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val tapAction: ItemAction? = null,
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val iconAction: ItemAction? = null,
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val stateContent: List<String>? = null,
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val color: String? = null,
    // Left out while empty, so a widget without conditions is saved as before them.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER) val visibility: List<VisibilityCondition> = emptyList(),
    // Not saved for a row, so a group without chips is saved as before them; an older version shows a chip as a row.
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val style: ItemStyle = ItemStyle.TILE,
    // Not saved while it is the default, so a group saved before it is saved again as it was.
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val rowButton: Boolean? = null,
) {
    val isDefault: Boolean get() = this == MemberSettings()

    /**
     * [entityId] with these settings as an item of its own, for everything that shows or edits a
     * member; [of] is the way back. Only these two name every setting an item and a member share:
     * MemberSettingsTest fails when one is left out of either.
     */
    fun toItem(entityId: String) = WidgetItem(
        entityId, style = style, name = name, icon = icon, tap = tap, confirm = confirm,
        tapAction = tapAction, iconAction = iconAction, stateContent = stateContent, color = color, visibility = visibility,
    )

    /**
     * The edits a member's dialog made, from [base] (the settings as it got them) to [edited], applied
     * to these as they are now: a setting it left as it was keeps what was saved elsewhere meanwhile.
     */
    fun withEdits(base: MemberSettings, edited: MemberSettings): MemberSettings {
        fun form(settings: MemberSettings) = HaJson.encodeToJsonElement(settings)
        return mergeEdits(form(base), form(edited), form(this))?.let { HaJson.decodeFromJsonElement<MemberSettings>(it) } ?: this
    }

    companion object {
        /**
         * The settings of a member edited as [item] (from [toItem]). [groupSwitch], whether the group's switch
         * turns it on and off, is kept only when it differs from the default, so the default can still change;
         * so is [rowButton], whether its row has its button.
         */
        fun of(item: WidgetItem, groupSwitch: Boolean?, rowButton: Boolean? = null) = MemberSettings(
            name = item.name, icon = item.icon, tap = item.tap,
            groupSwitch = groupSwitch?.takeIf { it != WidgetItem.groupSwitchDefault(item.entityId) },
            confirm = item.confirm, tapAction = item.tapAction, iconAction = item.iconAction,
            stateContent = item.stateContent, color = item.color, visibility = item.visibility, style = item.style,
            rowButton = rowButton?.takeIf { !it },
        )
    }
}

/** What a widget's tiles show. They get smaller to all fit as long as there is room for it, and scroll otherwise. */
@Serializable
enum class TileContent {
    /**
     * As much as fits with all tiles seen at once, down to just icons. Narrow tiles have no states,
     * and lower ones in a widget one cell wide are just icons.
     */
    AUTO,

    /** The icon, the name and the state, in a widget one cell wide too. */
    STATE,

    /** The icon and the name. Sensors have their reading too. */
    NAME,

    /** The icon on its circle with the name below it, like the launcher's app icons; a sensor's with its reading too. */
    APP,

    /** Just the icon on its circle, a sensor's with its reading. */
    ICON;

    /** Whether there are tiles around the icons. */
    val hasTiles: Boolean get() = this != APP && this != ICON
}

/** What of a widget the wallpaper shows through. */
enum class Transparency {
    NONE,

    /** The widget has no background; its tiles, chips and title stay filled. */
    WIDGET,

    /** The widget has no background, and its tiles, chips and title are like tinted glass. */
    TILES,
}

@Serializable
data class WidgetConfig(
    /** The widget's name: in the app's list, and on the widget unless [titleHidden]. */
    val title: String? = null,
    val items: List<WidgetItem> = emptyList(),
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val tileContent: TileContent = TileContent.AUTO,
    /** The wallpaper shows between the tiles and chips. See [transparency]. */
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val transparentBackground: Boolean = false,
    /** When the widget was first saved, in ms since 1970; null for one saved by a version that didn't keep it. */
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val createdAt: Long? = null,
    /** It shows through them too. Of its own, so that 0.8.0, which knows just the background, still reads the rest. */
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val transparentTiles: Boolean = false,
    /** The [title] is just for the app's list, the widget doesn't show it. */
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault(EncodeDefault.Mode.NEVER) val titleHidden: Boolean = false,
) {
    /** The title the widget shows; null for none. */
    val shownTitle: String? get() = title?.takeUnless { titleHidden || it.isBlank() }

    val transparency: Transparency
        get() = when {
            !transparentBackground -> Transparency.NONE
            transparentTiles -> Transparency.TILES
            else -> Transparency.WIDGET
        }

    /** Whether the widget is drawn as [Transparency.TILES]. Without tiles it isn't, but the choice is kept for when they are back. */
    val seeThroughTiles: Boolean get() = transparentBackground && transparentTiles && tileContent.hasTiles

    fun withTransparency(transparency: Transparency): WidgetConfig =
        copy(transparentBackground = transparency != Transparency.NONE, transparentTiles = transparency == Transparency.TILES)

    /**
     * Whether the widget was added within the last day, while it is likely still being put together: an
     * empty place among its tiles then offers to add one. Later it would only get in the way of taps.
     */
    fun isNew(now: Long): Boolean = createdAt != null && now - createdAt in 0 until NEW_FOR_MS

    /** How long from [now] the widget stays new ([isNew]); null when it isn't. */
    fun newForMs(now: Long): Long? = createdAt?.takeIf { isNew(now) }?.let { it + NEW_FOR_MS - now }

    /**
     * This widget with the edits made to one of its items, from [base] to [edited], applied to it as
     * saved now ([WidgetItem.withEdits]); unchanged if it has no such item (removed meanwhile).
     */
    fun withItemEdits(base: WidgetItem, edited: WidgetItem): WidgetConfig =
        copy(items = items.map { if (it.entityId == base.entityId) it.withEdits(base, edited) else it })

    /**
     * The edits an editor made, from [base] (the widget as it was when the editor took it) to
     * [edited], applied to this widget as saved now. What the editor didn't touch comes from here,
     * so nothing saved elsewhere meanwhile (e.g. a group edited from its sheet) is undone:
     * - an item on both takes the editor's changes, setting by setting ([WidgetItem.withEdits]);
     * - an item removed, here or in the editor, stays removed;
     * - an item added in the editor comes after the item before it there; one added elsewhere stays;
     * - the order is the editor's if it reordered, otherwise the saved one;
     * - the title is the editor's if it changed it, otherwise the saved one,
     *   and so are whether the widget shows it, what its tiles show and its transparency.
     */
    fun withEdits(base: WidgetConfig, edited: WidgetConfig): WidgetConfig {
        val before = base.items.associateBy { it.entityId }
        val wanted = edited.items.associateBy { it.entityId }
        // An item on all three takes the editor's changes; one removed on either side is gone.
        fun merged(item: WidgetItem): WidgetItem? {
            val id = item.entityId
            val was = before[id] ?: return null
            val mine = wanted[id] ?: return null
            val saved = items.firstOrNull { it.entityId == id } ?: return null
            return saved.withEdits(was, mine)
        }
        val reordered = edited.items.map { it.entityId }.filter { it in before } !=
            base.items.map { it.entityId }.filter { it in wanted }
        val result = if (reordered) {
            edited.items.mapNotNull { merged(it) ?: it.takeIf { it.entityId !in before } }.toMutableList()
                .apply { addAll(items.filter { it.entityId !in before && it.entityId !in wanted }) }
        } else {
            items.mapNotNull { if (it.entityId in before) merged(it) else it.takeIf { it.entityId !in wanted } }
                .toMutableList()
                .apply {
                    // Added in the editor: after the item before it there, or first.
                    edited.items.forEachIndexed { index, item ->
                        if (item.entityId in before) return@forEachIndexed
                        removeAll { it.entityId == item.entityId }
                        val after = edited.items.take(index).asReversed()
                            .firstNotNullOfOrNull { prev -> indexOfFirst { it.entityId == prev.entityId }.takeIf { it >= 0 } }
                        add(if (after == null) 0 else after + 1, item)
                    }
                }
        }
        return copy(
            title = if (edited.title != base.title) edited.title else title,
            titleHidden = if (edited.titleHidden != base.titleHidden) edited.titleHidden else titleHidden,
            items = result,
            tileContent = if (edited.tileContent != base.tileContent) edited.tileContent else tileContent,
        ).withTransparency(if (edited.transparency != base.transparency) edited.transparency else transparency)
    }

    /** These settings with every group's area as [areas] have it now; see [WidgetItem.withAreas]. */
    fun withAreas(areas: List<Area>): WidgetConfig = copy(items = items.map { it.withAreas(areas) })
}

/**
 * Three-way merge of saved forms: what changed from [was] to [wants] wins over [now]; the rest is
 * as [now] has it. Objects on all three sides (a group tile, members' settings) are merged key by
 * key, so a key one side added or removed stays so; anything else is taken whole. The [ACTIONS]
 * have a merge of their own ([mergeAction]).
 */
private fun mergeEdits(was: JsonElement?, wants: JsonElement?, now: JsonElement?): JsonElement? = when {
    wants == was -> now
    wants is JsonObject && was is JsonObject && now is JsonObject ->
        JsonObject((was.keys + wants.keys + now.keys).mapNotNull { key ->
            val merge = if (key in ACTIONS) ::mergeAction else ::mergeEdits
            merge(was[key], wants[key], now[key])?.let { key to it }
        }.toMap())
    else -> wants
}

/**
 * [mergeEdits] of an [ItemAction]: what it does and the entity it runs go together, as the entity one
 * side picked is nothing without that side's choice to run one. When both sides changed it, it asks
 * first if either does: what runs may not be what the one that doesn't ask was set for.
 */
private fun mergeAction(was: JsonElement?, wants: JsonElement?, now: JsonElement?): JsonElement? {
    if (wants == was) return now
    if (now == was || wants !is JsonObject || now !is JsonObject) return wants
    fun action(saved: JsonElement) = HaJson.decodeFromJsonElement<ItemAction>(saved)
    // None when it was the default.
    val before = (was as? JsonObject)?.let(::action)
    val mine = action(wants)
    val theirs = action(now)
    val picked = if (mine.action != before?.action || mine.entity != before.entity) mine else theirs
    // Nothing else to run, nothing to ask about.
    return HaJson.encodeToJsonElement(if (picked.target == null) picked else picked.copy(confirm = maxOf(mine.confirm, theirs.confirm)))
}

/** The saved names of an item's and a member's [ItemAction]s. A group tile's `iconAction` is a plain value. */
private val ACTIONS = setOf("tapAction", "iconAction")

/** How long a widget is new, see [WidgetConfig.isNew]. */
private const val NEW_FOR_MS = 24 * 60 * 60 * 1000L

/** The DataStore file and key names are what an update finds saved: never rename them. */
internal const val WIDGET_STORE = "widgets"

internal val Context.widgetStore by preferencesDataStore(
    name = WIDGET_STORE,
    produceMigrations = { listOf(OldWidgetsMigration) },
)

/**
 * Reads saved widgets leniently: a value this version doesn't know (a style or tap mode saved by a
 * newer version, before a downgrade) falls back to its default instead of losing the whole widget.
 */
private val ConfigJson = Json(from = HaJson) { coerceInputValues = true }

/** Each widget placed on the home screen has its own list of entities, keyed by its appWidgetId. */
object WidgetConfigStore {
    private const val TAG = "WidgetConfigStore"
    private const val PREFIX = "widget_"
    internal fun key(appWidgetId: Int) = stringPreferencesKey("$PREFIX$appWidgetId")

    /** Where what was saved and couldn't be read is kept, see [put]. Not starting with [PREFIX], so it is no widget. */
    private fun unreadableKey(appWidgetId: Int) = stringPreferencesKey("unreadable_$PREFIX$appWidgetId")

    /** Marks a widget the demo put its home on, see [fill]. Not starting with [PREFIX] either. */
    private fun filledKey(appWidgetId: Int) = booleanPreferencesKey("filled_$PREFIX$appWidgetId")

    internal fun decode(raw: String?): WidgetConfig = if (raw == null) WidgetConfig() else read(raw) ?: readPartly(raw)

    /** [raw], or null if any of it can't be read. */
    private fun read(raw: String): WidgetConfig? = runCatching { ConfigJson.decodeFromString<WidgetConfig>(raw) }.getOrNull()

    /** What can be read of [raw]: one item or setting that can't be doesn't take the rest of the widget with it. */
    private fun readPartly(raw: String): WidgetConfig {
        val saved = runCatching { ConfigJson.parseToJsonElement(raw) }.getOrNull() as? JsonObject ?: return WidgetConfig()
        fun config(fields: Map<String, JsonElement>) =
            runCatching { ConfigJson.decodeFromJsonElement<WidgetConfig>(JsonObject(fields)) }.getOrNull()
        fun items(items: List<JsonElement>) = "items" to JsonArray(items)
        val items = (saved["items"] as? JsonArray).orEmpty().filter { config(mapOf(items(listOf(it)))) != null }
        val others = saved.filter { (name, value) -> name != "items" && config(mapOf(name to value)) != null }
        return config(others + items(items)) ?: WidgetConfig()
    }

    /**
     * Saves [config] as the widget [appWidgetId]. If what is there now can't be read whole, it is kept
     * aside: what wasn't read isn't in [config], and would be gone for good.
     */
    private fun put(prefs: MutablePreferences, appWidgetId: Int, config: WidgetConfig) {
        val key = key(appWidgetId)
        prefs[key]?.takeIf { read(it) == null }?.let {
            Log.w(TAG, "The settings of widget $appWidgetId couldn't be read whole, kept a copy")
            prefs[unreadableKey(appWidgetId)] = it
        }
        prefs[key] = encode(config)
    }

    internal fun encode(config: WidgetConfig): String = HaJson.encodeToString(config)

    fun flow(context: Context, appWidgetId: Int): Flow<WidgetConfig> =
        context.applicationContext.widgetStore.data
            .map { decode(it[key(appWidgetId)]) }
            .distinctUntilChanged()

    suspend fun get(context: Context, appWidgetId: Int): WidgetConfig = flow(context, appWidgetId).first()

    suspend fun save(context: Context, appWidgetId: Int, config: WidgetConfig) {
        context.applicationContext.widgetStore.edit { put(it, appWidgetId, config) }
    }

    /**
     * Saves an editor's edits, from [base] to [edited], into the widget as it is saved now, in one
     * step ([WidgetConfig.withEdits]): an editor left open for long undoes nothing saved since.
     */
    suspend fun saveEdits(context: Context, appWidgetId: Int, base: WidgetConfig, edited: WidgetConfig) {
        context.applicationContext.widgetStore.edit { prefs ->
            val raw = prefs[key(appWidgetId)]
            val saved = if (raw == null) WidgetConfig(createdAt = System.currentTimeMillis()) else decode(raw)
            put(prefs, appWidgetId, saved.withEdits(base, edited))
        }
    }

    /**
     * Saves the edits made to one item (e.g. a group edited from its sheet), from [base] to [edited],
     * into the widget as it is saved now, in one step: whatever else was saved meanwhile stays. An
     * item removed meanwhile, or a widget removed from the home screen, is left so.
     */
    suspend fun saveItemEdits(context: Context, appWidgetId: Int, base: WidgetItem, edited: WidgetItem) {
        context.applicationContext.widgetStore.edit { prefs ->
            val raw = prefs[key(appWidgetId)] ?: return@edit
            val saved = decode(raw)
            val updated = saved.withItemEdits(base, edited)
            if (updated != saved) put(prefs, appWidgetId, updated)
        }
    }

    /**
     * Gives the groups on every widget their area's icon as [areas], Home Assistant's now, have it
     * ([WidgetConfig.withAreas]). Returns whether any changed.
     */
    suspend fun updateAreas(context: Context, areas: List<Area>): Boolean {
        var changed = false
        context.applicationContext.widgetStore.edit { prefs ->
            prefs.asMap().keys.mapNotNull { it.name.takeIf { name -> name.startsWith(PREFIX) }?.removePrefix(PREFIX)?.toIntOrNull() }.forEach { id ->
                // One that can't be read whole isn't rewritten just for an icon: a newer version may read it all.
                val config = prefs[key(id)]?.let(::read) ?: return@forEach
                val updated = config.withAreas(areas)
                if (updated != config) {
                    put(prefs, id, updated)
                    changed = true
                }
            }
        }
        return changed
    }

    /**
     * Puts [items] on each of the widgets [appWidgetIds] that wasn't set up yet, or, when [emptied] ones
     * count too, has nothing on it, until [clearFilled]. Returns whether there was any.
     */
    suspend fun fill(context: Context, appWidgetIds: Collection<Int>, items: List<WidgetItem>, emptied: Boolean): Boolean {
        var filled = false
        context.applicationContext.widgetStore.edit { prefs ->
            appWidgetIds.forEach { id ->
                val raw = prefs[key(id)]
                if (raw != null && !(emptied && read(raw)?.items?.isEmpty() == true)) return@forEach
                // Its own copy: a group is looked up by its id among all the widgets.
                val saved = if (raw == null) WidgetConfig(createdAt = System.currentTimeMillis()) else decode(raw)
                put(prefs, id, saved.copy(items = items.map { it.copied() }))
                prefs[filledKey(id)] = true
                filled = true
            }
        }
        return filled
    }

    /** Takes everything off the widgets [fill] put something on, as if they had just been added. Others stay as they are. */
    suspend fun clearFilled(context: Context) {
        context.applicationContext.widgetStore.edit { prefs ->
            placedWidgetIds(context).filter { prefs[filledKey(it)] == true }.forEach { remove(prefs, it) }
        }
    }

    suspend fun delete(context: Context, appWidgetIds: IntArray) {
        context.applicationContext.widgetStore.edit { prefs -> appWidgetIds.forEach { remove(prefs, it) } }
    }

    private fun remove(prefs: MutablePreferences, appWidgetId: Int) {
        prefs.remove(key(appWidgetId))
        prefs.remove(unreadableKey(appWidgetId))
        prefs.remove(filledKey(appWidgetId))
    }

    /** Every entity shown on any widget that is still on the home screen, groups' members included. */
    fun allEntityIdsFlow(context: Context): Flow<Set<String>> {
        val app = context.applicationContext
        return app.widgetStore.data
            .map { prefs ->
                val placed = placedWidgetIds(app)
                prefs.asMap().entries
                    .filter { (k, _) -> k.name.startsWith(PREFIX) && k.name.removePrefix(PREFIX).toIntOrNull() in placed }
                    .flatMap { (_, v) -> decode(v as? String).items.flatMap(WidgetItem::entityIds) }
                    .toSet()
            }
            .distinctUntilChanged()
    }

    suspend fun allEntityIds(context: Context): Set<String> = allEntityIdsFlow(context).first()

    /** Whether any widget on the home screen shows something only at home or only away. */
    fun followsConnectionFlow(context: Context): Flow<Boolean> =
        placedConfigsFlow(context)
            .map { widgets -> widgets.any { (_, config) -> config.items.any(WidgetItem::followsConnection) } }
            .distinctUntilChanged()

    /** The group with [groupId] and the widget it is on, among the widgets on the home screen. */
    suspend fun findGroup(context: Context, groupId: String): Pair<Int, WidgetItem>? =
        placedConfigsFlow(context).first().firstNotNullOfOrNull { (appWidgetId, config) ->
            config.items.firstOrNull { it.isGroup && it.entityId == groupId }?.let { appWidgetId to it }
        }

    /** The widgets currently on the home screen with their settings, for the app's widget list. */
    fun placedConfigsFlow(context: Context): Flow<List<Pair<Int, WidgetConfig>>> {
        val app = context.applicationContext
        return app.widgetStore.data
            .map { prefs -> placedWidgetIds(app).sorted().map { id -> id to decode(prefs[key(id)]) } }
            .distinctUntilChanged()
    }

    /** The widgets on the home screen just as they are saved, for a backup ([WidgetBackup]); without those not set up yet. */
    suspend fun placedAsSaved(context: Context): List<String> {
        val prefs = context.applicationContext.widgetStore.data.first()
        return placedWidgetIds(context).sorted().mapNotNull { prefs[key(it)] }
    }

    fun placedWidgetIds(context: Context): Set<Int> =
        AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, HassTilesWidgetReceiver::class.java))
            .toSet()
}
