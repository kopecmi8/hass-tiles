package io.github.kopecmi8.hasstiles.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.MemberSettings
import io.github.kopecmi8.hasstiles.data.RoomTile
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.TapMode
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.Area
import io.github.kopecmi8.hasstiles.ha.Registry
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import io.github.kopecmi8.hasstiles.widget.RoomPresenter
import io.github.kopecmi8.hasstiles.widget.hasQuickAction
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Edits a room, or makes a new one when [initial] is null: its name, icon and entities. An area
 * from Home Assistant fills them all in, replacing what was there; after that the list is the
 * user's own, to change and reorder (as the widget's list: by its handle or by holding a row) as
 * they like. The room sheet shows the entities in that order. Tapping one gives it its own name,
 * icon and tap, as on the widget. The tile's own settings ([RoomTileSection]) come before them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RoomEditor(
    initial: WidgetItem?,
    base: WidgetItem?,
    saved: WidgetItem?,
    all: List<EntityState>?,
    registry: Registry,
    onCancel: () -> Unit,
    onSave: (WidgetItem) -> Unit,
) {
    val context = LocalContext.current
    // The room the edits here go on (what [edited] copies the rest from), and the room as saved
    // that they started from; both move on when the room is saved elsewhere meanwhile.
    var origin by remember { mutableStateOf(initial) }
    var from by remember { mutableStateOf(base) }
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var icon by remember { mutableStateOf(initial?.icon.orEmpty()) }
    val members = remember { mutableStateListOf(*initial?.members.orEmpty().toTypedArray()) }
    val settings = remember { mutableStateMapOf<String, MemberSettings>().apply { putAll(initial?.memberSettings.orEmpty()) } }
    var editingMember by remember { mutableStateOf<String?>(null) }
    var tile by remember { mutableStateOf(initial?.tile ?: RoomTile()) }
    var tap by remember { mutableStateOf(initial?.tapMode ?: TapMode.CONTROLS) }
    var tilePick by remember { mutableStateOf<TilePick?>(null) }
    var query by remember { mutableStateOf("") }
    var triedToSave by remember { mutableStateOf(false) }
    // The area the room was last filled in from, shown selected.
    var pickedArea by remember { mutableStateOf<String?>(null) }
    // With many areas only the first few show, until the user asks for all.
    var allAreas by remember { mutableStateOf(false) }
    val states by StateRepository.states.collectAsState()
    val iconValid = icon.isBlank() || MdiIcons.has(icon.trim())

    val searchable = remember(all) { all.orEmpty().map(::SearchEntry) }
    val candidates = remember(searchable, query, registry) { rankCandidates(searchable, query, registry) }
    val searching = query.isNotBlank()
    val listState = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val haptics = LocalHapticFeedback.current
    // Indices here count every row of the list (fields, headers, ...); go by keys instead.
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromIndex = members.indexOfFirst { "member_$it" == from.key }
        val toIndex = members.indexOfFirst { "member_$it" == to.key }
        if (fromIndex >= 0 && toIndex >= 0) {
            members.add(toIndex, members.removeAt(fromIndex))
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }
    LaunchedEffect(query) { listState.scrollToItem(0) }
    BackHandler(onBack = onCancel)

    fun memberItem(entityId: String): WidgetItem {
        val s = settings[entityId]
        return WidgetItem(entityId, name = s?.name, icon = s?.icon, tap = s?.tap)
    }

    /** Whether the room's switch turns [entityId] on and off, as set or by default. */
    fun inRoomSwitch(entityId: String): Boolean =
        WidgetItem.roomSwitchable(entityId) && (settings[entityId]?.roomSwitch ?: WidgetItem.roomSwitchDefault(entityId))

    /** The room as it would be saved now, but for its name being required. */
    fun edited(): WidgetItem {
        val iconValue = icon.trim().ifBlank { null }
        val room = (origin?.copy(name = name.trim(), icon = iconValue) ?: WidgetItem.room(name.trim(), iconValue, emptyList()))
            .copy(roomTile = tile.takeUnless { it.isDefault })
            .withMembers(members.toList(), settings)
        return room.withTap(tap, hasQuickAction(room))
    }

    // Saved elsewhere meanwhile (e.g. from the room's sheet while this waited in the background):
    // show it, with the edits made here on top. Not while a dialog holds a member or tile setting.
    LaunchedEffect(saved, editingMember, tilePick) {
        val was = from ?: return@LaunchedEffect
        if (saved == null || saved == was || editingMember != null || tilePick != null) return@LaunchedEffect
        val merged = saved.withEdits(was, edited())
        origin = merged
        from = saved
        // Typed text stays as it is unless it changed.
        if (merged.name.orEmpty() != name.trim()) name = merged.name.orEmpty()
        if (merged.icon.orEmpty() != icon.trim()) icon = merged.icon.orEmpty()
        if (merged.members != members.toList()) {
            members.clear()
            members.addAll(merged.members)
        }
        settings.clear()
        settings.putAll(merged.memberSettings)
        tile = merged.tile
        tap = merged.tapMode
    }

    /**
     * Fills the room in from [area], replacing what was there: tapping another area starts over
     * instead of piling one area's entities onto another's. The sensors the area shows its
     * temperature and humidity with go on the tile, not in the list.
     */
    fun fillFrom(area: Area) {
        pickedArea = area.id
        name = area.name
        icon = area.icon.orEmpty()
        val byId = all.orEmpty().associateBy { it.entityId }
        // Config, diagnostic and hidden entities stay out, like HA's own area page; things to
        // control come first, then sensors.
        val entities = registry.entitiesIn(area.id)
            .mapNotNull { byId[it] }
            .filter { entityTier(it, registry.entities[it.entityId]) < 2 }
            .sortedWith(compareBy({ entityTier(it, registry.entities[it.entityId]) }, { it.friendlyName.lowercase() }))
        val tileSensors = setOfNotNull(area.temperatureSensor, area.humiditySensor)
        members.clear()
        members.addAll(entities.map { it.entityId }.filter { it !in tileSensors })
        settings.clear()
        tile = tile.copy(temperature = area.temperatureSensor, humidity = area.humiditySensor)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCancel) { MdiIcon("arrow-left", stringResource(R.string.back)) }
            Text(
                if (initial == null) stringResource(R.string.room_new) else stringResource(R.string.room),
                style = MaterialTheme.typography.titleLarge,
            )
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.room_search)) },
            leadingIcon = { MdiIcon("magnify", null) },
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton(onClick = { query = "" }) { MdiIcon("close", stringResource(R.string.cancel)) } }
            } else {
                null
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyColumn(state = listState, modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (!searching) item(key = "name") {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.item_name)) },
                        isError = triedToSave && name.isBlank(),
                        supportingText = if (triedToSave && name.isBlank()) {
                            { Text(stringResource(R.string.room_name_required)) }
                        } else {
                            null
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = icon,
                        onValueChange = { icon = it },
                        label = { Text(stringResource(R.string.item_icon)) },
                        placeholder = { Text("mdi:${RoomPresenter.DEFAULT_ICON}") },
                        leadingIcon = { MdiIcon(if (iconValid && icon.isNotBlank()) icon.trim() else RoomPresenter.DEFAULT_ICON, null) },
                        isError = !iconValid,
                        supportingText = { Text(stringResource(if (iconValid) R.string.item_icon_help else R.string.item_icon_unknown)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (!searching && registry.areas.isNotEmpty()) item(key = "areas") {
                Column {
                    SectionHeader(stringResource(R.string.room_from_area))
                    FlowRow(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val hidden = registry.areas.size - AREAS_SHOWN
                        // One more fits in the space the "more" chip would take.
                        val shown = if (allAreas || hidden <= 1) registry.areas else registry.areas.take(AREAS_SHOWN)
                        shown.forEach { area ->
                            FilterChip(
                                selected = pickedArea == area.id,
                                onClick = { fillFrom(area) },
                                label = { Text(area.name) },
                                leadingIcon = area.icon?.let { { MdiIcon(it, null, size = 18.dp) } },
                            )
                        }
                        if (hidden > 1) {
                            FilterChip(
                                selected = false,
                                onClick = { allAreas = !allAreas },
                                label = {
                                    Text(
                                        if (allAreas) stringResource(R.string.room_areas_fewer)
                                        else pluralStringResource(R.plurals.room_areas_more, hidden, hidden)
                                    )
                                },
                                leadingIcon = { MdiIcon(if (allAreas) "chevron-up" else "chevron-down", null, size = 18.dp) },
                            )
                        }
                    }
                }
            }
            if (!searching) item(key = "tile") {
                RoomTileSection(
                    tile = tile,
                    onTile = { tile = it },
                    tap = tap,
                    onTap = { tap = it },
                    hasLights = members.any { it.startsWith("light.") },
                    hasQuickAction = hasQuickAction(edited()),
                    states = states,
                    onPick = { tilePick = it },
                )
            }
            if (!searching) item(key = "members_header") { SectionHeader(stringResource(R.string.room_members)) }
            if (!searching && members.isEmpty()) item(key = "members_empty") {
                Text(
                    stringResource(R.string.room_members_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            if (!searching) itemsIndexed(members, key = { _, it -> "member_$it" }) { index, entityId ->
                ReorderableItem(reorderState, key = "member_$entityId") { isDragging ->
                    val state = states[entityId]
                    val p = EntityPresenter.present(context, RoomPresenter.shownMember(name, memberItem(entityId), state), state)
                    val elevation by animateDpAsState(if (isDragging) 6.dp else 0.dp, label = "drag")
                    val moveUp = stringResource(R.string.move_up)
                    val moveDown = stringResource(R.string.move_down)
                    Surface(shadowElevation = elevation, tonalElevation = elevation) {
                        ListItem(
                            modifier = Modifier
                                .clickable { editingMember = entityId }
                                // Hold a row to drag it; the handle on the left drags at once.
                                .longPressDraggableHandle(onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) })
                                // Without dragging (e.g. with TalkBack): move up / down from the actions menu.
                                .semantics {
                                    customActions = listOfNotNull(
                                        if (index > 0) CustomAccessibilityAction(moveUp) {
                                            members.add(index - 1, members.removeAt(index)); true
                                        } else null,
                                        if (index < members.lastIndex) CustomAccessibilityAction(moveDown) {
                                            members.add(index + 1, members.removeAt(index)); true
                                        } else null,
                                    )
                                },
                            leadingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(width = 32.dp, height = 48.dp)
                                            .draggableHandle(onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) })
                                            .clearAndSetSemantics { },
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        MdiIcon("drag", null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    TileIcon(p)
                                }
                            },
                            headlineContent = { Text(p.name, maxLines = 2) },
                            supportingContent = {
                                // Where the room's switch differs from what it does by default, say so.
                                val switched = inRoomSwitch(entityId)
                                val note = when {
                                    switched == WidgetItem.roomSwitchDefault(entityId) -> null
                                    switched -> stringResource(R.string.member_in_room_switch)
                                    else -> stringResource(R.string.member_not_in_room_switch)
                                }
                                Text(listOfNotNull(note, p.stateText.ifEmpty { null }).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            trailingContent = {
                                IconButton(onClick = { members.remove(entityId) }) { MdiIcon("close", stringResource(R.string.remove)) }
                            },
                        )
                    }
                }
            }
            if (!searching) item(key = "all_header") { SectionHeader(stringResource(R.string.configure_add)) }
            when {
                all == null -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                candidates.isEmpty() -> item(key = "no_results") {
                    Text(
                        stringResource(R.string.configure_no_results, query.trim()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                else -> items(candidates, key = { "all_" + it.entityId }) { entity ->
                    val p = EntityPresenter.present(context, WidgetItem(entity.entityId), entity)
                    val added = entity.entityId in members
                    ListItem(
                        modifier = Modifier.clickable {
                            if (added) members.remove(entity.entityId) else members.add(entity.entityId)
                            if (searching) {
                                query = ""
                                focusManager.clearFocus()
                                keyboard?.hide()
                            }
                        },
                        leadingContent = { TileIcon(p) },
                        headlineContent = { Text(p.name, maxLines = 2) },
                        supportingContent = { Text("${entity.entityId} · ${p.stateText}", maxLines = 1) },
                        trailingContent = if (added) {
                            { MdiIcon("check-circle", stringResource(R.string.room_members), tint = MaterialTheme.colorScheme.primary) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
        if (!WindowInsets.isImeVisible) HorizontalDivider()
        if (!WindowInsets.isImeVisible) Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            Button(
                enabled = iconValid && members.isNotEmpty(),
                onClick = {
                    triedToSave = true
                    if (name.isBlank()) return@Button
                    onSave(edited())
                },
            ) { Text(stringResource(R.string.save)) }
        }
    }

    tilePick?.let { pick ->
        RoomTileDialogs(
            pick = pick,
            tile = tile,
            onTile = { tile = it },
            onPick = { tilePick = it },
            all = searchable,
            members = members,
            area = roomArea(members, registry, pickedArea),
            registry = registry,
        )
    }

    editingMember?.let { entityId ->
        val state = states[entityId]
        EditItemDialog(
            item = memberItem(entityId),
            defaultName = RoomPresenter.shownMember(name, WidgetItem(entityId), state).name
                ?: state?.friendlyName ?: entityId,
            onDismiss = { editingMember = null },
            roomSwitch = inRoomSwitch(entityId).takeIf { WidgetItem.roomSwitchable(entityId) },
            onSave = { edited, roomSwitch ->
                // Stored only when it differs from the default, so the default can still change.
                val s = MemberSettings(
                    edited.name, edited.icon, edited.tap,
                    roomSwitch = roomSwitch?.takeIf { it != WidgetItem.roomSwitchDefault(entityId) },
                )
                if (s.isDefault) settings.remove(entityId) else settings[entityId] = s
                editingMember = null
            },
        )
    }
}

/** How many areas show before the rest are folded away. */
private const val AREAS_SHOWN = 6
