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
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.Registry
import io.github.kopecmi8.hasstiles.widget.AttributeText
import io.github.kopecmi8.hasstiles.widget.EntityPresenter

/**
 * An entity's own name, icon, color, what it shows for its state, what tapping it does, whether triggering
 * it asks first and when it shows, for an item on the widget or a group's member. [defaultName] shows what an empty name
 * stands for; [entities] are Home Assistant's, for the visibility conditions, those of [sameDevice]
 * (the entity's own device) first. For a group's member
 * the group's switch can turn on and off, [groupSwitch] is whether it does; [onSave] gives it back
 * as set (null when there is none to set); [inGroup] says it is a group's member, a row (or a
 * chip, by its style) in its sheet. [rowButton] is whether that row has its button, null when it can't
 * have one; [onSave] gives it back too. Its tap and its icon can also run another entity, one of [actions], or the tap nothing.
 * Other entities it uses that Home Assistant doesn't have ([isMissing]) are marked.
 */
@Composable
internal fun EditItemDialog(
    item: WidgetItem,
    defaultName: String,
    entities: Collection<EntityState>,
    /** The areas of [entities], to search by. */
    registry: Registry = Registry(emptyMap()),
    sameDevice: List<String> = emptyList(),
    onDismiss: () -> Unit,
    groupSwitch: Boolean? = null,
    rowButton: Boolean? = null,
    actions: ActionChoices,
    inGroup: Boolean = false,
    savesNow: Boolean,
    isMissing: (String) -> Boolean = { false },
    onSave: (item: WidgetItem, groupSwitch: Boolean?, rowButton: Boolean?) -> Unit,
) {
    // Saved, so what was set here stays when the screen is rotated.
    var name by rememberSaveable { mutableStateOf(item.name.orEmpty()) }
    var icon by rememberSaveable { mutableStateOf(item.icon.orEmpty()) }
    var color by rememberSaveable { mutableStateOf(item.color) }
    var inGroupSwitch by rememberSaveable { mutableStateOf(groupSwitch) }
    var withRowButton by rememberSaveable { mutableStateOf(rowButton) }
    var askFirst by rememberSaveable { mutableStateOf(item.asksFirst) }
    var visibility by rememberSaveable(stateSaver = VisibilitySaver) { mutableStateOf(item.visibility) }
    val hasQuick = EntityPresenter.hasQuickAction(item.entityId)
    // What tapping the item and its tile's icon do, with the entity each runs when set to run one.
    var tapChoice by rememberSaveable { mutableStateOf(tapChoiceOf(item, hasQuick)) }
    var tapTarget by rememberSaveable { mutableStateOf(item.tapAction?.target) }
    var iconChoice by rememberSaveable { mutableStateOf(iconChoiceOf(item, hasQuick)) }
    var iconTarget by rememberSaveable { mutableStateOf(item.iconAction?.target) }
    // What it shows for its state: the state and attributes, in this order.
    var content by rememberSaveable { mutableStateOf(contentOf(item)) }
    var pickingContent by rememberSaveable { mutableStateOf(false) }
    // Whose entity to run is being picked.
    var picking by rememberSaveable { mutableStateOf<ActionSlot?>(null) }
    val runs = listOfNotNull(
        tapTarget.takeIf { tapChoice == TapChoice.ENTITY },
        iconTarget.takeIf { iconChoice == IconChoice.ENTITY && item.style == ItemStyle.TILE },
    )
    val confirmable = WidgetItem.confirmable(item.entityId) || runs.any { WidgetItem.confirmable(it) }
    val iconValid = isIconValid(icon)
    val context = LocalContext.current
    // Only this entity's state: the dialog isn't redrawn for every other entity's.
    val states by StateRepository.states.collectAsState()
    val state by remember(item.entityId) { derivedStateOf { states[item.entityId] } }
    // The attributes there are to show; those set stay among them even if the entity has them no more.
    val attributes = remember(item.entityId, state, content) {
        (AttributeText.choices(item.entityId, state) + (content - WidgetItem.STATE)).distinct()
    }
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
                        canHide = item.style == ItemStyle.CHIP,
                        suggestions = {
                            IconSuggestions.forEntity(item.entityId.substringBefore('.'), state?.deviceClass, name.ifBlank { defaultName })
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                // What tapping it does: open the controls, toggle or run it, run
                // another entity, picked in a field under it shown only then, or nothing.
                val tapOptions = listOfNotNull(
                    TapChoice.CONTROLS to stringResource(R.string.item_tap_controls),
                    (TapChoice.QUICK to stringResource(R.string.item_tap_quick)).takeIf { hasQuick },
                    TapChoice.ENTITY to stringResource(R.string.item_tap_entity),
                    TapChoice.NONE to stringResource(R.string.item_tap_none),
                )
                val tapLabel = stringResource(
                    when {
                        item.style == ItemStyle.CHIP -> R.string.item_tap_chip
                        inGroup -> R.string.item_tap_row
                        else -> R.string.item_tap_tile
                    }
                )
                val tapFields = @Composable {
                    ActionField(
                        tapLabel, tapOptions, tapChoice, TapChoice.ENTITY, tapTarget?.let { entityName(it, states) },
                        targetMissing = tapTarget?.let(isMissing) == true,
                        onSelect = { tapChoice = it },
                        onPickEntity = { picking = ActionSlot.TAP },
                    )
                }
                val hasIconTap = item.style == ItemStyle.TILE
                val iconTapFields = @Composable {
                    val iconOptions = listOfNotNull(
                        (IconChoice.QUICK to stringResource(R.string.item_tap_quick)).takeIf { hasQuick },
                        IconChoice.CONTROLS to stringResource(R.string.item_tap_controls),
                        IconChoice.ENTITY to stringResource(R.string.item_tap_entity),
                    )
                    ActionField(
                        stringResource(R.string.item_icon_tap), iconOptions, iconChoice, IconChoice.ENTITY, iconTarget?.let { entityName(it, states) },
                        targetMissing = iconTarget?.let(isMissing) == true,
                        onSelect = { iconChoice = it },
                        onPickEntity = { picking = ActionSlot.ICON },
                    )
                }

                // Sections: how it looks, what tapping it does (and whether that asks first), its place in the group.
                Section(stringResource(R.string.item_section_look), first = true) {
                    nameField()
                    iconField()
                    ColorField(color, { color = it })
                    if (attributes.isNotEmpty()) {
                        ContentField(item.entityId, content, onClick = { pickingContent = true })
                    }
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
                if (inGroupSwitch != null || withRowButton != null) {
                    Section(stringResource(R.string.item_section_group)) {
                        inGroupSwitch?.let { on ->
                            SettingSwitch(R.string.member_group_switch, R.string.member_group_switch_help, on) { inGroupSwitch = it }
                        }
                        withRowButton?.let { on -> SettingSwitch(R.string.member_row_button, null, on) { withRowButton = it } }
                    }
                }
                Section(stringResource(R.string.item_section_visibility)) {
                    VisibilitySection(visibility, { visibility = it }, entities, registry, sameDevice, isMissing = isMissing)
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
                            it.withChoices(tapChoice, tapTarget, iconChoice, iconTarget, hasQuick)
                        }.withConfirm(askFirst).withContent(content).copy(color = color, visibility = visibility),
                        inGroupSwitch,
                        withRowButton,
                    )
                },
            ) { Text(stringResource(if (savesNow) R.string.save else R.string.done)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )

    if (pickingContent) {
        ContentPickerDialog(
            entityId = item.entityId,
            state = state,
            attributes = attributes,
            content = content,
            onDismiss = { pickingContent = false },
            onPicked = {
                content = it
                pickingContent = false
            },
        )
    }

    picking?.let { slot ->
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

/** The entity an action runs, by name. */
private fun entityName(target: String, states: Map<String, EntityState>): String = states[target]?.friendlyName ?: target

/**
 * What a tap does, one of [options] picked from a drop-down; when it is [runs], running another
 * entity, that entity ([target], by name) shows in a field linked to it, which picks another
 * ([onPickEntity]), and says so if Home Assistant doesn't have it ([targetMissing]).
 * Picking [runs] with no entity yet picks one first: the choice holds once one is.
 */
@Composable
internal fun <T> ActionField(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    runs: T,
    target: String?,
    onSelect: (T) -> Unit,
    onPickEntity: () -> Unit,
    targetMissing: Boolean = false,
) {
    Column {
        ChoiceField(label, options, selected) { choice -> if (choice == runs && target == null) onPickEntity() else onSelect(choice) }
        if (selected == runs) {
            Linked { PickerField(stringResource(R.string.item_pick_entity), target.orEmpty(), targetMissing, onClick = onPickEntity) }
        }
    }
}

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
 * A field showing [value], an entity's name or what an item shows, that opens a picker for it when tapped ([onClick]),
 * as the icon's field does.
 */
@Composable
internal fun PickerField(
    label: String,
    value: String,
    missing: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val missingText = stringResource(R.string.state_missing)
    Box {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            isError = missing,
            leadingIcon = leading,
            supportingText = if (missing) ({ Text(stringResource(R.string.state_missing)) }) else null,
            trailingIcon = { MdiIcon("chevron-right", null) },
            // Only the overlay below is focused and announced, so a keyboard or TalkBack opens the picker too.
            modifier = Modifier.fillMaxWidth().focusProperties { canFocus = false }.clearAndSetSemantics {},
        )
        Box(
            Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(4.dp))
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = if (missing) "$label: $value, $missingText" else "$label: $value" },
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
    ActionType.QUICK_ACTION -> if (hasQuickAction) TapChoice.QUICK else TapChoice.CONTROLS
    ActionType.RUN_ENTITY -> TapChoice.ENTITY
    ActionType.NONE -> TapChoice.NONE
}

/** What tapping [item]'s icon does, as one of the dialog's choices. */
internal fun iconChoiceOf(item: WidgetItem, hasQuickAction: Boolean): IconChoice = when (item.effectiveIconAction.action) {
    ActionType.RUN_ENTITY -> IconChoice.ENTITY
    ActionType.QUICK_ACTION -> if (hasQuickAction) IconChoice.QUICK else IconChoice.CONTROLS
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
        TapChoice.QUICK -> ItemAction.QUICK_ACTION
        TapChoice.ENTITY -> runs(tapTarget, tapAction) ?: ItemAction.MORE_INFO
        TapChoice.NONE -> ItemAction.NONE
    }
    val onIcon = when (icon) {
        IconChoice.QUICK -> ItemAction.QUICK_ACTION
        IconChoice.CONTROLS -> ItemAction.MORE_INFO
        IconChoice.ENTITY -> runs(iconTarget, iconAction) ?: defaultIconAction
    }
    return withTapAction(onTap, hasQuickAction).withIconAction(onIcon, hasQuickAction)
}

/** A setting that is on or off: [label] with [help], if any, under it, and a switch at the end. */
@Composable
internal fun SettingSwitch(label: Int, help: Int?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
            if (help != null) {
                Text(
                    stringResource(help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = on, onCheckedChange = null)
    }
}
