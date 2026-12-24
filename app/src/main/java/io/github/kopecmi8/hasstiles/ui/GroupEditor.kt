package io.github.kopecmi8.hasstiles.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.MemberSettings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.Area
import io.github.kopecmi8.hasstiles.ha.ConnectionPlace
import io.github.kopecmi8.hasstiles.ha.Registry
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import io.github.kopecmi8.hasstiles.widget.GroupPresenter
import io.github.kopecmi8.hasstiles.widget.hasQuickAction
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Edits a group, or makes a new one when its [draft] has no base: its name, icon and entities. An area
 * from Home Assistant fills them all in, replacing what was there; after that the list is the
 * user's own, to change and reorder (as the widget's list: by its handle or by holding a row) as
 * they like. The group sheet shows the entities in that order. Tapping one gives it its own name,
 * icon and tap, as on the widget. The tile's own settings ([GroupTileSection]) come before them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GroupEditor(
    draft: GroupDraft,
    all: List<EntityState>?,
    registry: Registry,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    savesNow: Boolean,
    /** Saves a member the group had at once, once its dialog's edits are in [draft]; null when the group itself is new. */
    onSaveMember: ((String) -> Unit)? = null,
    /** Whether Home Assistant doesn't have an entity. */
    isMissing: (String) -> Boolean = { false },
) {
    val context = LocalContext.current
    // The group's fields live in the editor's draft, which follows the group as saved elsewhere.
    var name by draft::name
    var icon by draft::icon
    val members = draft.members
    val settings = draft.settings
    var tile by draft::tile
    var tap by draft::tap
    // Saved, so a member's dialog stays open when the screen is rotated.
    var editingMember by rememberSaveable { mutableStateOf<String?>(null) }
    // The group's condition open, out here: a lazy item scrolled away would close its dialog.
    val editingCondition = rememberSaveable { mutableStateOf<Int?>(null) }
    var tilePick by remember { mutableStateOf<TilePick?>(null) }
    var query by remember { mutableStateOf("") }
    var triedToSave by remember { mutableStateOf(false) }
    // With many areas only the first few show, until the user asks for all.
    var allAreas by remember { mutableStateOf(false) }
    val states by StateRepository.states.collectAsState()
    // Home or away as the widget has it, for the conditions that ask.
    val home by ConnectionPlace.home.collectAsState()
    val iconValid = icon.isBlank() || MdiIcons.has(icon.trim())
    // Without an icon of its own the group shows its area's: as HA has it now, until the areas
    // load as it was last read.
    val linkedArea = registry.areas.firstOrNull { it.id == draft.areaId }
    val areaIcon = if (linkedArea != null) linkedArea.icon else draft.areaIcon.takeIf { draft.areaId != null }

    // Stays on after adding an entity, to add more of a room's or a kind; a search doesn't.
    var picked by rememberSaveable(stateSaver = EntityFilter.Saver) { mutableStateOf(EntityFilter()) }
    // Only once there is something to filter: until then the list, and its filters, would be hidden for nothing.
    val filter = if (all == null) EntityFilter() else picked.knownIn(registry)
    val searchable = remember(all, registry) { searchEntries(all.orEmpty(), registry) }
    val candidates = remember(searchable, query, registry, filter) { rankCandidates(searchable, query, registry, filter) }
    val searching = query.isNotBlank()
    val narrowed = searching || filter.isActive
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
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
    LaunchedEffect(query, filter) { listState.scrollToItem(0) }
    // Saved, so the question stays when the screen is rotated. Cancel discards without asking.
    var leaving by rememberSaveable { mutableStateOf(false) }
    fun leave() { if (draft.hasEdits) leaving = true else onCancel() }
    BackHandler(onBack = ::leave)
    if (leaving) LeaveDialog(onDiscard = { leaving = false; onCancel() }, onStay = { leaving = false })

    fun memberItem(entityId: String): WidgetItem {
        val s = settings[entityId]
        return WidgetItem(entityId, style = s?.style ?: ItemStyle.TILE, name = s?.name, icon = s?.icon, tap = s?.tap, tapAction = s?.tapAction, iconAction = s?.iconAction)
    }

    /** Whether the group's switch turns [entityId] on and off, as set or by default. */
    fun inGroupSwitch(entityId: String): Boolean =
        WidgetItem.groupSwitchable(entityId) && (settings[entityId]?.groupSwitch ?: WidgetItem.groupSwitchDefault(entityId))

    /**
     * Fills the group in from [area], replacing what was there: tapping another area starts over
     * instead of piling one area's entities onto another's. The sensors the area shows its
     * temperature and humidity with are chips, first in the list.
     */
    fun fillFrom(area: Area) {
        name = area.name
        // No icon of its own: it shows the area's, and follows it when it changes in HA.
        icon = ""
        draft.areaId = area.id
        draft.areaIcon = area.icon
        val byId = all.orEmpty().associateBy { it.entityId }
        // Config, diagnostic and hidden entities stay out, like HA's own area page; things to
        // control come first, then sensors.
        val entities = registry.entitiesIn(area.id)
            .mapNotNull { byId[it] }
            .filter { entityTier(it, registry.entities[it.entityId]) < 2 }
            .sortedWith(compareBy({ entityTier(it, registry.entities[it.entityId]) }, { it.friendlyName.lowercase() }))
        val tileSensors = setOfNotNull(area.temperatureSensor, area.humiditySensor)
        draft.replaceMembers((tileSensors + entities.map { it.entityId }).distinct(), chips = tileSensors)
        tile = tile.copy(temperature = null, humidity = null)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = ::leave) { MdiIcon("arrow-left", stringResource(R.string.back)) }
            Text(
                if (draft.base == null) stringResource(R.string.group_new) else stringResource(R.string.group),
                style = MaterialTheme.typography.titleLarge,
            )
        }
        EntitySearchBar(stringResource(R.string.group_search), query, { query = it }, filter, { picked = it }, all, registry)
        EntityList(listState, Modifier.weight(1f)) {
            if (!narrowed) item(key = "name") {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.item_name)) },
                        isError = triedToSave && name.isBlank(),
                        supportingText = if (triedToSave && name.isBlank()) {
                            { Text(stringResource(R.string.group_name_required)) }
                        } else {
                            null
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    IconField(
                        value = icon,
                        onValueChange = { icon = it },
                        defaultIcon = areaIcon?.removePrefix("mdi:") ?: GroupPresenter.DEFAULT_ICON,
                        suggestions = { IconSuggestions.forGroup(name) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (!narrowed && registry.areas.isNotEmpty()) item(key = "areas") {
                Column {
                    SectionHeader(stringResource(R.string.group_from_area))
                    FlowRow(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val hidden = registry.areas.size - AREAS_SHOWN
                        // One more fits in the space the "more" chip would take.
                        val shown = if (allAreas || hidden <= 1) registry.areas else registry.areas.take(AREAS_SHOWN)
                        shown.forEach { area ->
                            FilterChip(
                                // The area the group was filled in from, kept in the draft like the rest.
                                selected = draft.areaId == area.id,
                                // Tapping it again leaves the group as it is: refilling would undo
                                // what was changed since (members, their settings, the icon).
                                onClick = { if (draft.areaId != area.id) fillFrom(area) },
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
                                        if (allAreas) stringResource(R.string.group_areas_fewer)
                                        else pluralStringResource(R.plurals.group_areas_more, hidden, hidden)
                                    )
                                },
                                leadingIcon = { MdiIcon(if (allAreas) "chevron-up" else "chevron-down", null, size = 18.dp) },
                            )
                        }
                    }
                }
            }
            if (!narrowed) item(key = "tile") {
                GroupTileSection(
                    tile = tile,
                    onTile = { tile = it },
                    tap = tap,
                    hasLights = members.any { it.startsWith("light.") },
                    hasQuickAction = hasQuickAction(draft.edited()),
                    members = members,
                    states = states,
                    isMissing = isMissing,
                    onPick = { tilePick = it },
                )
            }
            if (!narrowed) item(key = "visibility_header") { SectionHeader(stringResource(R.string.item_section_visibility)) }
            if (!narrowed) item(key = "visibility") {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
                    VisibilitySection(
                        draft.visibility, { draft.visibility = it }, all ?: states.values,
                        editingState = editingCondition, withDialog = false, isMissing = isMissing,
                    )
                }
            }
            if (!narrowed) item(key = "members_header") { SectionHeader(stringResource(R.string.group_members)) }
            if (!narrowed && members.isEmpty()) item(key = "members_empty") {
                Text(
                    stringResource(R.string.group_members_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            if (!narrowed) itemsIndexed(members, key = { _, it -> "member_$it" }) { index, entityId ->
                ReorderableItem(reorderState, key = "member_$entityId") { isDragging ->
                    val missing = isMissing(entityId)
                    val state = states[entityId]
                    val p = EntityPresenter.present(context, GroupPresenter.shownMember(name, memberItem(entityId), state), state, missing)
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
                                // Where the group's switch differs from what it does by default, say so.
                                val switched = inGroupSwitch(entityId)
                                val note = when {
                                    switched == WidgetItem.groupSwitchDefault(entityId) -> null
                                    switched -> stringResource(R.string.member_in_group_switch)
                                    else -> stringResource(R.string.member_not_in_group_switch)
                                }
                                StateAndVisibility(
                                    listOfNotNull(note, p.stateText.ifEmpty { null }).joinToString(" · "),
                                    settings[entityId]?.visibility.orEmpty().mark(states, home, isMissing),
                                    missing = missing,
                                    usesMissing = memberItem(entityId).entityIds.any { it != entityId && isMissing(it) },
                                )
                            },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    // As on the widget: a chip at the top of the group's sheet instead of a row.
                                    val chip = settings[entityId]?.style == ItemStyle.CHIP
                                    FilterChip(
                                        selected = chip,
                                        onClick = { draft.setChip(entityId, !chip) },
                                        label = { Text(stringResource(R.string.configure_chip)) },
                                    )
                                    IconButton(onClick = { draft.removeMember(entityId) }) { MdiIcon("close", stringResource(R.string.remove)) }
                                }
                            },
                        )
                    }
                }
            }
            if (!narrowed) item(key = "all_header") { SectionHeader(stringResource(R.string.configure_add)) }
            when {
                all == null -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                candidates.isEmpty() -> item(key = "no_results") {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            noResults(query, filter),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (filter.isActive) TextButton(onClick = { picked = EntityFilter() }) { Text(stringResource(R.string.filter_clear)) }
                    }
                }
                else -> items(candidates, key = { "all_" + it.entityId }) { entity ->
                    val p = EntityPresenter.present(context, WidgetItem(entity.entityId), entity)
                    val added = entity.entityId in members
                    ListItem(
                        modifier = Modifier.clickable {
                            if (added) draft.removeMember(entity.entityId) else draft.addMember(entity.entityId)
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
                            { MdiIcon("check-circle", stringResource(R.string.group_members), tint = MaterialTheme.colorScheme.primary) }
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
                    if (name.isBlank()) {
                        // The name's field says what is missing: back to it from the results or from further down.
                        query = ""
                        picked = EntityFilter()
                        focusManager.clearFocus()
                        scope.launch { listState.scrollToItem(0) }
                        return@Button
                    }
                    onSave()
                },
            ) { Text(stringResource(if (savesNow) R.string.save else R.string.done)) }
        }
    }

    tilePick?.let { pick ->
        GroupTileDialogs(
            pick = pick,
            tile = tile,
            onTile = { tile = it },
            tap = tap,
            onTap = { tap = it },
            onPick = { tilePick = it },
            all = searchable,
            members = members,
            area = groupArea(members, registry, draft.areaId),
            registry = registry,
        )
    }

    VisibilityDialog(editingCondition, draft.visibility, { draft.visibility = it }, all ?: states.values, registry)

    // A member removed elsewhere takes its dialog with it.
    editingMember?.takeIf { it in members }?.let { entityId ->
        val state = states[entityId]
        // The member's settings as the dialog got them: its edits go on top of the settings as they
        // are when it closes, which may have been saved elsewhere meanwhile.
        val opened = remember(entityId) { settings[entityId] ?: MemberSettings() }
        EditItemDialog(
            item = WidgetItem(
                entityId, style = opened.style, name = opened.name, icon = opened.icon, tap = opened.tap, confirm = opened.confirm,
                tapAction = opened.tapAction, iconAction = opened.iconAction,
                stateContent = opened.stateContent, visibility = opened.visibility,
            ),
            defaultName = GroupPresenter.shownMember(name, WidgetItem(entityId), state).name
                ?: state?.friendlyName ?: entityId,
            entities = all ?: states.values,
            registry = registry,
            sameDevice = registry.sameDevice(entityId),
            isMissing = isMissing,
            onDismiss = { editingMember = null },
            inGroup = true,
            groupSwitch = if (WidgetItem.groupSwitchable(entityId)) opened.groupSwitch ?: WidgetItem.groupSwitchDefault(entityId) else null,
            // What its row can run instead: entities in the group's area first.
            actions = ActionChoices(listOf(searchable, registry, members.toList(), draft.areaId)) { q ->
                actionCandidates(searchable, groupArea(members, registry, draft.areaId), registry, q)
            },
            savesNow = onSaveMember != null && draft.hadMember(entityId),
            onSave = { edited, groupSwitch ->
                // Stored only when it differs from the default, so the default can still change.
                val s = MemberSettings(
                    edited.name, edited.icon, edited.tap,
                    groupSwitch = groupSwitch?.takeIf { it != WidgetItem.groupSwitchDefault(entityId) },
                    confirm = edited.confirm,
                    tapAction = edited.tapAction,
                    iconAction = edited.iconAction,
                    stateContent = edited.stateContent,
                    visibility = edited.visibility,
                    style = edited.style,
                )
                draft.editMember(entityId, opened, s)
                onSaveMember?.invoke(entityId)
                editingMember = null
            },
        )
    }
}

/** How many areas show before the rest are folded away. */
private const val AREAS_SHOWN = 6
