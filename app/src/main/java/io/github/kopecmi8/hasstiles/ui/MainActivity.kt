package io.github.kopecmi8.hasstiles.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.ha.HaEndpoint
import io.github.kopecmi8.hasstiles.ha.LiveStatus
import io.github.kopecmi8.hasstiles.ha.LiveStatusHolder
import io.github.kopecmi8.hasstiles.ha.LiveUpdateService
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import io.github.kopecmi8.hasstiles.widget.HassTilesWidgetReceiver
import kotlinx.coroutines.launch

/** The app itself is only settings: server, live updates and a shortcut to add a widget. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MdiIcons.ensureLoaded(this)
        setContent { HassTilesTheme { SettingsScreen() } }
    }

    override fun onResume() {
        super.onResume()
        // Opening the app is a good moment to make sure live updates are running.
        if (WidgetConfigStore.placedWidgetIds(this).isNotEmpty()) LiveUpdateService.start(this)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val server by remember { Settings.serverFlow(context) }.collectAsState(initial = null)
    val live by remember { Settings.liveUpdatesFlow(context) }.collectAsState(initial = true)
    val status by LiveStatusHolder.status.collectAsState()
    val widgets by remember { WidgetConfigStore.placedConfigsFlow(context) }.collectAsState(initial = emptyList())
    val states by StateRepository.states.collectAsState()
    var editingServer by remember { mutableStateOf(false) }
    var serverNote by remember { mutableStateOf<String?>(null) }
    val endpoint by HaEndpoint.active.collectAsState()

    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) }) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val current = server
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.settings_server), style = MaterialTheme.typography.titleMedium)
                    if (current == null) {
                        // Still loading settings.
                    } else if (!current.isConfigured || editingServer) {
                        ServerForm(existing = current, onSaved = { _, note ->
                            editingServer = false
                            serverNote = note
                            LiveUpdateService.start(context)
                        })
                    } else {
                        val homeLine = when {
                            current.homeUuid.isNotBlank() -> stringResource(R.string.server_home_verified, current.effectiveHomeUrl)
                            current.homeUrl.isNotBlank() -> stringResource(R.string.server_home_label, current.homeUrl)
                            else -> stringResource(R.string.server_home_missing)
                        }
                        Text(homeLine, style = MaterialTheme.typography.bodyMedium)
                        if (current.homeIsUnverifiedHttp) {
                            Text(
                                stringResource(R.string.server_home_unverified_label),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (current.remoteUrl.isNotBlank()) {
                            Text(stringResource(R.string.server_remote_label, current.remoteUrl), style = MaterialTheme.typography.bodyMedium)
                        }
                        serverNote?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(onClick = { editingServer = true }) { Text(stringResource(R.string.change_server)) }
                    }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_live), style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(R.string.settings_live_help),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = live, onCheckedChange = { enabled ->
                            scope.launch {
                                Settings.setLiveUpdates(context, enabled)
                                if (enabled) LiveUpdateService.start(context) else LiveUpdateService.stop(context)
                            }
                        })
                    }
                    Text(
                        stringResource(R.string.settings_status, stringResource(status.label())) +
                            // With two addresses, say which one the connection uses.
                            if (status == LiveStatus.CONNECTED && current?.urls?.size == 2) {
                                when (endpoint?.kind) {
                                    HaEndpoint.Kind.HOME -> " · " + stringResource(R.string.status_via_home)
                                    HaEndpoint.Kind.REMOTE -> " · " + stringResource(R.string.status_via_remote)
                                    null -> ""
                                }
                            } else {
                                ""
                            },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            if (widgets.isNotEmpty()) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(vertical = 8.dp)) {
                        Text(
                            stringResource(R.string.settings_widgets),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        widgets.forEach { (appWidgetId, config) ->
                            val names = config.items.joinToString(", ") { item ->
                                item.name ?: states[item.entityId]?.friendlyName ?: item.entityId
                            }
                            ListItem(
                                modifier = Modifier.clickable {
                                    context.startActivity(
                                        Intent(context, ConfigureActivity::class.java)
                                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                                    )
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = { MdiIcon("view-grid-outline", null) },
                                headlineContent = {
                                    Text(config.title ?: stringResource(R.string.settings_widget_untitled, appWidgetId), maxLines = 1)
                                },
                                supportingContent = {
                                    Text(
                                        if (names.isBlank()) stringResource(R.string.widget_empty)
                                        else pluralStringResource(R.plurals.settings_widget_entities, config.items.size, config.items.size) + " · " + names,
                                        maxLines = 2,
                                    )
                                },
                                trailingContent = { MdiIcon("pencil-outline", stringResource(R.string.settings_widget_edit)) },
                            )
                        }
                    }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.settings_add_widget), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.settings_add_widget_help), style = MaterialTheme.typography.bodyMedium)
                    val manager = AppWidgetManager.getInstance(context)
                    if (manager.isRequestPinAppWidgetSupported) {
                        Button(onClick = {
                            manager.requestPinAppWidget(ComponentName(context, HassTilesWidgetReceiver::class.java), null, null)
                        }) { Text(stringResource(R.string.settings_add_widget_button)) }
                    }
                }
            }

            AboutCard()
        }
    }
}

/** Version, privacy policy (Google Play wants it reachable in the app) and source code. */
@Composable
private fun AboutCard() {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
    }
    fun open(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.settings_about), style = MaterialTheme.typography.titleMedium)
            if (version != null) {
                Text(
                    stringResource(R.string.settings_version, version),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { open(PRIVACY_URL) }) { Text(stringResource(R.string.settings_privacy)) }
                TextButton(onClick = { open(SOURCE_URL) }) { Text(stringResource(R.string.settings_source)) }
            }
        }
    }
}

private const val SOURCE_URL = "https://github.com/kopecmi8/hass-tiles"
private const val PRIVACY_URL = "$SOURCE_URL/blob/main/PRIVACY.md"

private fun LiveStatus.label(): Int = when (this) {
    LiveStatus.OFF -> R.string.status_off
    LiveStatus.CONNECTING -> R.string.status_connecting
    LiveStatus.CONNECTED -> R.string.status_connected
    LiveStatus.PAUSED -> R.string.status_paused
    LiveStatus.RECONNECTING -> R.string.status_reconnecting
    LiveStatus.AUTH_FAILED -> R.string.status_auth_failed
}
