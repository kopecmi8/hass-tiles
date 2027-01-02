package io.github.kopecmi8.hasstiles.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.TileContent
import io.github.kopecmi8.hasstiles.data.Transparency
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.Area
import io.github.kopecmi8.hasstiles.ha.ConnectionPlace
import io.github.kopecmi8.hasstiles.ha.HaEndpoint
import io.github.kopecmi8.hasstiles.ha.HaException
import io.github.kopecmi8.hasstiles.ha.HaFailure
import io.github.kopecmi8.hasstiles.ha.HaRegistry
import io.github.kopecmi8.hasstiles.ha.HaRestClient
import io.github.kopecmi8.hasstiles.ha.LiveUpdateService
import io.github.kopecmi8.hasstiles.ha.RefreshWorker
import io.github.kopecmi8.hasstiles.ha.Registry
import io.github.kopecmi8.hasstiles.ha.RegistryInfo
import io.github.kopecmi8.hasstiles.ha.TokenRules
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import io.github.kopecmi8.hasstiles.widget.NoLongerNewWorker
import io.github.kopecmi8.hasstiles.widget.WidgetDrawer
import io.github.kopecmi8.hasstiles.widget.presentItem
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Opens when a widget is added (and on "Reconfigure"): pick entities, their order and look. From a
 * group's sheet it opens straight in that group's editor, and goes back to the sheet when done.
 *
 * What is being edited lives in [ConfigureViewModel], which follows the widget as saved: an editor
 * left open while the widget was saved elsewhere shows that, with its own edits on top.
 */
class ConfigureActivity : ComponentActivity() {

    private val model: ConfigureViewModel by viewModels()
    private val appWidgetId get() = model.appWidgetId

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // If the user backs out, the launcher must not add the widget.
        setResult(Activity.RESULT_CANCELED, resultIntent())
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        enableEdgeToEdge()
        setContent {
            HassTilesTheme {
                val serverFlow = remember { Settings.serverFlow(this@ConfigureActivity) }
                val server by serverFlow.collectAsState(initial = null)
                model.editor?.let { editor ->
                    ConfigureScreen(
                        server, editor, model.backup,
                        onSave = ::save, onSaveGroup = ::saveGroup, onSaveGroupToList = ::saveGroupToList, onCancelGroup = ::backToGroup,
                        onSaveItem = ::saveItemToList, onSaveMember = ::saveMember, onDiscard = ::finish,
                        onAreasLoaded = model::updateAreas,
                        onDemoStarted = model::demoStarted, onDemoEnded = model::demoEnded,
                    )
                }
            }
        }
    }

    private fun resultIntent() = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)

    /** Saves the edits made here; what was saved elsewhere meanwhile (a group edited from its sheet, say) stays. */
    private fun save() {
        lifecycleScope.launch {
            model.save()
            saved()
            finish()
        }
    }

    /** Saves just the edits to the group opened from its sheet, and goes back to the sheet. */
    private fun saveGroup() {
        lifecycleScope.launch {
            model.saveGroup()
            saved()
            backToGroup()
        }
    }

    /** Saves just the edits to a group opened from the widget's list, and goes back to the list. */
    private fun saveGroupToList() {
        saveThrough { if (model.saveGroupToList()) saved() }
    }

    /** Saves just the edits from an entity's dialog, if the entity is on the widget already. */
    internal fun saveItemToList(before: WidgetItem, after: WidgetItem) {
        saveThrough { if (model.saveItemToList(before, after)) saved() }
    }

    /** Saves just the edits to a member of the group open now, if it is in the group on the widget already. */
    internal fun saveMember(entityId: String) {
        saveThrough { if (model.saveMember(entityId)) saved() }
    }

    /** Runs [save] to its end, also when the user leaves or rotates the screen, which stays open, meanwhile. */
    private fun saveThrough(save: suspend () -> Unit) {
        lifecycleScope.launch { withContext(NonCancellable) { save() } }
    }

    private suspend fun saved() {
        RefreshWorker.schedulePeriodic(this)
        NoLongerNewWorker.schedule(this, appWidgetId)
        LiveUpdateService.start(this)
        WidgetDrawer.drawSoon(this, appWidgetId)
        setResult(Activity.RESULT_OK, resultIntent())
    }

    /** Back to the sheet of the group that was opened for editing, as it is saved now. */
    private fun backToGroup() {
        lifecycleScope.launch {
            val group = WidgetConfigStore.get(this@ConfigureActivity, appWidgetId).items
                .firstOrNull { it.entityId == model.editGroup }
            group?.let { startActivity(GroupControlActivity.intent(this@ConfigureActivity, it)) }
            finish()
        }
    }

    companion object {
        internal const val EXTRA_EDIT_GROUP = "edit_room"

        /** Opens straight in the editor of the group [groupId] on the widget [appWidgetId]. */
        fun editGroupIntent(context: Context, appWidgetId: Int, groupId: String): Intent =
            Intent(context, ConfigureActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                .putExtra(EXTRA_EDIT_GROUP, groupId)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfigureScreen(
    server: ServerSettings?,
    editor: EditorDraft,
    backup: BackupLoader,
    onSave: () -> Unit,
    onSaveGroup: () -> Unit,
    onSaveGroupToList: () -> Unit,
    onCancelGroup: () -> Unit,
    onSaveItem: (WidgetItem, WidgetItem) -> Unit,
    onSaveMember: (String) -> Unit,
    onDiscard: () -> Unit,
    onAreasLoaded: (List<Area>) -> Unit,
    onDemoStarted: () -> Unit,
    onDemoEnded: () -> Unit,
) {
    // Saved, so an answer from the login page finds the form that asked for it.
    var editingServer by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // A warning about the home address, which a snackbar would let slip by.
    var serverWarning by rememberSaveable { mutableStateOf<String?>(null) }
    // Saved, so the question stays when the screen is rotated.
    var leaving by rememberSaveable { mutableStateOf(false) }
    // Leaving the list with edits not saved asks first; a group's editor has its own way back.
    BackHandler(enabled = editor.group == null && editor.hasEdits) { leaving = true }
    // From the server's form, opened from the list, back to the list.
    BackHandler(enabled = editingServer) { editingServer = false }
    if (leaving) {
        LeaveDialog(
            onDiscard = { leaving = false; onDiscard() },
            onStay = { leaving = false },
        )
    }
    serverWarning?.let { warning ->
        AlertDialog(
            onDismissRequest = { serverWarning = null },
            icon = { MdiIcon("alert", null, tint = MaterialTheme.colorScheme.error) },
            text = { Text(warning) },
            confirmButton = { TextButton(onClick = { serverWarning = null }) { Text(stringResource(android.R.string.ok)) } },
        )
    }
    val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    Scaffold(
        // A group's editor has its own title and arrow, also when opened from the list.
        topBar = {
            if (editor.group == null) TopAppBar(
                title = { Text(stringResource(R.string.configure_title)) },
                // Does what the back gesture does.
                navigationIcon = {
                    IconButton(onClick = { back?.onBackPressed() }) { MdiIcon("arrow-left", stringResource(R.string.back)) }
                },
                // With the widget's settings, not with the server's form.
                actions = { if (server?.isConfigured == true && !editingServer) LoadBackupButton(backup, editor::load) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        // Consumed: what is inside then only adds what the keyboard takes above the navigation bar.
        Box(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            when {
                server == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                !server.isConfigured || editingServer -> ServerForm(
                    existing = server,
                    onSaved = { saved, note ->
                        editingServer = false
                        if (saved.isDemo) onDemoStarted() else if (server.isDemo) onDemoEnded()
                        // Notes like "home address not verified" matter here too, not only in the app.
                        if (saved.homeUnconfirmed || saved.homeIsUnverifiedHttp) {
                            serverWarning = note
                        } else {
                            note?.let { scope.launch { snackbar.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Long) } }
                        }
                    },
                    modifier = Modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
                )
                else -> EntityEditor(
                    server, editor, onSave, onSaveGroup, onSaveGroupToList, onCancelGroup, onSaveItem, onSaveMember, onAreasLoaded,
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
    editor: EditorDraft,
    onSave: () -> Unit,
    onSaveGroup: () -> Unit,
    onSaveGroupToList: () -> Unit,
    onCancelGroup: () -> Unit,
    onSaveItem: (WidgetItem, WidgetItem) -> Unit,
    onSaveMember: (String) -> Unit,
    onAreasLoaded: (List<Area>) -> Unit,
    onChangeServer: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    // What is being edited lives in the editor's draft, which follows the widget as saved elsewhere.
    var title by editor::title
    val items = editor.items
    var all by remember { mutableStateOf<List<EntityState>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var registry by remember { mutableStateOf(Registry(emptyMap())) }
    var query by remember { mutableStateOf("") }
    // The entity whose dialog is open.
    // Saved, so an item's dialog stays open when the screen is rotated.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val states by StateRepository.states.collectAsState()
    // Home or away as the widget has it, for the conditions that ask.
    val home by ConnectionPlace.home.collectAsState()
    // Not by the list loaded here alone: while Home Assistant starts, it lacks entities that come later.
    val missing by StateRepository.missing.collectAsState()
    val isMissing: (String) -> Boolean = { it in missing }
    val scope = rememberCoroutineScope()

    fun load() = scope.launch {
        loadError = null
        try {
            val loaded = HaRestClient(server).states()
            val list = loaded.all.sortedBy { it.friendlyName.lowercase() }
            loaded.store(onWidgets = WidgetConfigStore.allEntityIds(context))
            all = list
            // Also for thermostats not on a widget yet, which the refreshes don't ask for.
            if (list.any { it.domain == "climate" }) launch {
                HaRestClient(server).loadTemperatureUnit()
                all = list.map { if (it.domain == "climate") StateRepository.states.value[it.entityId] ?: it else it }
            }
            // Optional: without it, entities are just ordered by domain.
            HaRegistry.load(server)?.let { loaded ->
                registry = loaded
                onAreasLoaded(loaded.areas)
            }
        } catch (e: Exception) {
            loadError = when (TokenRules.of(e)) {
                HaFailure.TOKEN_REJECTED -> resources.getString(R.string.error_token_rejected_saved)
                else -> when (e) {
                    is HaException.Redirected -> resources.getString(R.string.error_redirected, e.from, e.to)
                    is HaEndpoint.OnlyAtHome -> resources.getString(R.string.error_only_at_home)
                    else -> resources.getString(R.string.error_network, e.message ?: e.javaClass.simpleName)
                }
            }
        }
    }
    LaunchedEffect(server) { load() }

    val selectedIds = items.map { it.entityId }.toSet()
    // Kept when the search closes, for the next one: to add more of a room's or a kind.
    var picked by rememberSaveable(stateSaver = EntityFilter.Saver) { mutableStateOf(EntityFilter()) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    // Only once there is something to filter: until then the list, and its filters, would be hidden for nothing.
    val filter = if (all == null || !filtering) EntityFilter() else picked.knownIn(registry)
    // Folded names are computed once per load, not on every keystroke.
    val searchable = remember(all, registry) { searchEntries(all.orEmpty(), registry) }
    // Entities already on the widget stay in the results, marked, so a search never seems to miss them.
    val candidates = remember(searchable, query, registry, filter) { rankCandidates(searchable, query, registry, filter) }
    // While searching or filtering, the list shows only the results.
    val narrowed = query.isNotBlank() || filter.isActive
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

    /** Ends the search: the list shows everything again, and the filter waits for the next one. */
    fun closeSearch() {
        focusManager.clearFocus()
        keyboard?.hide()
        query = ""
        filtering = false
    }
    // The list keeps the item that was on top in place when the results change, which leaves new,
    // better matches scrolled out of view above it; start at the top on every change instead.
    LaunchedEffect(query, filter) { listState.scrollToItem(0) }

    editor.group?.let { group ->
        // A group's Save saves just that group, at once: opened from its sheet, it goes back to the
        // sheet; from the list, back to the list. A new group joins the list,
        // which adds it to the widget when saved.
        key(group) {
            GroupEditor(
                draft = group,
                savesNow = editor.groupAlone || group.base?.let { editor.isSaved(it.entityId) } == true,
                // A new group's members are saved with it.
                onSaveMember = onSaveMember.takeIf { group.base?.let { editor.isSaved(it.entityId) } == true },
                all = all,
                registry = registry,
                isMissing = isMissing,
                onCancel = { if (editor.groupAlone) onCancelGroup() else editor.closeGroup(keep = false) },
                onSave = {
                    if (editor.groupAlone) onSaveGroup() else onSaveGroupToList()
                },
            )
        }
        return
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        // Fixed above the list: it never moves while you type, so it keeps the focus, and the
        // results below it always fit above the keyboard.
        EntitySearchBar(
            stringResource(R.string.configure_search), query, { query = it }, filter, { picked = it; filtering = true },
            onOpen = { filtering = true }, onClose = ::closeSearch, all, registry,
        )
        EntityList(listState, Modifier.weight(1f)) {
            if (!narrowed) item(key = "title") {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.configure_widget_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            }
            // Only with a name to show or not.
            if (!narrowed && title.isNotBlank()) item(key = "title_shown") {
                ListItem(
                    modifier = Modifier.toggleable(
                        value = !editor.titleHidden, role = Role.Switch, onValueChange = { editor.titleHidden = !it },
                    ),
                    leadingContent = { MdiIcon("format-title", null) },
                    headlineContent = { Text(stringResource(R.string.configure_title_shown)) },
                    trailingContent = { Switch(checked = !editor.titleHidden, onCheckedChange = null) },
                )
            }
            if (!narrowed) item(key = "tile_content") { TileContentRow(editor.tileContent) { editor.tileContent = it } }
            if (!narrowed) item(key = "transparent_background") {
                TransparencyRow(editor.transparency, editor.tileContent.hasTiles) { editor.transparency = it }
            }
            if (!narrowed) item(key = "selected_header") { SectionHeader(stringResource(R.string.configure_selected)) }
            if (!narrowed && items.isEmpty()) {
                item(key = "selected_empty") {
                    Text(
                        stringResource(R.string.configure_selected_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            if (!narrowed) itemsIndexed(items, key = { _, it -> "sel_" + it.entityId }) { index, item ->
                ReorderableItem(reorderState, key = "sel_" + item.entityId) { isDragging ->
                    val p = presentItem(context, item, states, home, isMissing(item.stateEntityId))
                    val elevation by animateDpAsState(if (isDragging) 6.dp else 0.dp, label = "drag")
                    val moveUp = stringResource(R.string.move_up)
                    val moveDown = stringResource(R.string.move_down)
                    Surface(shadowElevation = elevation, tonalElevation = elevation) {
                        ListItem(
                            modifier = Modifier
                                .clickable { if (item.isGroup) editor.openGroup(item.entityId) else editing = item.entityId }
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
                            supportingContent = run {
                                // An eye when it shows only sometimes, crossed out while hidden; its dialog says when.
                                val visibility = item.visibility.mark(states, home, isMissing)
                                // An alert when something else it uses is missing: a member, what a tap runs.
                                val usesMissing = item.copy(visibility = emptyList()).entityIds.any { it != item.entityId && isMissing(it) }
                                if (p.stateText.isEmpty() && visibility == null && !usesMissing) null
                                else ({
                                    StateAndVisibility(
                                        p.stateText, visibility, isMissing(item.entityId), usesMissing,
                                    )
                                })
                            },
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
            if (!narrowed) item(key = "add_group") {
                ListItem(
                    modifier = Modifier.clickable { editor.openGroup(null) },
                    leadingContent = { MdiIcon("plus", null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.group_add), color = MaterialTheme.colorScheme.primary) },
                    supportingContent = { Text(stringResource(R.string.group_add_help)) },
                )
            }
            if (!narrowed) item(key = "add_header") { SectionHeader(stringResource(R.string.configure_add)) }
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
                            noResults(query, filter),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (filter.isActive) TextButton(onClick = { picked = EntityFilter() }) { Text(stringResource(R.string.filter_clear)) }
                    }
                }
                else -> items(candidates, key = { "all_" + it.entityId }) { entity ->
                    val p = EntityPresenter.present(context, WidgetItem(entity.entityId), entity)
                    val added = entity.entityId in selectedIds
                    ListItem(
                        // Tap adds; tapping one that is already on the widget takes it off again.
                        // A search or a filter has done its job then: it closes, so
                        // the widget's list, with the change, is back in view.
                        modifier = Modifier.clickable {
                            if (added) items.removeAll { it.entityId == entity.entityId } else items.add(WidgetItem(entity.entityId))
                            if (narrowed) closeSearch()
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
            Button(onClick = onSave) {
                Text(stringResource(R.string.save))
            }
        }
    }

    editing?.let { id ->
        items.firstOrNull { it.entityId == id }?.let { item ->
            // The item as the dialog got it: its edits go on top of the item as it is when it closes.
            val opened = remember(id) { item }
            EditItemDialog(
                item = opened,
                defaultName = states[item.entityId]?.friendlyName ?: item.entityId,
                entities = all ?: states.values,
                registry = registry,
                sameDevice = registry.sameDevice(item.entityId),
                isMissing = isMissing,
                onDismiss = { editing = null },
                // What its tap can run instead: entities in its own area first.
                actions = ActionChoices(listOf(searchable, registry)) { q ->
                    actionCandidates(searchable, registry.entities[item.entityId]?.areaId, registry, q)
                },
                savesNow = editor.isSaved(item.entityId),
                onSave = { edited, _, _ -> onSaveItem(opened, edited); editing = null },
            )
        }
    }
}

/** Asks whether to discard unsaved edits before leaving the list or a group's editor. */
@Composable
internal fun LeaveDialog(onDiscard: () -> Unit, onStay: () -> Unit) {
    AlertDialog(
        onDismissRequest = onStay,
        title = { Text(stringResource(R.string.leave_title)) },
        text = { Text(stringResource(R.string.leave_text)) },
        confirmButton = { TextButton(onClick = onDiscard) { Text(stringResource(R.string.leave_discard)) } },
        dismissButton = { TextButton(onClick = onStay) { Text(stringResource(R.string.leave_stay)) } },
    )
}

/** How much the widget's tiles show. */
@Composable
private fun TileContentRow(content: TileContent, onContent: (TileContent) -> Unit) = ChoiceRow(
    "view-grid-outline", R.string.tile_content, stringResource(R.string.tile_content_help), TileContent.entries, ::tileContentLabel, content, onContent,
    Modifier.padding(top = 8.dp),
)

/** What of the widget the wallpaper shows through. See-through tiles are offered only when it [hasTiles]. */
@Composable
private fun TransparencyRow(transparency: Transparency, hasTiles: Boolean, onTransparency: (Transparency) -> Unit) = ChoiceRow(
    "image-outline", R.string.transparent_background,
    stringResource(R.string.transparent_background_help) + if (hasTiles) " " + stringResource(R.string.transparent_tiles_help) else "",
    if (hasTiles) Transparency.entries else Transparency.entries - Transparency.TILES, ::transparencyLabel,
    if (transparency == Transparency.TILES && !hasTiles) Transparency.WIDGET else transparency, onTransparency,
)

/** A setting of the widget with a few choices: a row with the [chosen] one, which opens a dialog to change it. */
@Composable
private fun <T> ChoiceRow(
    icon: String, @StringRes title: Int, help: String, choices: List<T>, label: (T) -> Int, chosen: T, onChoice: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Saved, so the dialog stays when the screen is rotated.
    var picking by rememberSaveable { mutableStateOf(false) }
    ListItem(
        modifier = modifier.clickable { picking = true },
        leadingContent = { MdiIcon(icon, null) },
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(label(chosen))) },
    )
    if (picking) AlertDialog(
        onDismissRequest = { picking = false },
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Column(Modifier.selectableGroup()) {
                    choices.forEach { choice ->
                        RadioRow(stringResource(label(choice)), selected = choice == chosen) {
                            onChoice(choice)
                            picking = false
                        }
                    }
                }
                Text(
                    help,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun transparencyLabel(transparency: Transparency): Int = when (transparency) {
    Transparency.NONE -> R.string.transparent_none
    Transparency.WIDGET -> R.string.transparent_widget
    Transparency.TILES -> R.string.transparent_tiles
}

private fun tileContentLabel(content: TileContent): Int = when (content) {
    TileContent.AUTO -> R.string.tile_content_auto
    TileContent.STATE -> R.string.tile_content_state
    TileContent.NAME -> R.string.tile_content_name
    TileContent.APP -> R.string.tile_content_app
    TileContent.ICON -> R.string.tile_content_icon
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

/**
 * The entities matching [query] and [filter], best first: things to control before sensors before config,
 * diagnostic and hidden ones, though those only in a searched area or of a searched type come after
 * all named so; then how well they match; then by name. All of them: the lists
 * showing them are lazy, and a cut would hide entities without a word.
 */
internal fun rankCandidates(
    searchable: List<SearchEntry>,
    query: String,
    registry: Registry,
    filter: EntityFilter = EntityFilter(),
): List<EntityState> {
    val tokens = searchTokens(query)
    return searchable
        .filter { filter.matches(it.entity, registry) }
        .mapNotNull { entry -> matchRank(entry, tokens)?.let { entry.entity to it } }
        .sortedWith(
            compareBy(
                // Config, diagnostic and hidden ones are last even when named so.
                { (entity, _) -> registry.entities[entity.entityId]?.secondary == true },
                { (_, rank) -> byAreaOrType(rank) },
                { (entity, _) -> entityTier(entity, registry.entities[entity.entityId]) },
                { (_, rank) -> rank },
                { (entity, _) -> entity.friendlyName.lowercase() },
            )
        )
        .map { it.first }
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
