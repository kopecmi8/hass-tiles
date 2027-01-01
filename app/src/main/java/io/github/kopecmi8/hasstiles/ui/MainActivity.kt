package io.github.kopecmi8.hasstiles.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.ha.HaEndpoint
import io.github.kopecmi8.hasstiles.ha.LiveStatus
import io.github.kopecmi8.hasstiles.ha.LiveStatusHolder
import io.github.kopecmi8.hasstiles.ha.LiveUpdateService
import io.github.kopecmi8.hasstiles.ha.RefreshWorker
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import io.github.kopecmi8.hasstiles.widget.HassTilesWidgetReceiver
import kotlinx.coroutines.launch

/** The app itself is only settings: server, live updates and a shortcut to add a widget. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MdiIcons.ensureLoaded(this)
        val editServer = intent.getBooleanExtra(EXTRA_EDIT_SERVER, false)
        setContent { HassTilesTheme { SettingsScreen(editServer) } }
    }

    override fun onResume() {
        super.onResume()
        // Opening the app is a good moment to make sure live updates are running.
        if (WidgetConfigStore.placedWidgetIds(this).isNotEmpty()) LiveUpdateService.start(this)
    }

    companion object {
        private const val EXTRA_EDIT_SERVER = "edit_server"

        /** Opens the app with the server form open, e.g. to paste a new token. */
        fun editServerIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .setData("hasstiles://server".toUri())
                .putExtra(EXTRA_EDIT_SERVER, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(editServer: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val server by remember { Settings.serverFlow(context) }.collectAsState(initial = null)
    val live by remember { Settings.liveUpdatesFlow(context) }.collectAsState(initial = true)
    val status by LiveStatusHolder.status.collectAsState()
    val widgets by remember { WidgetConfigStore.placedConfigsFlow(context) }.collectAsState(initial = emptyList())
    val states by StateRepository.states.collectAsState()
    // Saveable: the widget's intent asks for the form once, not again after each rotation.
    var editingServer by rememberSaveable { mutableStateOf(editServer) }
    // Only for the settings it was about: they can be saved again from a widget's settings.
    var savedNote by remember { mutableStateOf<Pair<ServerSettings, String?>?>(null) }
    val serverNote = savedNote?.takeIf { it.first == server }?.second
    val endpoint by HaEndpoint.active.collectAsState()
    val redirected by HaEndpoint.redirected.collectAsState()

    Scaffold(topBar = { TopAppBar(title = { AppTitle() }) }) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .fillMaxSize()
                // The whole server form can be scrolled to above the keyboard.
                .imePadding()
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
                        ServerForm(existing = current, onSaved = { saved, note ->
                            editingServer = false
                            savedNote = saved to note
                            LiveUpdateService.start(context)
                        })
                    } else {
                        if (current.tokenRejected) {
                            TokenRejectedNotice(
                                onNewToken = { editingServer = true },
                                onRetry = {
                                    scope.launch {
                                        Settings.clearTokenRejected(context)
                                        // One try, not two at once: a still rejected token is
                                        // one more failed login either way.
                                        if (live) LiveUpdateService.start(context) else RefreshWorker.refreshSoon(context)
                                    }
                                },
                            )
                        }
                        redirected?.let {
                            Text(
                                stringResource(R.string.error_redirected, it.from, it.to),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        when {
                            current.homeUuid.isNotBlank() -> VerifiedText(stringResource(R.string.server_home_verified, current.effectiveHomeUrl, CHECK_MARK))
                            current.homeUrl.isNotBlank() -> Text(stringResource(R.string.server_home_label, current.homeUrl), style = MaterialTheme.typography.bodyMedium)
                            else -> Text(stringResource(R.string.server_home_missing), style = MaterialTheme.typography.bodyMedium)
                        }
                        val homeWarning = homeWarning(current, serverNote)
                        homeWarning?.let { WarningNotice(it) }
                        if (current.remoteUrl.isNotBlank()) {
                            Text(stringResource(R.string.server_remote_label, current.remoteUrl), style = MaterialTheme.typography.bodyMedium)
                        }
                        serverNote?.takeIf { homeWarning == null }?.let {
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
                    if (status == LiveStatus.BLOCKED) AttentionNotice(stringResource(R.string.live_blocked))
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

/** The app's name with its logo, which looks like the launcher icon. */
@Composable
internal fun AppTitle() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier
                .size(LOGO_SIZE)
                .clip(RoundedCornerShape(10.dp))
                .background(colorResource(R.color.launcher_background)),
            contentAlignment = Alignment.Center,
        ) {
            // Launchers show only the middle 72 of an adaptive icon's 108 units.
            Image(
                painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.requiredSize(LOGO_SIZE * 1.5f),
            )
        }
        Text(stringResource(R.string.app_name), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val LOGO_SIZE = 36.dp

/** Stands for the check mark in a text given to [VerifiedText]. */
private const val CHECK_MARK = "\uFFFC"

/** [text] with a green check mark in place of [CHECK_MARK]. */
@Composable
internal fun VerifiedText(text: String) {
    val green = if (isSystemInDarkTheme()) Color(0xFF81C784) else Color(0xFF2E7D32)
    Text(
        buildAnnotatedString {
            append(text.substringBefore(CHECK_MARK))
            appendInlineContent("check", "✓")
            append(text.substringAfter(CHECK_MARK))
        },
        style = MaterialTheme.typography.bodyMedium,
        inlineContent = mapOf(
            "check" to InlineTextContent(Placeholder(18.sp, 18.sp, PlaceholderVerticalAlign.TextCenter)) {
                // Fills the placeholder, which grows with the font size.
                MdiIcon("check-circle", null, size = with(LocalDensity.current) { 18.sp.toDp() }, tint = green)
            },
        ),
    )
}

/**
 * Home Assistant rejected the token (deleted or revoked in HA): what happened and how to fix it.
 * Until then the app sends nothing with it, so retrying is only ever the user's own single try.
 */
@Composable
private fun TokenRejectedNotice(onNewToken: () -> Unit, onRetry: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MdiIcon("key-alert-outline", null, tint = MaterialTheme.colorScheme.onErrorContainer)
                Text(stringResource(R.string.token_rejected_title), style = MaterialTheme.typography.titleSmall)
            }
            Text(stringResource(R.string.token_rejected_text), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onNewToken) { Text(stringResource(R.string.token_rejected_new)) }
                TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
        }
    }
}

/** Version, reporting a problem, privacy policy (Google Play wants it reachable in the app) and source code. */
@Composable
internal fun AboutCard() {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
    }
    val scope = rememberCoroutineScope()
    var reporting by remember { mutableStateOf(false) }
    fun open(url: Uri) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url)) }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Column(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(stringResource(R.string.settings_about), style = MaterialTheme.typography.titleMedium)
                if (version != null) {
                    Text(
                        stringResource(R.string.settings_version, version),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            AboutLink("bug-outline", stringResource(R.string.settings_report), enabled = !reporting) {
                reporting = true
                scope.launch {
                    reportProblem(context, version)
                    reporting = false
                }
            }
            AboutLink("shield-lock-outline", stringResource(R.string.settings_privacy)) { open(PRIVACY_URL.toUri()) }
            AboutLink("code-tags", stringResource(R.string.settings_source)) { open(SOURCE_URL.toUri()) }
        }
    }
}

/** A line that opens a page in the browser, laid out like the widgets' lines above it. */
@Composable
private fun AboutLink(icon: String, text: String, enabled: Boolean = true, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { MdiIcon(icon, null) },
        headlineContent = { Text(text) },
    )
}

private const val PRIVACY_URL = "$SOURCE_URL/blob/main/PRIVACY.md"

private fun LiveStatus.label(): Int = when (this) {
    LiveStatus.OFF -> R.string.status_off
    LiveStatus.CONNECTING -> R.string.status_connecting
    LiveStatus.CONNECTED -> R.string.status_connected
    LiveStatus.PAUSED -> R.string.status_paused
    LiveStatus.RECONNECTING -> R.string.status_reconnecting
    LiveStatus.AUTH_FAILED -> R.string.status_auth_failed
    LiveStatus.AWAY -> R.string.status_away
    LiveStatus.BLOCKED -> R.string.status_blocked
}
