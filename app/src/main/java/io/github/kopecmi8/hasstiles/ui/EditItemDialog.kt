package io.github.kopecmi8.hasstiles.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ActionType
import io.github.kopecmi8.hasstiles.data.ConfirmMode
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ItemAction
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.TapMode
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import io.github.kopecmi8.hasstiles.widget.MdiIcons

/**
 * An entity's own name, icon, what tapping it does and whether triggering it asks first, for an
 * item on the widget or a group's member. [defaultName] shows what an empty name stands for. For a
 * group's member the group's switch can turn on and off, [groupSwitch] is whether it does; [onSave]
 * gives it back as set (null when there is none to set); [inGroup] says it is a group's member, a row in its sheet. With [actions], its tap and its icon can
 * also run another entity, or the tap nothing.
 */
@Composable
internal fun EditItemDialog(
    item: WidgetItem,
    defaultName: String,
    onDismiss: () -> Unit,
    groupSwitch: Boolean? = null,
    actions: ActionChoices? = null,
    inGroup: Boolean = false,
    onSave: (WidgetItem, Boolean?) -> Unit,
) {
    // Saved, so what was set here stays when the screen is rotated.
    var name by rememberSaveable { mutableStateOf(item.name.orEmpty()) }
    var icon by rememberSaveable { mutableStateOf(item.icon.orEmpty()) }
    var inGroupSwitch by rememberSaveable { mutableStateOf(groupSwitch) }
    var askFirst by rememberSaveable { mutableStateOf(item.asksFirst) }
    val hasQuick = EntityPresenter.hasQuickAction(item.entityId)
    // What tapping the item and its tile's icon do, with the entity each runs when set to run one.
    var tapChoice by rememberSaveable { mutableStateOf(tapChoiceOf(item, hasQuick)) }
    var tapTarget by rememberSaveable { mutableStateOf(item.tapAction?.target) }
    var iconChoice by rememberSaveable { mutableStateOf(iconChoiceOf(item, hasQuick)) }
    var iconTarget by rememberSaveable { mutableStateOf(item.iconAction?.target) }
    // Whose entity to run is being picked.
    var picking by rememberSaveable { mutableStateOf<ActionSlot?>(null) }
    val runs = if (actions == null) emptyList() else listOfNotNull(
        tapTarget.takeIf { tapChoice == TapChoice.ENTITY },
        iconTarget.takeIf { iconChoice == IconChoice.ENTITY && item.style == ItemStyle.TILE },
    )
    val confirmable = WidgetItem.confirmable(item.entityId) || runs.any { WidgetItem.confirmable(it) }
    val iconValid = icon.isBlank() || MdiIcons.has(icon.trim())
    val context = LocalContext.current
    // Only this entity's state: the dialog isn't redrawn for every other entity's.
    val states by StateRepository.states.collectAsState()
    val state by remember(item.entityId) { derivedStateOf { states[item.entityId] } }
    // What an empty icon stands for: Home Assistant's icon for the entity, or ours for its kind;
    // until its state is known, ours for it switched off, not the loading question mark.
    val defaultIcon = EntityPresenter.present(context, item.copy(icon = null), state ?: EntityState(item.entityId, "off")).icon

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.entityId) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val nameField = @Composable {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.item_name)) },
                        placeholder = { Text(defaultName) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                val iconField = @Composable {
                    IconField(
                        value = icon,
                        onValueChange = { icon = it },
                        defaultIcon = defaultIcon,
                        suggestions = {
                            IconSuggestions.forEntity(item.entityId.substringBefore('.'), state?.deviceClass, name.ifBlank { defaultName })
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                // What tapping it does: open the controls, toggle or run it, and with [actions] also run
                // another entity, picked in a field under it shown only then, or nothing.
                val tapOptions = listOfNotNull(
                    TapChoice.CONTROLS to stringResource(R.string.item_tap_controls),
                    (TapChoice.QUICK to stringResource(R.string.item_tap_quick)).takeIf { hasQuick },
                    (TapChoice.ENTITY to stringResource(R.string.item_tap_entity)).takeIf { actions != null },
                    (TapChoice.NONE to stringResource(R.string.item_tap_none)).takeIf { actions != null },
                )
                val tapLabel = stringResource(
                    when {
                        inGroup -> R.string.item_tap_row
                        item.style == ItemStyle.CHIP -> R.string.item_tap_chip
                        else -> R.string.item_tap_tile
                    }
                )
                val tapFields = @Composable {
                    Column {
                        ChoiceField(tapLabel, tapOptions, tapChoice) { choice ->
                            // Running another entity holds once one is picked.
                            if (choice == TapChoice.ENTITY && tapTarget == null) picking = ActionSlot.TAP else tapChoice = choice
                        }
                        if (tapChoice == TapChoice.ENTITY) {
                            Linked { EntityField(stringResource(R.string.item_pick_entity), entityName(tapTarget, states)) { picking = ActionSlot.TAP } }
                        }
                    }
                    if (actions == null && item.style == ItemStyle.TILE) {
                        Text(
                            stringResource(R.string.item_tap_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val hasIconTap = actions != null && item.style == ItemStyle.TILE
                val iconTapFields = @Composable {
                    val iconOptions = listOfNotNull(
                        (IconChoice.QUICK to stringResource(R.string.item_tap_quick)).takeIf { hasQuick },
                        IconChoice.CONTROLS to stringResource(R.string.item_tap_controls),
                        IconChoice.ENTITY to stringResource(R.string.item_tap_entity),
                    )
                    Column {
                        ChoiceField(stringResource(R.string.item_icon_tap), iconOptions, iconChoice) { choice ->
                            if (choice == IconChoice.ENTITY && iconTarget == null) picking = ActionSlot.ICON else iconChoice = choice
                        }
                        if (iconChoice == IconChoice.ENTITY) {
                            Linked { EntityField(stringResource(R.string.item_pick_entity), entityName(iconTarget, states)) { picking = ActionSlot.ICON } }
                        }
                    }
                }

                // Sections: how it looks, what tapping it does (and whether that asks first), its place in the group.
                Section(stringResource(R.string.item_section_look), first = true) {
                    nameField()
                    iconField()
                }
                if (tapOptions.size > 1 || hasIconTap || confirmable) {
                    Section(stringResource(R.string.item_section_tap)) {
                        if (tapOptions.size > 1) tapFields()
                        if (hasIconTap) iconTapFields()
                        if (confirmable) {
                            SettingSwitch(R.string.item_confirm, R.string.item_confirm_help, askFirst) { askFirst = it }
                        }
                    }
                }
                inGroupSwitch?.let { on ->
                    Section(stringResource(R.string.item_section_group)) {
                        SettingSwitch(R.string.member_group_switch, R.string.member_group_switch_help, on) { inGroupSwitch = it }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = iconValid,
                onClick = {
                    onSave(
                        item.copy(
                            name = name.trim().ifBlank { null },
                            icon = icon.trim().ifBlank { null },
                        ).let {
                            if (actions == null) it.withTap(if (tapChoice == TapChoice.QUICK) TapMode.QUICK else TapMode.CONTROLS, hasQuick)
                            else it.withChoices(tapChoice, tapTarget, iconChoice, iconTarget, hasQuick)
                        }.withConfirm(askFirst),
                        inGroupSwitch,
                    )
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )

    if (actions != null) picking?.let { slot ->
        EntityPickerDialog(
            title = stringResource(R.string.item_pick_entity),
            fixed = emptyList(),
            selected = if (slot == ActionSlot.TAP) tapTarget.takeIf { tapChoice == TapChoice.ENTITY }
            else iconTarget.takeIf { iconChoice == IconChoice.ENTITY },
            inputs = actions.inputs,
            candidates = actions.candidates,
            none = stringResource(R.string.item_pick_entity_none),
            onDismiss = { picking = null },
            onPicked = { id ->
                if (id != null) {
                    if (slot == ActionSlot.TAP) {
                        tapChoice = TapChoice.ENTITY
                        tapTarget = id
                    } else {
                        iconChoice = IconChoice.ENTITY
                        iconTarget = id
                    }
                }
                picking = null
            },
        )
    }
}

/**
 * What tapping an item can run besides its own entity, for [EditItemDialog]: the entities matching
 * a query, and what they are read from besides it ([EntityPickerDialog]'s inputs).
 */
internal class ActionChoices(val inputs: List<Any?>, val candidates: (String) -> List<EntityState>)

/** A part of the dialog under its [title], a line above it but for the [first]. */
@Composable
private fun Section(title: String, first: Boolean = false, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!first) {
            HorizontalDivider(Modifier.padding(top = 20.dp, bottom = 4.dp))
        }
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        content()
    }
}

/**
 * A field that belongs to the one right above it: set in, with a line from that one's edge down to
 * this one's middle (an outlined field's box starts 8dp down, under its label, and is 56dp high).
 */
@Composable
private fun Linked(content: @Composable () -> Unit) {
    val line = MaterialTheme.colorScheme.outlineVariant
    Row(Modifier.height(IntrinsicSize.Min).padding(start = 20.dp)) {
        Box(Modifier.fillMaxHeight().padding(bottom = 26.dp).width(2.dp).background(line))
        Box(Modifier.width(12.dp).padding(top = 44.dp).height(2.dp).background(line))
        Box(Modifier.weight(1f).padding(top = 8.dp)) { content() }
    }
}

/** The entity an action runs, by name; empty until one is picked. */
private fun entityName(target: String?, states: Map<String, EntityState>): String =
    target?.let { states[it]?.friendlyName ?: it }.orEmpty()

/** One of [options] (a value and its label), picked from a menu under a field showing the one [selected]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> ChoiceField(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = options.firstOrNull { it.first == selected }?.second.orEmpty(),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

/**
 * A field showing [value], an entity's name, that opens a picker for it when tapped ([onClick]),
 * as the icon's field does.
 */
@Composable
private fun EntityField(label: String, value: String, onClick: () -> Unit) {
    Box {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { MdiIcon("chevron-right", null) },
            // Only the overlay below is focused and announced, so a keyboard or TalkBack opens the picker too.
            modifier = Modifier.fillMaxWidth().focusProperties { canFocus = false }.clearAndSetSemantics {},
        )
        Box(
            Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(4.dp))
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = "$label: $value" },
        )
    }
}

/** What tapping an item does, as [EditItemDialog] offers it. */
internal enum class TapChoice { CONTROLS, QUICK, ENTITY, NONE }

/** What tapping a tile's icon does, as [EditItemDialog] offers it. */
internal enum class IconChoice { QUICK, CONTROLS, ENTITY }

/** Which of an item's actions has its entity picked. */
internal enum class ActionSlot { TAP, ICON }

/** What tapping [item] does, as one of the dialog's choices: the quick action only for an entity with one. */
internal fun tapChoiceOf(item: WidgetItem, hasQuickAction: Boolean): TapChoice = when (item.effectiveTapAction.action) {
    ActionType.MORE_INFO -> TapChoice.CONTROLS
    ActionType.TOGGLE -> if (hasQuickAction) TapChoice.QUICK else TapChoice.CONTROLS
    ActionType.ENTITY_ACTION -> TapChoice.ENTITY
    ActionType.NONE -> TapChoice.NONE
}

/** What tapping [item]'s icon does, as one of the dialog's choices. */
internal fun iconChoiceOf(item: WidgetItem, hasQuickAction: Boolean): IconChoice = when (item.effectiveIconAction.action) {
    ActionType.ENTITY_ACTION -> IconChoice.ENTITY
    ActionType.TOGGLE -> if (hasQuickAction) IconChoice.QUICK else IconChoice.CONTROLS
    ActionType.MORE_INFO, ActionType.NONE -> IconChoice.CONTROLS
}

/**
 * This item tapping, and its icon, as the dialog's choices say; an entity to run, [tapTarget] or
 * [iconTarget], keeps how it asks first if it was run before, which [WidgetItem.withConfirm] then sets.
 */
internal fun WidgetItem.withChoices(
    tap: TapChoice,
    tapTarget: String?,
    icon: IconChoice,
    iconTarget: String?,
    hasQuickAction: Boolean,
): WidgetItem {
    fun runs(target: String?, before: ItemAction?): ItemAction? = target?.let { id ->
        ItemAction.entity(id).copy(confirm = before?.takeIf { it.target == id }?.confirm ?: ConfirmMode.NONE)
    }
    val onTap = when (tap) {
        TapChoice.CONTROLS -> ItemAction.MORE_INFO
        TapChoice.QUICK -> ItemAction.TOGGLE
        TapChoice.ENTITY -> runs(tapTarget, tapAction) ?: ItemAction.MORE_INFO
        TapChoice.NONE -> ItemAction.NONE
    }
    val onIcon = when (icon) {
        IconChoice.QUICK -> ItemAction.TOGGLE
        IconChoice.CONTROLS -> ItemAction.MORE_INFO
        IconChoice.ENTITY -> runs(iconTarget, iconAction) ?: ItemAction.TOGGLE
    }
    return withTapAction(onTap, hasQuickAction).withIconAction(onIcon, hasQuickAction)
}

/** A setting that is on or off: [label] with [help] under it, and a switch at the end. */
@Composable
internal fun SettingSwitch(label: Int, help: Int, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = on, onCheckedChange = null)
    }
}
