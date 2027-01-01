package io.github.kopecmi8.hasstiles.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ConfirmMode
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.GroupIconAction
import io.github.kopecmi8.hasstiles.data.GroupTile
import io.github.kopecmi8.hasstiles.data.TapMode
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.Registry
import io.github.kopecmi8.hasstiles.widget.EntityPresenter

/** Which of the tile's settings has its dialog open. */
internal enum class TilePick { MAIN, ICON, ENTITY, TAP }

/**
 * The group tile's settings in the group editor: the main entity it stands for, whether it shows
 * what the group's sensors read, whether it counts the lights on, what its icon does and what
 * tapping it does.
 * The dialogs [onPick] opens are [GroupTileDialogs].
 */
@Composable
internal fun GroupTileSection(
    tile: GroupTile,
    onTile: (GroupTile) -> Unit,
    tap: TapMode,
    hasLights: Boolean,
    hasQuickAction: Boolean,
    members: List<String>,
    states: Map<String, EntityState>,
    isMissing: (String) -> Boolean,
    onPick: (TilePick) -> Unit,
) {
    val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)
    Column {
        SectionHeader(stringResource(R.string.group_tile))
        ListItem(
            modifier = Modifier.clickable { onPick(TilePick.MAIN) },
            colors = transparent,
            leadingContent = { MdiIcon("star-outline", null) },
            headlineContent = { Text(stringResource(R.string.group_tile_main)) },
            supportingContent = {
                val main = tile.main
                if (main == null) Text(stringResource(R.string.group_tile_main_none))
                else Text(if (isMissing(main)) missingLabel(main) else entityLabel(main, states), maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
        )
        ListItem(
            modifier = Modifier.clickable { onTile(tile.copy(showReadings = !tile.showReadings)) },
            colors = transparent,
            leadingContent = { MdiIcon("gauge", null) },
            headlineContent = { Text(stringResource(R.string.group_tile_readings)) },
            trailingContent = { Switch(checked = tile.showReadings, onCheckedChange = { onTile(tile.copy(showReadings = it)) }) },
        )
        // The main entity's state takes the place of the count.
        if (hasLights && tile.main == null) {
            ListItem(
                modifier = Modifier.clickable { onTile(tile.copy(showLights = !tile.showLights)) },
                colors = transparent,
                leadingContent = { MdiIcon("lightbulb-group-outline", null) },
                headlineContent = { Text(stringResource(R.string.group_tile_lights)) },
                trailingContent = { Switch(checked = tile.showLights, onCheckedChange = { onTile(tile.copy(showLights = it)) }) },
            )
        }
        ListItem(
            modifier = Modifier.clickable { onPick(TilePick.ICON) },
            colors = transparent,
            leadingContent = { MdiIcon("gesture-tap", null) },
            headlineContent = { Text(stringResource(R.string.item_icon_tap)) },
            supportingContent = { Text(iconChoice(tile, states, isMissing), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        )
        // A member asks as it is set itself; for another entity the icon runs it is set here.
        tile.iconEntity?.takeIf { it !in members && WidgetItem.confirmable(it) && EntityPresenter.hasQuickAction(it) }?.let { id ->
            val asks = tile.confirmOf(id) != ConfirmMode.NONE
            fun onAsk(on: Boolean) = onTile(tile.withConfirm(id, if (on) ConfirmMode.DIALOG else ConfirmMode.NONE))
            ListItem(
                modifier = Modifier.clickable { onAsk(!asks) }.padding(start = 40.dp),
                colors = transparent,
                leadingContent = { MdiIcon("subdirectory-arrow-right", null) },
                headlineContent = { Text(stringResource(R.string.item_confirm)) },
                trailingContent = { Switch(checked = asks, onCheckedChange = ::onAsk) },
            )
        }
        if (hasQuickAction) {
            ListItem(
                modifier = Modifier.clickable { onPick(TilePick.TAP) },
                colors = transparent,
                leadingContent = { MdiIcon("gesture-tap-button", null) },
                headlineContent = { Text(stringResource(R.string.item_tap_tile)) },
                supportingContent = { Text(stringResource(tapLabel(tap))) },
            )
        }
    }
}

private fun tapLabel(tap: TapMode): Int = when (tap) {
    TapMode.CONTROLS -> R.string.group_tap_open
    TapMode.QUICK -> R.string.group_tap_quick
}

/** The dialog for [pick]: the main entity, what the icon does, the entity it runs, or what tapping the tile does. */
@Composable
internal fun GroupTileDialogs(
    pick: TilePick,
    tile: GroupTile,
    onTile: (GroupTile) -> Unit,
    tap: TapMode,
    onTap: (TapMode) -> Unit,
    onPick: (TilePick?) -> Unit,
    all: List<SearchEntry>,
    members: List<String>,
    area: String?,
    registry: Registry,
) {
    val mainRuns = tile.main?.let(EntityPresenter::actsByDefault) == true
    when (pick) {
        TilePick.MAIN -> EntityPickerDialog(
            title = stringResource(R.string.group_tile_main),
            fixed = listOf(null to stringResource(R.string.group_tile_main_none)),
            selected = tile.main,
            inputs = listOf(all, members.toList(), area, registry),
            candidates = { query -> mainCandidates(all, members, area, registry, query) },
            none = stringResource(R.string.state_loading),
            onDismiss = { onPick(null) },
            onPicked = { id ->
                onTile(tile.withMain(id))
                onPick(null)
            },
        )
        TilePick.ICON -> AlertDialog(
            onDismissRequest = { onPick(null) },
            title = { Text(stringResource(R.string.item_icon_tap)) },
            text = {
                Column(Modifier.selectableGroup()) {
                    if (mainRuns) RadioRow(stringResource(R.string.group_icon_main), tile.iconAction == GroupIconAction.MAIN) {
                        onTile(tile.copy(iconAction = GroupIconAction.MAIN))
                        onPick(null)
                    }
                    RadioRow(stringResource(R.string.group_icon_lights), tile.iconAction == GroupIconAction.LIGHTS) {
                        onTile(tile.copy(iconAction = GroupIconAction.LIGHTS))
                        onPick(null)
                    }
                    // The entity is picked next; the choice holds only once one is.
                    RadioRow(stringResource(R.string.group_icon_entity), tile.iconAction == GroupIconAction.SCENE || tile.iconAction == GroupIconAction.ENTITY) {
                        onPick(TilePick.ENTITY)
                    }
                    RadioRow(
                        stringResource(R.string.group_icon_none),
                        tile.iconAction == GroupIconAction.NONE || (tile.iconAction == GroupIconAction.MAIN && !mainRuns),
                    ) {
                        // Already so for a main entity that has no quick action; another one picked later may have.
                        if (tile.iconAction != GroupIconAction.MAIN || mainRuns) onTile(tile.copy(iconAction = GroupIconAction.NONE))
                        onPick(null)
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { onPick(null) }) { Text(stringResource(R.string.cancel)) } },
        )
        TilePick.ENTITY -> EntityPickerDialog(
            title = stringResource(R.string.item_pick_entity),
            fixed = emptyList(),
            selected = tile.scene.takeIf { tile.iconAction == GroupIconAction.SCENE || tile.iconAction == GroupIconAction.ENTITY },
            inputs = listOf(all, area, registry),
            candidates = { query -> actionCandidates(all, area, registry, query) },
            none = stringResource(R.string.item_pick_entity_none),
            onDismiss = { onPick(null) },
            onPicked = { id ->
                if (id != null) onTile(tile.withIconEntity(id))
                onPick(null)
            },
        )
        TilePick.TAP -> AlertDialog(
            onDismissRequest = { onPick(null) },
            title = { Text(stringResource(R.string.item_tap_tile)) },
            text = {
                Column(Modifier.selectableGroup()) {
                    listOf(TapMode.CONTROLS, TapMode.QUICK).forEach { mode ->
                        RadioRow(stringResource(tapLabel(mode)), selected = tap == mode) {
                            onTap(mode)
                            onPick(null)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { onPick(null) }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/**
 * Picks an entity from [candidates] of the search, or one of the [fixed] choices above them
 * (their value, and its label). [selected] is marked, and comes first until the user searches, so
 * it needn't be looked for. [none] says there is nothing to pick.
 * [inputs] are what [candidates] reads besides the query, so the list follows them: the entities
 * and the registry may still be loading when the dialog opens.
 */
@Composable
internal fun EntityPickerDialog(
    title: String,
    fixed: List<Pair<String?, String>>,
    selected: String?,
    inputs: List<Any?>,
    candidates: (String) -> List<EntityState>,
    none: String,
    onDismiss: () -> Unit,
    onPicked: (String?) -> Unit,
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val results = remember(query, inputs, selected) {
        candidates(query).let { if (query.isBlank()) it.withFirst(selected) else it }
    }
    val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.group_tile_search)) },
                    leadingIcon = { MdiIcon("magnify", null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 360.dp).padding(top = 8.dp)) {
                    if (query.isBlank()) items(fixed, key = { "fixed_${it.first}" }) { (value, label) ->
                        ListItem(
                            modifier = Modifier.clickable { onPicked(value) },
                            colors = transparent,
                            headlineContent = { Text(label) },
                            trailingContent = picked(value == selected),
                        )
                    }
                    if (results.isEmpty()) item(key = "none") {
                        Text(
                            if (query.isBlank()) none else stringResource(R.string.configure_no_results, query.trim()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                    items(results, key = { it.entityId }) { entity ->
                        val p = EntityPresenter.present(context, WidgetItem(entity.entityId), entity)
                        ListItem(
                            modifier = Modifier.clickable { onPicked(entity.entityId) },
                            colors = transparent,
                            leadingContent = { TileIcon(p) },
                            headlineContent = { Text(p.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(p.stateText, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingContent = picked(entity.entityId == selected),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun picked(selected: Boolean): (@Composable () -> Unit)? =
    if (selected) ({ MdiIcon("check", null, tint = MaterialTheme.colorScheme.primary) }) else null

@Composable
internal fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun iconChoice(tile: GroupTile, states: Map<String, EntityState>, isMissing: (String) -> Boolean): String = when (tile.iconAction) {
    GroupIconAction.LIGHTS -> stringResource(R.string.group_icon_lights)
    GroupIconAction.SCENE, GroupIconAction.ENTITY ->
        tile.scene?.let { if (isMissing(it)) missingLabel(it) else states[it]?.friendlyName ?: it } ?: stringResource(R.string.group_icon_entity)
    GroupIconAction.MAIN ->
        stringResource(if (tile.main?.let(EntityPresenter::actsByDefault) == true) R.string.group_icon_main else R.string.group_icon_none)
    GroupIconAction.NONE -> stringResource(R.string.group_icon_none)
}

@Composable
private fun missingLabel(entityId: String): String = "$entityId · ${stringResource(R.string.state_missing)}"

@Composable
private fun entityLabel(entityId: String, states: Map<String, EntityState>): String {
    val state = states[entityId] ?: return entityId
    val p = EntityPresenter.present(LocalContext.current, WidgetItem(entityId), state)
    return "${p.name} · ${p.stateText}"
}
