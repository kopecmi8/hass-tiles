package io.github.kopecmi8.hasstiles.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
 * gives it back as set (null when there is none to set). With [actions], for an item on the widget,
 * its tap and its tile's icon can also run another entity, or the tap nothing.
 */
@Composable
internal fun EditItemDialog(
    item: WidgetItem,
    defaultName: String,
    onDismiss: () -> Unit,
    groupSwitch: Boolean? = null,
    actions: ActionChoices? = null,
    onSave: (WidgetItem, Boolean?) -> Unit,
) {
    // Saved, so what was set here stays when the screen is rotated.
    var name by rememberSaveable { mutableStateOf(item.name.orEmpty()) }
    var icon by rememberSaveable { mutableStateOf(item.icon.orEmpty()) }
    var tap by rememberSaveable { mutableStateOf(item.tapMode) }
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
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.item_name)) },
                    placeholder = { Text(defaultName) },
                    singleLine = true,
                )
                IconField(
                    value = icon,
                    onValueChange = { icon = it },
                    defaultIcon = defaultIcon,
                    suggestions = {
                        IconSuggestions.forEntity(item.entityId.substringBefore('.'), state?.deviceClass, name.ifBlank { defaultName })
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (actions != null) {
                    Column(Modifier.selectableGroup()) {
                        Text(stringResource(R.string.item_tap), style = MaterialTheme.typography.labelLarge)
                        RadioRow(stringResource(R.string.item_tap_controls), tapChoice == TapChoice.CONTROLS) { tapChoice = TapChoice.CONTROLS }
                        if (hasQuick) {
                            RadioRow(stringResource(R.string.item_tap_quick), tapChoice == TapChoice.QUICK) { tapChoice = TapChoice.QUICK }
                        }
                        // The entity is picked next; the choice holds only once one is.
                        RadioRow(runsLabel(tapTarget, states), tapChoice == TapChoice.ENTITY) { picking = ActionSlot.TAP }
                        RadioRow(stringResource(R.string.item_tap_none), tapChoice == TapChoice.NONE) { tapChoice = TapChoice.NONE }
                    }
                    if (item.style == ItemStyle.TILE) {
                        Column(Modifier.selectableGroup()) {
                            Text(stringResource(R.string.item_icon_tap), style = MaterialTheme.typography.labelLarge)
                            if (hasQuick) {
                                RadioRow(stringResource(R.string.item_tap_quick), iconChoice == IconChoice.QUICK) { iconChoice = IconChoice.QUICK }
                            }
                            RadioRow(stringResource(R.string.item_tap_controls), iconChoice == IconChoice.CONTROLS) { iconChoice = IconChoice.CONTROLS }
                            RadioRow(runsLabel(iconTarget, states), iconChoice == IconChoice.ENTITY) { picking = ActionSlot.ICON }
                        }
                    }
                } else if (hasQuick) {
                    Column(Modifier.selectableGroup()) {
                        Text(stringResource(R.string.item_tap), style = MaterialTheme.typography.labelLarge)
                        listOf(
                            TapMode.CONTROLS to R.string.item_tap_controls,
                            TapMode.QUICK to R.string.item_tap_quick,
                        ).forEach { (mode, label) ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .selectable(selected = tap == mode, role = Role.RadioButton) { tap = mode },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = tap == mode, onClick = null)
                                Spacer(Modifier.width(12.dp))
                                Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                        if (item.style == ItemStyle.TILE) {
                            Text(
                                stringResource(R.string.item_tap_help),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                inGroupSwitch?.let { on ->
                    SettingSwitch(R.string.member_group_switch, R.string.member_group_switch_help, on) { inGroupSwitch = it }
                }
                if (confirmable) {
                    SettingSwitch(R.string.item_confirm, R.string.item_confirm_help, askFirst) { askFirst = it }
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
                            if (actions == null) it.withTap(tap, hasQuick)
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

/** "Runs another entity", or the entity picked for it by name. */
@Composable
private fun runsLabel(target: String?, states: Map<String, EntityState>): String =
    if (target == null) stringResource(R.string.item_tap_entity)
    else stringResource(R.string.item_tap_entity_picked, states[target]?.friendlyName ?: target)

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
