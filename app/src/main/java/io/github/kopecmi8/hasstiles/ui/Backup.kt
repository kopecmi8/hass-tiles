package io.github.kopecmi8.hasstiles.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetBackup
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate

private const val TAG = "Backup"

/** Far more than any backup has; a video picked by mistake isn't read into memory. */
private const val MAX_BYTES = 5 * 1024 * 1024

/** Saves the settings of all widgets to a file the user picks a place for. [enabled] when there are any. */
@Composable
internal fun BackupCard(enabled: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by rememberSaveable { mutableStateOf<Int?>(null) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val saved = withContext(NonCancellable) { saveBackup(context, uri) }
            result = if (saved) R.string.backup_saved else R.string.backup_not_saved
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.backup), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.backup_help), style = MaterialTheme.typography.bodyMedium)
            Button(
                enabled = enabled,
                onClick = {
                    result = null
                    try {
                        create.launch("hass-tiles-${LocalDate.now()}.json")
                    } catch (e: ActivityNotFoundException) {
                        Log.w(TAG, "No app to pick a file with", e)
                        result = R.string.backup_not_saved
                    }
                },
            ) { Text(stringResource(R.string.backup_save)) }
            result?.let {
                Text(
                    stringResource(it),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (it == R.string.backup_saved) Color.Unspecified else MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

private suspend fun saveBackup(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
    try {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        val text = WidgetBackup.write(WidgetConfigStore.placedAsSaved(context), version)
        // Cut to nothing first, where a longer file is being replaced.
        val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Nothing to write to")
        stream.use { it.write(text.toByteArray()) }
        true
    } catch (e: Exception) {
        // Whatever the app that keeps the file threw.
        Log.w(TAG, "Saving the backup failed", e)
        false
    }
}

/** A backup being loaded into the widget editor; kept in its view model, through rotation. */
internal class BackupLoader(private val context: Context, private val scope: CoroutineScope) {

    /** The widgets in the file, while the user picks one. */
    var widgets by mutableStateOf<List<WidgetConfig>?>(null)
        private set

    /** Why the file can't be loaded. */
    @get:StringRes
    var error by mutableStateOf<Int?>(null)
        private set

    fun open(uri: Uri) {
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openInputStream(uri) ?: throw IOException("Nothing to read")
                    stream.use { it.readAtMost(MAX_BYTES) }
                }
                when (val content = text?.let(WidgetBackup::read) ?: WidgetBackup.Content.NotBackup) {
                    is WidgetBackup.Content.Widgets -> widgets = content.widgets
                    WidgetBackup.Content.TooNew -> error = R.string.backup_too_new
                    WidgetBackup.Content.NotBackup -> error = R.string.backup_other_file
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e)
            }
        }
    }

    fun failed(e: Exception) {
        Log.w(TAG, "Reading the backup failed", e)
        error = R.string.backup_not_read
    }

    fun close() {
        widgets = null
        error = null
    }
}

/** This stream as text; null when it has more than [limit] bytes. */
private fun InputStream.readAtMost(limit: Int): String? {
    val read = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (true) {
        val count = read(buffer)
        if (count < 0) return read.toString(Charsets.UTF_8.name())
        if (read.size() + count > limit) return null
        read.write(buffer, 0, count)
    }
}

/** The button that loads a widget from a backup, with its dialogs; [onPicked] gets the one picked. */
@Composable
internal fun LoadBackupButton(loader: BackupLoader, onPicked: (WidgetConfig) -> Unit) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loader.open(uri)
    }
    IconButton(onClick = {
        try {
            // Any file: not every app that keeps files knows that this one is JSON.
            pick.launch(arrayOf("*/*"))
        } catch (e: ActivityNotFoundException) {
            loader.failed(e)
        }
    }) { MdiIcon("backup-restore", stringResource(R.string.backup_load)) }

    loader.widgets?.let { widgets ->
        val states by StateRepository.states.collectAsState()
        AlertDialog(
            onDismissRequest = loader::close,
            title = { Text(stringResource(R.string.backup_load)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.backup_load_help))
                    widgets.forEachIndexed { index, config ->
                        WidgetRow(config, number = index + 1, states) {
                            loader.close()
                            onPicked(config)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = loader::close) { Text(stringResource(R.string.cancel)) } },
        )
    }
    loader.error?.let { error ->
        AlertDialog(
            onDismissRequest = loader::close,
            text = { Text(stringResource(error)) },
            confirmButton = { TextButton(onClick = loader::close) { Text(stringResource(android.R.string.ok)) } },
        )
    }
}

/** A widget in a list: its name, or [number] without one, and what is on it. */
@Composable
internal fun WidgetRow(
    config: WidgetConfig,
    number: Int,
    states: Map<String, EntityState>,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val names = remember(config, states) {
        config.items.joinToString(", ") { it.name ?: states[it.entityId]?.friendlyName ?: it.entityId }
    }
    ListItem(
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { MdiIcon("view-grid-outline", null) },
        headlineContent = { Text(config.title ?: stringResource(R.string.settings_widget_untitled, number), maxLines = 1) },
        supportingContent = {
            Text(
                if (names.isBlank()) stringResource(R.string.widget_empty)
                else pluralStringResource(R.plurals.settings_widget_entities, config.items.size, config.items.size) + " · " + names,
                maxLines = 2,
            )
        },
        trailingContent = trailing,
    )
}
