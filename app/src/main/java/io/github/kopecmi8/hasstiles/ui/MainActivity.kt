package io.github.kopecmi8.hasstiles.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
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
    var editingServer by remember { mutableStateOf(false) }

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
                        ServerForm(initialUrl = current.baseUrl, onSaved = {
                            editingServer = false
                            LiveUpdateService.start(context)
                        })
                    } else {
                        Text(current.baseUrl, style = MaterialTheme.typography.bodyMedium)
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
                        stringResource(R.string.settings_status, stringResource(status.label())),
                        style = MaterialTheme.typography.bodyMedium,
                    )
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
        }
    }
}

private fun LiveStatus.label(): Int = when (this) {
    LiveStatus.OFF -> R.string.status_off
    LiveStatus.CONNECTING -> R.string.status_connecting
    LiveStatus.CONNECTED -> R.string.status_connected
    LiveStatus.PAUSED -> R.string.status_paused
    LiveStatus.RECONNECTING -> R.string.status_reconnecting
    LiveStatus.AUTH_FAILED -> R.string.status_auth_failed
}
