package io.github.kopecmi8.hasstiles.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.lifecycleScope
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.HaFailure
import io.github.kopecmi8.hasstiles.ha.HaRegistry
import io.github.kopecmi8.hasstiles.ha.HaRestClient
import io.github.kopecmi8.hasstiles.ha.LiveUpdateService
import io.github.kopecmi8.hasstiles.ha.RefreshWorker
import io.github.kopecmi8.hasstiles.ha.Registry
import io.github.kopecmi8.hasstiles.ha.RegistryInfo
import io.github.kopecmi8.hasstiles.ha.TokenRules
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import io.github.kopecmi8.hasstiles.widget.HassTilesWidget
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import io.github.kopecmi8.hasstiles.widget.presentItem
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Opens when a widget is added (and on "Reconfigure"): pick entities, their order and look. From a
 * room's sheet it opens straight in that room's editor, and goes back to the sheet when done.
 *
 * There is one editor: it lives in the app's task, and a room's pencil comes back to the one open
 * there (see [editRoomIntent]) instead of opening another with its own copy of the widget, which
 * would show, and could save, the widget as it was before the other one saved it.
 */
class ConfigureActivity : ComponentActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    // The room the editor was opened for alone, if so; kept with appWidgetId across recreation.
    private var editRoom: String? = null
    // The widget being edited, as saved when the editor started on it. Another widget starts over.
    private var opened by mutableStateOf<Opened?>(null)
    // A room's pencil, tapped while this editor was already open.
    private var roomRequest by mutableStateOf<RoomRequest?>(null)
    // Whether the editor has edits that starting over would lose.
    private var unsaved = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Recreated (rotated, or after the process was gone), it goes on with the widget and room it
        // last had, which a later pencil may have changed from those of the intent it started with.
        val restored = savedInstanceState?.getInt(KEY_WIDGET, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?.takeIf { it != AppWidgetManager.INVALID_APPWIDGET_ID }
        appWidgetId = restored ?: widgetId(intent)
        // If the user backs out, the launcher must not add the widget.
        setResult(Activity.RESULT_CANCELED, resultIntent())
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        enableEdgeToEdge()
        open(if (restored != null) savedInstanceState?.getString(KEY_ROOM) else intent?.getStringExtra(EXTRA_EDIT_ROOM))
        setContent {
            HassTilesTheme {
                val serverFlow = remember { Settings.serverFlow(this@ConfigureActivity) }
                val server by serverFlow.collectAsState(initial = null)
                opened?.let { widget ->
                    key(widget) {
                        ConfigureScreen(
                            server, widget.config, widget.room, roomRequest,
                            onSave = ::save, onSaveRoom = ::saveRoom, onCancelRoom = ::backToRoom,
                            onUnsaved = { unsaved = it },
                            onRoomRequestDone = ::roomRequestDone,
                        )
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_WIDGET, appWidgetId)
        outState.putString(KEY_ROOM, editRoom)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val id = widgetId(intent)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
        val room = intent.getStringExtra(EXTRA_EDIT_ROOM)
        val current = opened
        when {
            // Another widget, while this one's list has unsaved edits: an editor of its own, over
            // this one, so they aren't lost. Two widgets' editors never hold the same widget.
            id != appWidgetId && current != null && current.room == null && unsaved -> startSeparate(id, room)
            id != appWidgetId || current == null -> startOver(intent, id, room)
            // Opened for a room alone: another room's pencil opens that one instead, and the
            // widget's own "set up" its list.
            current.room != null -> if (room != current.room) startOver(intent, id, room)
            // Just brought back, as it was.
            room == null -> Unit
            // The editor with its list: the room's editor opens in it, unsaved edits and all.
            else -> roomRequest = RoomRequest(room)
        }
    }

    private fun startOver(intent: Intent, id: Int, room: String?) {
        appWidgetId = id
        setIntent(intent)
        open(room)
    }

    /** Another editor, over this one in the app's task, for [id]; with [room], that room's alone. */
    private fun startSeparate(id: Int, room: String?) {
        startActivity(
            Intent(this, ConfigureActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .apply { room?.let { putExtra(EXTRA_EDIT_ROOM, it) } }
        )
    }

    /**
     * A room's pencil has been dealt with. A room not on the list here (removed among the unsaved
     * edits) opens in an editor of its own, if it is still saved.
     */
    private fun roomRequestDone(missing: String?) {
        roomRequest = null
        missing ?: return
        val id = appWidgetId
        lifecycleScope.launch {
            if (WidgetConfigStore.get(this@ConfigureActivity, id).items.any { it.isRoom && it.entityId == missing }) {
                startSeparate(id, missing)
            }
        }
    }

    /** Starts the editor on the widget as saved; with [room], in that room's editor alone. */
    private fun open(room: String?) {
        editRoom = room
        unsaved = false
        roomRequest = null
        lifecycleScope.launch {
            val config = WidgetConfigStore.get(this@ConfigureActivity, appWidgetId)
            MdiIcons.ensureLoaded(this@ConfigureActivity)
            opened = Opened(config, room)
        }
    }

    private fun resultIntent() = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)

    /** Saves the edits from [base] to [edited]; anything saved meanwhile (by an editor the launcher opened, say) stays. */
    private fun save(base: WidgetConfig, edited: WidgetConfig) {
        lifecycleScope.launch {
            WidgetConfigStore.saveEdits(this@ConfigureActivity, appWidgetId, base, edited)
            saved()
            finish()
        }
    }

    /**
     * Saves just the edits to a room opened from its sheet, from [base] to [room], and goes back to
     * the sheet; the editor goes too if it was opened just for the room ([alone]).
     */
    private fun saveRoom(base: WidgetItem, room: WidgetItem, alone: Boolean) {
        lifecycleScope.launch {
            WidgetConfigStore.saveItemEdits(this@ConfigureActivity, appWidgetId, base, room)
            saved()
            backToRoom(room.entityId, alone)
        }
    }

    private suspend fun saved() {
        RefreshWorker.schedulePeriodic(this)
        LiveUpdateService.start(this)
        runCatching {
            val glanceId = GlanceAppWidgetManager(this).getGlanceIdBy(appWidgetId)
            HassTilesWidget().update(this, glanceId)
        }
        setResult(Activity.RESULT_OK, resultIntent())
    }

    /**
     * Back to the sheet of the room [roomId], as it is saved now, over the home screen: the app
     * goes behind it, with this editor if it stays ([alone] false).
     */
    private fun backToRoom(roomId: String, alone: Boolean) {
        lifecycleScope.launch {
            val room = WidgetConfigStore.get(this@ConfigureActivity, appWidgetId).items
                .firstOrNull { it.entityId == roomId }
            room?.let { startActivity(RoomControlActivity.intent(this@ConfigureActivity, it)) }
            moveTaskToBack(true)
            if (alone) finish()
        }
    }

    /** The widget the editor started on, as saved then, and the room it was opened for alone. */
    private class Opened(val config: WidgetConfig, val room: String?)

    companion object {
        private const val EXTRA_EDIT_ROOM = "edit_room"
        private const val KEY_WIDGET = "widget"
        private const val KEY_ROOM = "room"

        private fun widgetId(intent: Intent?) =
            intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                ?: AppWidgetManager.INVALID_APPWIDGET_ID

        /**
         * Opens the editor of the room [roomId] on the widget [appWidgetId]: in the editor already
         * open in the app, if there is one, or else in one of its own.
         */
        fun editRoomIntent(context: Context, appWidgetId: Int, roomId: String): Intent =
            Intent(context, ConfigureActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                .putExtra(EXTRA_EDIT_ROOM, roomId)
                .addFlags(REUSE_EDITOR)

        /** Into the app's task, to the editor open there (if any) instead of another one. */
        const val REUSE_EDITOR =
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
}

/** A room's pencil tapped while the editor was open; each tap is a request of its own. */
internal class RoomRequest(val roomId: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfigureScreen(
    server: ServerSettings?,
    config: WidgetConfig,
    editRoom: String?,
    roomRequest: RoomRequest?,
    onSave: (base: WidgetConfig, edited: WidgetConfig) -> Unit,
    onSaveRoom: (base: WidgetItem, edited: WidgetItem, alone: Boolean) -> Unit,
    onCancelRoom: (roomId: String, alone: Boolean) -> Unit,
    onUnsaved: (Boolean) -> Unit,
    onRoomRequestDone: (missing: String?) -> Unit,
) {
    var editingServer by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    Scaffold(
        // Opened for a room, the room's editor has its own title.
        topBar = { if (editRoom == null) TopAppBar(title = { Text(stringResource(R.string.configure_title)) }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                server == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                !server.isConfigured || editingServer -> ServerForm(
                    existing = server,
                    onSaved = { _, note ->
                        editingServer = false
                        // Notes like "home address not verified" matter here too, not only in the app.
                        note?.let { scope.launch { snackbar.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Long) } }
                    },
                    modifier = Modifier.padding(16.dp),
                )
                else -> EntityEditor(
                    server, config, editRoom, roomRequest, onSave, onSaveRoom, onCancelRoom, onUnsaved, onRoomRequestDone,
                    onChangeServer = { editingServer = true },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EntityEditor(
    server: ServerSettings,
    config: WidgetConfig,
    editRoom: String?,
    roomRequest: RoomRequest?,
    onSave: (base: WidgetConfig, edited: WidgetConfig) -> Unit,
    onSaveRoom: (base: WidgetItem, edited: WidgetItem, alone: Boolean) -> Unit,
    onCancelRoom: (roomId: String, alone: Boolean) -> Unit,
    onUnsaved: (Boolean) -> Unit,
    onRoomRequestDone: (missing: String?) -> Unit,
    onChangeServer: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    // The widget as saved when the edits here started; Save applies just the edits from it.
    val base = config
    var title by remember { mutableStateOf(base.title.orEmpty()) }
    val items = remember { mutableStateListOf(*base.items.toTypedArray()) }
    fun edited() = WidgetConfig(title.trim().ifBlank { null }, items.toList())
    var all by remember { mutableStateOf<List<EntityState>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var registry by remember { mutableStateOf(Registry(emptyMap())) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Int?>(null) }
    // The room being edited: its index in items, or NEW_ROOM.
    // Opened from a room's sheet: that room's editor alone, which saves just that room when done.
    val roomOnly = remember { base.items.indexOfFirst { it.isRoom && it.entityId == editRoom }.takeIf { it >= 0 } }
    var editingRoom by remember { mutableStateOf(roomOnly) }
    // Whether the room's editor open now came from the room's sheet: it saves just that room, and
    // goes back to the sheet.
    var fromSheet by remember { mutableStateOf(roomOnly != null) }
    val states by StateRepository.states.collectAsState()
    val scope = rememberCoroutineScope()

    // A room's pencil, tapped while this editor was open: that room's editor opens here, over
    // whatever was open, and the edits made here stay.
    LaunchedEffect(roomRequest) {
        val id = roomRequest?.roomId ?: return@LaunchedEffect
        val index = items.indexOfFirst { it.isRoom && it.entityId == id }
        if (index >= 0) {
            editing = null
            editingRoom = index
            fromSheet = true
        }
        // Once: not again when this comes back (from the server form, say).
        onRoomRequestDone(id.takeIf { index < 0 })
    }
    // Whether starting over would lose anything: edits to the list, or a dialog or room's editor open.
    LaunchedEffect(Unit) {
        snapshotFlow { edited() != base || editing != null || editingRoom != null }.collect(onUnsaved)
    }

    fun load() = scope.launch {
        loadError = null
        try {
            val list = HaRestClient(server).states().sortedBy { it.friendlyName.lowercase() }
            StateRepository.upsertAll(list)
            all = list
            // Optional: without it, entities are just ordered by domain.
            HaRegistry.load(server)?.let { registry = it }
        } catch (e: Exception) {
            loadError = when (TokenRules.of(e)) {
                HaFailure.TOKEN_REJECTED -> resources.getString(R.string.error_token_rejected_saved)
                else -> resources.getString(R.string.error_network, e.message ?: e.javaClass.simpleName)
            }
        }
    }
    LaunchedEffect(server) { load() }

    val selectedIds = items.map { it.entityId }.toSet()
    // Folded names are computed once per load, not on every keystroke.
    val searchable = remember(all) { all.orEmpty().map(::SearchEntry) }
    // Entities already on the widget stay in the results, marked, so a search never seems to miss them.
    val candidates = remember(searchable, query, registry) { rankCandidates(searchable, query, registry) }
    // While searching, the list shows only the results.
    val searching = query.isNotBlank()
    val listState = rememberLazyListState()
    val haptics = LocalHapticFeedback.current
    // Indices here count every row of the list (title, headers, ...); go by keys instead.
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromIndex = items.indexOfFirst { "sel_" + it.entityId == from.key }
        val toIndex = items.indexOfFirst { "sel_" + it.entityId == to.key }
        if (fromIndex >= 0 && toIndex >= 0) {
            items.add(toIndex, items.removeAt(fromIndex))
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    // The list keeps the item that was on top in place when the results change, which leaves new,
    // better matches scrolled out of view above it; start at the top on every change instead.
    LaunchedEffect(query) { listState.scrollToItem(0) }

    editingRoom?.let { index ->
        // Another room's editor starts afresh, never with the last one's fields.
        key(index) {
            RoomEditor(
                initial = items.getOrNull(index)?.takeIf { it.isRoom },
                all = all,
                registry = registry,
                onCancel = {
                    val opened = items.getOrNull(index)
                    if (fromSheet && opened != null) {
                        if (roomOnly == null) {
                            editingRoom = null
                            fromSheet = false
                        }
                        onCancelRoom(opened.entityId, roomOnly != null)
                    } else {
                        editingRoom = null
                    }
                },
                onSave = { room ->
                    val opened = items.getOrNull(index)
                    if (fromSheet && opened != null) {
                        // Just the edits to this room, into the widget as saved; never the rest.
                        onSaveRoom(opened, room, roomOnly != null)
                        if (roomOnly == null) {
                            items[index] = room
                            editingRoom = null
                            fromSheet = false
                        }
                    } else {
                        if (index == NEW_ROOM || index !in items.indices) items.add(room) else items[index] = room
                        editingRoom = null
                    }
                },
            )
        }
        return
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        // Fixed above the list: it never moves while you type, so it keeps the focus, and the
        // results below it always fit above the keyboard.
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.configure_search)) },
            leadingIcon = { MdiIcon("magnify", null) },
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton(onClick = { query = "" }) { MdiIcon("close", stringResource(R.string.cancel)) } }
            } else {
                null
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyColumn(state = listState, modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (!searching) item(key = "title") {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.configure_widget_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            }
            if (!searching) item(key = "selected_header") { SectionHeader(stringResource(R.string.configure_selected)) }
            if (!searching && items.isEmpty()) {
                item(key = "selected_empty") {
                    Text(
                        stringResource(R.string.configure_selected_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            if (!searching) itemsIndexed(items, key = { _, it -> "sel_" + it.entityId }) { index, item ->
                ReorderableItem(reorderState, key = "sel_" + item.entityId) { isDragging ->
                    val p = presentItem(context, item, states)
                    val elevation by animateDpAsState(if (isDragging) 6.dp else 0.dp, label = "drag")
                    val moveUp = stringResource(R.string.move_up)
                    val moveDown = stringResource(R.string.move_down)
                    Surface(shadowElevation = elevation, tonalElevation = elevation) {
                        ListItem(
                            modifier = Modifier
                                .clickable { if (item.isRoom) editingRoom = index else editing = index }
                                // Hold a row to drag it; the handle on the left drags at once.
                                .longPressDraggableHandle(onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) })
                                // Without dragging (e.g. with TalkBack): move up / down from the actions menu.
                                .semantics {
                                    customActions = listOfNotNull(
                                        if (index > 0) CustomAccessibilityAction(moveUp) {
                                            items.add(index - 1, items.removeAt(index)); true
                                        } else null,
                                        if (index < items.lastIndex) CustomAccessibilityAction(moveDown) {
                                            items.add(index + 1, items.removeAt(index)); true
                                        } else null,
                                    )
                                },
                            leadingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    // Drag handle first, where lists like Tasks and Keep put it.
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
                            supportingContent = if (p.stateText.isEmpty()) null else ({ Text(p.stateText, maxLines = 1) }),
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    FilterChip(
                                        selected = item.style == ItemStyle.CHIP,
                                        onClick = {
                                            items[index] = item.copy(
                                                style = if (item.style == ItemStyle.CHIP) ItemStyle.TILE else ItemStyle.CHIP
                                            )
                                        },
                                        label = { Text(stringResource(R.string.configure_chip)) },
                                    )
                                    IconButton(onClick = { items.removeAt(index) }) {
                                        MdiIcon("close", stringResource(R.string.remove))
                                    }
                                }
                            },
                        )
                    }
                }
            }
            if (!searching) item(key = "add_room") {
                ListItem(
                    modifier = Modifier.clickable { editingRoom = NEW_ROOM },
                    leadingContent = { MdiIcon("plus", null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.room_add), color = MaterialTheme.colorScheme.primary) },
                    supportingContent = { Text(stringResource(R.string.room_add_help)) },
                )
            }
            if (!searching) item(key = "add_header") { SectionHeader(stringResource(R.string.configure_add)) }
            when {
                loadError != null -> item {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(loadError.orEmpty(), color = MaterialTheme.colorScheme.error)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { load() }) { Text(stringResource(R.string.retry)) }
                            TextButton(onClick = onChangeServer) { Text(stringResource(R.string.change_server)) }
                        }
                    }
                }
                all == null -> item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                candidates.isEmpty() -> item(key = "no_results") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MdiIcon("magnify-close", null, size = 40.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            stringResource(R.string.configure_no_results, query.trim()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> items(candidates, key = { "all_" + it.entityId }) { entity ->
                    val p = EntityPresenter.present(context, WidgetItem(entity.entityId), entity)
                    val added = entity.entityId in selectedIds
                    ListItem(
                        // Tap adds; tapping one that is already on the widget takes it off again.
                        // A search has done its job then: clear it and put the keyboard away, so
                        // the widget's list, with the change, is back in view.
                        modifier = Modifier.clickable {
                            if (added) items.removeAll { it.entityId == entity.entityId } else items.add(WidgetItem(entity.entityId))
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
                            { MdiIcon("check-circle", stringResource(R.string.configure_selected), tint = MaterialTheme.colorScheme.primary) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
        // The keyboard leaves little room; Save comes back as soon as it closes.
        if (!WindowInsets.isImeVisible) HorizontalDivider()
        if (!WindowInsets.isImeVisible) Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            TextButton(onClick = onChangeServer) { Text(stringResource(R.string.change_server)) }
            Button(onClick = { onSave(base, edited()) }) {
                Text(stringResource(R.string.save))
            }
        }
    }

    editing?.let { index ->
        items.getOrNull(index)?.let { item ->
            EditItemDialog(
                item = item,
                defaultName = states[item.entityId]?.friendlyName ?: item.entityId,
                onDismiss = { editing = null },
                onSave = { saved, _ -> items[index] = saved; editing = null },
            )
        }
    }
}

@Composable
internal fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

private const val NEW_ROOM = -1

/**
 * The entities matching [query], best first: things to control before sensors before config,
 * diagnostic and hidden ones; then how well they match; then by name.
 */
internal fun rankCandidates(searchable: List<SearchEntry>, query: String, registry: Registry, limit: Int = 150): List<EntityState> {
    val tokens = searchTokens(query)
    return searchable
        .mapNotNull { entry -> matchRank(entry, tokens)?.let { entry.entity to it } }
        .sortedWith(
            compareBy(
                { (entity, _) -> entityTier(entity, registry.entities[entity.entityId]) },
                { (_, rank) -> rank },
                { (entity, _) -> entity.friendlyName.lowercase() },
            )
        )
        .map { it.first }
        .take(limit)
}

/** Domains you act on from a widget; offered first. */
private val ACTIONABLE_DOMAINS = setOf(
    "light", "switch", "fan", "cover", "lock", "climate", "media_player", "scene", "script",
    "automation", "input_boolean", "button", "input_button", "vacuum", "humidifier", "valve",
    "siren", "alarm_control_panel", "water_heater", "lawn_mower",
)

/** 0: things to control, 1: everything else (mostly sensors), 2: config, diagnostic or hidden. */
internal fun entityTier(entity: EntityState, info: RegistryInfo?): Int = when {
    info?.secondary == true -> 2
    entity.domain in ACTIONABLE_DOMAINS -> 0
    else -> 1
}
