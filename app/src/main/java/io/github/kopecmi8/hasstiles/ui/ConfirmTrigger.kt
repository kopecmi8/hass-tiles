package io.github.kopecmi8.hasstiles.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.VisibleForTesting
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogWindowProvider
import androidx.glance.appwidget.updateAll
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ConfirmMode
import io.github.kopecmi8.hasstiles.data.HaJson
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.HaCommands
import io.github.kopecmi8.hasstiles.ha.LiveUpdateService
import io.github.kopecmi8.hasstiles.widget.HassTilesWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * A service call the user asked for by a tap: what [HaCommands.launch] needs, and the [name] of
 * what it triggers, to ask about. [optimisticState] is shown before Home Assistant confirms.
 */
internal data class Trigger(
    val name: String,
    val entityIds: List<String>,
    val domain: String,
    val service: String,
    val data: JsonObject = JsonObject(emptyMap()),
    val optimisticState: String? = null,
) {
    /** Whether [item], which the tap was on, wants the user to confirm this first. */
    fun needsConfirmation(item: WidgetItem): Boolean = item.confirmFor(entityIds, service) != ConfirmMode.NONE

    /** The intent of the screen that asks about this when a widget is tapped ([ConfirmTriggerActivity]). */
    fun confirmIntent(context: Context): Intent =
        Intent(context, ConfirmTriggerActivity::class.java)
            // A distinct URI per call, so the widget's tap intents don't replace one another.
            .setData(
                Uri.Builder().scheme("hasstiles").authority("confirm")
                    .appendPath(entityIds.joinToString(",")).appendPath("$domain.$service")
                    .apply { optimisticState?.let { appendQueryParameter("state", it) } }
                    .build()
            )
            .putExtra(EXTRA_NAME, name)
            .putExtra(EXTRA_ENTITIES, entityIds.toTypedArray())
            .putExtra(EXTRA_DOMAIN, domain)
            .putExtra(EXTRA_SERVICE, service)
            .putExtra(EXTRA_DATA, data.toString())
            .putExtra(EXTRA_OPTIMISTIC, optimisticState)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

    companion object {
        private const val EXTRA_NAME = "name"
        private const val EXTRA_ENTITIES = "entities"
        private const val EXTRA_DOMAIN = "domain"
        private const val EXTRA_SERVICE = "service"
        private const val EXTRA_DATA = "data"
        private const val EXTRA_OPTIMISTIC = "optimistic"

        /** The trigger [confirmIntent] carries, or null if the intent has none. */
        fun from(intent: Intent): Trigger? {
            val entityIds = intent.getStringArrayExtra(EXTRA_ENTITIES)?.toList()?.takeIf { it.isNotEmpty() } ?: return null
            return Trigger(
                name = intent.getStringExtra(EXTRA_NAME) ?: entityIds.first(),
                entityIds = entityIds,
                domain = intent.getStringExtra(EXTRA_DOMAIN) ?: return null,
                service = intent.getStringExtra(EXTRA_SERVICE) ?: return null,
                data = intent.getStringExtra(EXTRA_DATA)
                    ?.let { runCatching { HaJson.decodeFromString<JsonObject>(it) }.getOrNull() }
                    ?: JsonObject(emptyMap()),
                optimisticState = intent.getStringExtra(EXTRA_OPTIMISTIC),
            )
        }
    }
}

/**
 * Where every trigger the user confirmed, or that needed no confirming, is sent: [HaCommands]. A
 * test swaps [send] to see what would be.
 */
internal object Triggers {
    @VisibleForTesting
    internal var send: (Context, Trigger, afterLocalChange: suspend () -> Unit, onDone: suspend (Boolean) -> Unit) -> Unit =
        { context, t, afterLocalChange, onDone ->
            HaCommands.launch(
                context, t.entityIds, t.domain, t.service, t.data,
                optimistic = t.optimisticState?.let { state -> { it.copy(state = state) } },
                afterLocalChange = afterLocalChange,
                onDone = onDone,
            )
        }
}

/**
 * The trigger waiting in a sheet for the user's answer. The sheets' rows and controls hand every
 * trigger to [run], so whether to ask is decided in one place, wherever the tap was.
 */
internal class Confirmations(private val context: Context, private val scope: CoroutineScope) {
    var pending by mutableStateOf<Pending?>(null)
        private set

    class Pending(val trigger: Trigger, val onCancel: (suspend () -> Unit)?, val onDone: suspend (Boolean) -> Unit)

    /**
     * Sends [trigger], tapped on [item]: at once, or once the user confirms it, if [item] asks
     * for that ([WidgetItem.confirmFor]). [onDone] gets whether the call went through; if the user
     * cancelled, [onCancel] is called instead, or without one [onDone] gets false.
     */
    fun run(
        item: WidgetItem,
        trigger: Trigger,
        onCancel: (suspend () -> Unit)? = null,
        onDone: suspend (Boolean) -> Unit = {},
    ) {
        if (trigger.needsConfirmation(item)) pending = Pending(trigger, onCancel, onDone)
        else Triggers.send(context, trigger, {}, onDone)
    }

    fun confirm() {
        val asked = pending ?: return
        pending = null
        Triggers.send(context, asked.trigger, {}, asked.onDone)
    }

    fun cancel() {
        val asked = pending ?: return
        pending = null
        scope.launch { asked.onCancel?.invoke() ?: asked.onDone(false) }
    }
}

/** The sheet's [Confirmations]; only inside [ConfirmationHost]. */
internal val LocalConfirmations = staticCompositionLocalOf<Confirmations> {
    error("Triggers in a sheet go through ConfirmationHost, so none skips its confirmation")
}

/** Gives [content] its [Confirmations], and shows the dialog of the trigger waiting for an answer. */
@Composable
internal fun ConfirmationHost(content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val confirmations = remember { Confirmations(context, scope) }
    CompositionLocalProvider(LocalConfirmations provides confirmations) {
        content()
        confirmations.pending?.let { asked ->
            ConfirmTriggerDialog(asked.trigger.name, onConfirm = confirmations::confirm, onDismiss = confirmations::cancel)
        }
    }
}

/** "Really trigger the garage?", with Cancel and Confirm. */
@Composable
internal fun ConfirmTriggerDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            DimBehind()
            Text(stringResource(R.string.confirm_trigger_title, name.replace(Regex("\\s+"), " ")))
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.confirm_trigger_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Dims what is behind the dialog it is in. The sheets and the widget's dialog screen are
 * see-through windows that turn dimming off, and a dialog over them takes that over, so it would
 * float over the home screen or the sheet with nothing setting it apart.
 */
@Composable
private fun DimBehind() {
    val view = LocalView.current
    val window = ((view as? DialogWindowProvider) ?: (view.parent as? DialogWindowProvider))?.window
    SideEffect {
        window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window?.setDimAmount(DIM_AMOUNT)
    }
}

/** How dark the dim behind the dialog is: as behind Android's own dialogs. */
private const val DIM_AMOUNT = 0.6f

/**
 * Asks before a widget tap triggers something set to ask first: a widget can't show a dialog, so
 * the tap opens this see-through screen with just the dialog over the home screen. Confirmed, it
 * sends the call and goes; cancelled (or back, or a tap beside it), it just goes.
 */
class ConfirmTriggerActivity : ComponentActivity() {

    /** Whether the call went: a quick second tap on Confirm, before the screen goes, sends nothing. */
    private var sent = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val trigger = Trigger.from(intent)
        if (trigger == null) {
            finish()
            return
        }
        setContent {
            HassTilesTheme {
                ConfirmTriggerDialog(
                    trigger.name,
                    onConfirm = confirm@{
                        if (sent) return@confirm
                        sent = true
                        val app = applicationContext
                        // The user is interacting with the app, so live updates may (re)start.
                        LiveUpdateService.start(app)
                        Triggers.send(app, trigger, { HassTilesWidget().updateAll(app) }, {})
                        finish()
                    },
                    onDismiss = ::finish,
                )
            }
        }
    }
}
