package io.github.kopecmi8.hasstiles.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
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
import io.github.kopecmi8.hasstiles.ha.HaRestClient
import io.github.kopecmi8.hasstiles.ha.LiveUpdateService
import io.github.kopecmi8.hasstiles.ha.RefreshWorker
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import io.github.kopecmi8.hasstiles.widget.HassTilesWidget
import kotlinx.coroutines.launch
import java.text.Normalizer

/** Opens when a widget is added (and on "Reconfigure"): pick entities, their order and look. */
class ConfigureActivity : ComponentActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appWidgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // If the user backs out, the launcher must not add the widget.
        setResult(Activity.RESULT_CANCELED, resultIntent())
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        enableEdgeToEdge()
        lifecycleScope.launch {
            val config = WidgetConfigStore.get(this@ConfigureActivity, appWidgetId)
            MdiIcons.ensureLoaded(this@ConfigureActivity)
            setContent {
                HassTilesTheme {
                    val serverFlow = remember { Settings.serverFlow(this@ConfigureActivity) }
                    val server by serverFlow.collectAsState(initial = null)
                    ConfigureScreen(server, config, onSave = ::save)
                }
            }
        }
    }

    private fun resultIntent() = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)

    private fun save(config: WidgetConfig) {
        lifecycleScope.launch {
            WidgetConfigStore.save(this@ConfigureActivity, appWidgetId, config)
            RefreshWorker.schedulePeriodic(this@ConfigureActivity)
            LiveUpdateService.start(this@ConfigureActivity)
            runCatching {
                val glanceId = GlanceAppWidgetManager(this@ConfigureActivity).getGlanceIdBy(appWidgetId)
                HassTilesWidget().update(this@ConfigureActivity, glanceId)
            }
            setResult(Activity.RESULT_OK, resultIntent())
            finish()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfigureScreen(server: ServerSettings?, initial: WidgetConfig, onSave: (WidgetConfig) -> Unit) {
    var editingServer by remember { mutableStateOf(false) }
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.configure_title)) }) }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                server == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                !server.isConfigured || editingServer -> ServerForm(
                    initialUrl = server.baseUrl,
                    onSaved = { editingServer = false },
                    modifier = Modifier.padding(16.dp),
                )
                else -> EntityEditor(server, initial, onSave, onChangeServer = { editingServer = true })
            }
        }
    }
}

@Composable
private fun EntityEditor(
    server: ServerSettings,
    initial: WidgetConfig,
    onSave: (WidgetConfig) -> Unit,
    onChangeServer: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var title by remember { mutableStateOf(initial.title.orEmpty()) }
    val items = remember { mutableStateListOf(*initial.items.toTypedArray()) }
    var all by remember { mutableStateOf<List<EntityState>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Int?>(null) }
    val states by StateRepository.states.collectAsState()
    val scope = rememberCoroutineScope()

    fun load() = scope.launch {
        loadError = null
        try {
            val list = HaRestClient(server).states().sortedBy { it.friendlyName.lowercase() }
            StateRepository.upsertAll(list)
            all = list
        } catch (e: Exception) {
            loadError = resources.getString(R.string.error_network, e.message ?: e.javaClass.simpleName)
        }
    }
    LaunchedEffect(server) { load() }

    val selectedIds = items.map { it.entityId }.toSet()
    val needle = query.fold()
    val candidates = all.orEmpty()
        .filter { it.entityId !in selectedIds }
        .filter { needle.isEmpty() || it.friendlyName.fold().contains(needle) || it.entityId.contains(needle) }
        .take(150)

    Column(Modifier.fillMaxSize()) {
        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
            item {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.configure_widget_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            }
            item { SectionHeader(stringResource(R.string.configure_selected)) }
            if (items.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.configure_selected_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            itemsIndexed(items, key = { _, it -> "sel_" + it.entityId }) { index, item ->
                val p = EntityPresenter.present(context, item, states[item.entityId])
                ListItem(
                    modifier = Modifier.clickable { editing = index },
                    leadingContent = { TileIcon(p) },
                    headlineContent = { Text(p.name, maxLines = 1) },
                    supportingContent = { Text(p.stateText, maxLines = 1) },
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
                            IconButton(enabled = index > 0, onClick = { items.add(index - 1, items.removeAt(index)) }) {
                                MdiIcon("chevron-up", stringResource(R.string.move_up))
                            }
                            IconButton(enabled = index < items.lastIndex, onClick = { items.add(index + 1, items.removeAt(index)) }) {
                                MdiIcon("chevron-down", stringResource(R.string.move_down))
                            }
                            IconButton(onClick = { items.removeAt(index) }) {
                                MdiIcon("close", stringResource(R.string.remove))
                            }
                        }
                    },
                )
            }
            item { SectionHeader(stringResource(R.string.configure_add)) }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.configure_search)) },
                    leadingIcon = { MdiIcon("magnify", null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            }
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
                else -> items(candidates, key = { "all_" + it.entityId }) { entity ->
                    val p = EntityPresenter.present(context, WidgetItem(entity.entityId), entity)
                    ListItem(
                        modifier = Modifier.clickable { items.add(WidgetItem(entity.entityId)) },
                        leadingContent = { TileIcon(p) },
                        headlineContent = { Text(p.name, maxLines = 1) },
                        supportingContent = { Text("${entity.entityId} · ${p.stateText}", maxLines = 1) },
                    )
                }
            }
        }
        HorizontalDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            TextButton(onClick = onChangeServer) { Text(stringResource(R.string.change_server)) }
            Button(onClick = { onSave(WidgetConfig(title.trim().ifBlank { null }, items.toList())) }) {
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
                onSave = { items[index] = it; editing = null },
            )
        }
    }
}

@Composable
private fun EditItemDialog(item: WidgetItem, defaultName: String, onDismiss: () -> Unit, onSave: (WidgetItem) -> Unit) {
    var name by remember { mutableStateOf(item.name.orEmpty()) }
    var icon by remember { mutableStateOf(item.icon.orEmpty()) }
    val iconValid = icon.isBlank() || MdiIcons.has(icon.trim())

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
                OutlinedTextField(
                    value = icon,
                    onValueChange = { icon = it },
                    label = { Text(stringResource(R.string.item_icon)) },
                    placeholder = { Text("mdi:sofa") },
                    leadingIcon = if (iconValid && icon.isNotBlank()) ({ MdiIcon(icon.trim(), null) }) else null,
                    isError = !iconValid,
                    supportingText = { Text(stringResource(if (iconValid) R.string.item_icon_help else R.string.item_icon_unknown)) },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = iconValid,
                onClick = {
                    onSave(item.copy(name = name.trim().ifBlank { null }, icon = icon.trim().ifBlank { null }))
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

/** Lowercase without diacritics, so "obyvak" finds "Obývák". */
private fun String.fold(): String =
    Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").trim()
