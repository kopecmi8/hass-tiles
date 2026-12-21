package io.github.kopecmi8.hasstiles.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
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
import io.github.kopecmi8.hasstiles.data.ConfirmMode
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.TapMode
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import io.github.kopecmi8.hasstiles.widget.MdiIcons

/**
 * An entity's own name, icon, what tapping it does and whether triggering it asks first, for an
 * item on the widget or a group's member. [defaultName] shows what an empty name stands for. For a
 * group's member the group's switch can turn on and off, [groupSwitch] is whether it does; for one
 * that can have a button in its row in the group's sheet, [rowButton] is whether it has. [onSave]
 * gives them back as set (null when there is none to set).
 */
@Composable
internal fun EditItemDialog(
    item: WidgetItem,
    defaultName: String,
    onDismiss: () -> Unit,
    groupSwitch: Boolean? = null,
    rowButton: Boolean? = null,
    onSave: (item: WidgetItem, groupSwitch: Boolean?, rowButton: Boolean?) -> Unit,
) {
    // Saved, so what was set here stays when the screen is rotated.
    var name by rememberSaveable { mutableStateOf(item.name.orEmpty()) }
    var icon by rememberSaveable { mutableStateOf(item.icon.orEmpty()) }
    var tap by rememberSaveable { mutableStateOf(item.tapMode) }
    var inGroupSwitch by rememberSaveable { mutableStateOf(groupSwitch) }
    var withRowButton by rememberSaveable { mutableStateOf(rowButton) }
    var askFirst by rememberSaveable { mutableStateOf(item.confirm != ConfirmMode.NONE) }
    val confirmable = WidgetItem.confirmable(item.entityId)
    val hasQuick = EntityPresenter.hasQuickAction(item.entityId)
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
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                if (hasQuick) {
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
                withRowButton?.let { on ->
                    SettingSwitch(R.string.member_row_button, R.string.member_row_button_help, on) { withRowButton = it }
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
                        ).withTap(tap, hasQuick).withConfirm(askFirst),
                        inGroupSwitch,
                        withRowButton,
                    )
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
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
