package io.github.kopecmi8.hasstiles.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ConfirmMode
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.HaCommands
import io.github.kopecmi8.hasstiles.ha.LiveUpdateService
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import io.github.kopecmi8.hasstiles.widget.TileColor
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * Controls for one entity in a sheet over the home screen, opened by tapping a tile: a thermostat
 * dial, brightness and color for lights, and so on. Things a widget can't do (it only knows taps).
 */
class EntityControlActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val entityId = intent.getStringExtra(EXTRA_ENTITY)
        if (entityId == null) {
            finish()
            return
        }
        val item = WidgetItem(
            entityId,
            name = intent.getStringExtra(EXTRA_NAME),
            icon = intent.getStringExtra(EXTRA_ICON),
            confirm = intent.getStringExtra(EXTRA_CONFIRM)
                ?.let { name -> ConfirmMode.entries.firstOrNull { it.name == name } } ?: ConfirmMode.NONE,
            color = intent.getStringExtra(EXTRA_COLOR),
        )

        // Opening this is the user interacting with the app, so live updates may (re)start; the
        // sheet then follows changes made elsewhere while it's open.
        LiveUpdateService.start(this)
        lifecycleScope.launch { HaCommands.refresh(applicationContext, entityId) }

        val openHa = haMoreInfoIntent(this, item.entityId)
        setContent {
            HassTilesTheme {
                ConfirmationHost { ControlSheet(item, openHa, onDismiss = ::finish) }
            }
        }
    }

    companion object {
        private const val EXTRA_ENTITY = "entity"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_ICON = "icon"
        private const val EXTRA_CONFIRM = "confirm"
        private const val EXTRA_COLOR = "color"

        fun intent(context: Context, item: WidgetItem): Intent =
            Intent(context, EntityControlActivity::class.java)
                // A distinct URI per entity, so the widget's tap intents don't replace one another;
                // and per confirmation, since Android keeps one intent per URI, with the extras of
                // the widget drawn last: the same entity asking on one widget and not on another
                // would otherwise open the asking one's sheet without asking. Per color for the same reason.
                .setData(
                    "hasstiles://entity/${item.entityId}".toUri().buildUpon().apply {
                        if (item.confirm != ConfirmMode.NONE) appendQueryParameter("confirm", item.confirm.name)
                        item.color?.let { appendQueryParameter("color", it) }
                    }.build()
                )
                .putExtra(EXTRA_ENTITY, item.entityId)
                .putExtra(EXTRA_NAME, item.name)
                .putExtra(EXTRA_ICON, item.icon)
                .putExtra(EXTRA_CONFIRM, item.confirm.name)
                .putExtra(EXTRA_COLOR, item.color)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}

private val HA_PACKAGES = listOf("io.homeassistant.companion.android", "io.homeassistant.companion.android.minimal")

/**
 * Opens the entity's more-info dialog in the Home Assistant app, through its documented
 * `homeassistant://navigate` link (the app's own shortcuts use the same query). An app or
 * frontend too old for the query just shows the default dashboard. Null without the app.
 */
internal fun haMoreInfoIntent(context: Context, entityId: String): Intent? {
    val packageManager = context.packageManager
    val pkg = HA_PACKAGES.firstOrNull { packageManager.getLaunchIntentForPackage(it) != null } ?: return null
    val link = Uri.Builder()
        .scheme("homeassistant").authority("navigate").path("/")
        .appendQueryParameter("more-info-entity-id", entityId)
        .build()
    val view = Intent(Intent.ACTION_VIEW, link).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return if (view.resolveActivity(packageManager) != null) view else packageManager.getLaunchIntentForPackage(pkg)
}

/** Domains a switch in the sheet's header turns on and off. */
internal val SWITCH_DOMAINS = setOf("light", "switch", "fan", "input_boolean", "automation", "humidifier", "siren")

@Composable
private fun ControlSheet(item: WidgetItem, openHa: Intent?, onDismiss: () -> Unit) {
    TileSheet(onDismiss) {
        EntityControlContent(item, openHa, onDismiss)
    }
}

/**
 * One entity's controls: its icon, name and state with an on/off switch, then what it can do.
 * [onBack], when given, puts a back arrow in front: the entity was opened from a group.
 */
@Composable
internal fun EntityControlContent(item: WidgetItem, openHa: Intent?, onDismiss: () -> Unit, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val states by StateRepository.states.collectAsState()
    val missing by StateRepository.missing.collectAsState()
    val server by remember { Settings.serverFlow(context) }.collectAsState(initial = null)
    val state = states[item.entityId]
    val gone = state == null && item.entityId in missing
    // The controls are about the state, whatever the item shows for it.
    val p = EntityPresenter.present(context, item.copy(stateContent = null), state, gone)
    // Every control here triggers through the sheet's confirmations, which ask first if set so.
    val confirmations = LocalConfirmations.current
    val call: (String, String, JsonObject) -> Unit = { domain, service, data ->
        confirmations.run(item, Trigger(p.name, listOf(item.entityId), domain, service, data))
    }

    // Scrolls when the controls outgrow the screen: a vacuum with many fan speeds and areas, say.
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = sheetBottomPadding())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.offset(x = (-12).dp)) {
                    MdiIcon("arrow-left", stringResource(R.string.back))
                }
            }
            TileIcon(p, size = 48.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    p.name.replace(Regex("\\s+"), " "),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(p.stateText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state != null && state.domain in SWITCH_DOMAINS && state.state in setOf("on", "off")) {
                Switch(
                    checked = state.state == "on",
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = Color(p.color),
                        checkedThumbColor = Color.White,
                        checkedBorderColor = Color.Transparent,
                    ),
                    onCheckedChange = { on ->
                        confirmations.run(
                            item,
                            Trigger(
                                p.name, listOf(item.entityId), state.domain, if (on) "turn_on" else "turn_off",
                                optimisticState = if (on) "on" else "off",
                            ),
                        )
                    },
                )
            }
        }
        Spacer(Modifier.height(24.dp))

        if (server?.tokenRejected == true) {
            // Controls would only flip back: say why, and where to fix it.
            Text(
                stringResource(R.string.error_token_rejected_saved),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            TextButton(onClick = {
                context.startActivity(MainActivity.editServerIntent(context))
                onDismiss()
            }) { Text(stringResource(R.string.token_rejected_new)) }
            Spacer(Modifier.height(16.dp))
        }

        if (state != null && state.state != "unavailable") {
            if (state.domain == "alarm_control_panel") AlarmControl(state, item, p.name, Color(p.color)) else Controls(state, item, p.name, call)
        }

        if (gone) Text(stringResource(R.string.control_missing_help), style = MaterialTheme.typography.bodyMedium)

        // Home Assistant has nothing to open for one it doesn't have.
        if (openHa != null && !gone) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = {
                    context.startActivity(openHa)
                    onDismiss()
                }) { Text(stringResource(R.string.control_open_ha)) }
            }
        }
    }
}

@Composable
private fun Controls(s: EntityState, item: WidgetItem, name: String, call: (String, String, JsonObject) -> Unit) {
    val picked = TileColor.of(item.color)?.let { Color(it.argb) }
    when (s.domain) {
        "climate" -> ThermostatControl(s, picked, call)
        "humidifier" -> HumidifierControl(s, picked, call)
        "light" -> LightControl(s, picked, call)
        "fan" -> FanControl(s, picked, call)
        "cover" -> CoverControl(s, picked, call)
        "valve" -> ValveControl(s, picked, call)
        "lock" -> LockControl(s, call)
        "scene", "script", "button", "input_button" -> RunControl(s, call)
        "media_player" -> MediaControl(s, picked, call)
        "sensor" -> if (s.state.toDoubleOrNull() != null) SensorControl(s, item.color)
        "binary_sensor" -> BinarySensorControl(s, item.color)
        "vacuum" -> VacuumControl(s, item, name, picked, call)
        "lawn_mower" -> MowerControl(s, picked, call)
        else -> Unit
    }
}
