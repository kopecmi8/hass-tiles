package io.github.kopecmi8.hasstiles.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.data.int
import io.github.kopecmi8.hasstiles.data.string
import io.github.kopecmi8.hasstiles.ha.HaCommands
import io.github.kopecmi8.hasstiles.ha.HaRegistry
import io.github.kopecmi8.hasstiles.ha.LiveStatus
import io.github.kopecmi8.hasstiles.ha.LiveStatusHolder
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * What an alarm can be set to, in the order Home Assistant offers it. [feature] is the bit of
 * `supported_features` an alarm with the mode has; every alarm can be disarmed.
 */
internal enum class AlarmMode(val state: String, val service: String, val feature: Int?, val icon: String, val label: Int) {
    HOME("armed_home", "alarm_arm_home", 1, "shield-home", R.string.alarm_mode_home),
    AWAY("armed_away", "alarm_arm_away", 2, "shield-lock", R.string.alarm_mode_away),
    NIGHT("armed_night", "alarm_arm_night", 4, "shield-moon", R.string.alarm_mode_night),
    VACATION("armed_vacation", "alarm_arm_vacation", 32, "shield-airplane", R.string.alarm_mode_vacation),
    CUSTOM("armed_custom_bypass", "alarm_arm_custom_bypass", 16, "shield", R.string.alarm_mode_custom),
    DISARMED("disarmed", "alarm_disarm", null, "shield-off", R.string.state_disarmed);

    companion object {
        fun supportedBy(s: EntityState): List<AlarmMode> {
            val features = s.attributes.int("supported_features") ?: 0
            return entries.filter { it.feature == null || features and it.feature != 0 }
        }
    }
}

/** Whether [s] wants a code to go to [mode], as Home Assistant's own dialog decides it. */
internal fun alarmNeedsCode(s: EntityState, mode: AlarmMode): Boolean {
    if (s.attributes.string("code_format") == null) return false
    return mode == AlarmMode.DISARMED || (s.attributes["code_arm_required"] as? JsonPrimitive)?.booleanOrNull == true
}

/** On the way to another state, or going off: there is only disarming to do then, not picking a mode. */
private val ALARM_BUSY = setOf("arming", "pending", "triggered", "disarming")

/**
 * An alarm's modes, the one it is in filled, and the code asked for when it needs one. The state is
 * never shown ahead of Home Assistant's answer: a house that looks armed must be.
 */
@Composable
internal fun AlarmControl(s: EntityState, item: WidgetItem, name: String, color: Color) {
    val context = LocalContext.current
    val confirmations = LocalConfirmations.current
    /** The mode asked for, until Home Assistant answers. */
    var sending by remember(s.entityId) { mutableStateOf<AlarmMode?>(null) }
    /** Whether a mode was sent that the alarm hasn't reported yet: many do so only seconds after the answer. */
    var unreported by remember(s.entityId, s.state) { mutableStateOf(false) }
    // Kept over rotation; the code typed so far isn't, so that it is never saved anywhere.
    var asking by rememberSaveable(s.entityId) { mutableStateOf<AlarmMode?>(null) }

    val hasCode = s.attributes.string("code_format") != null
    // Asked for when the sheet opens, so that it is mostly known by the time of a tap.
    val defaultCode = remember(s.entityId, hasCode) { CompletableDeferred<Boolean?>() }
    LaunchedEffect(defaultCode) {
        try {
            if (hasCode) defaultCode.complete(HaRegistry.alarmHasDefaultCode(Settings.server(context), s.entityId))
        } finally {
            // Closed before the answer: nobody waits for it any more.
            defaultCode.complete(null)
        }
    }
    /** Whether the sheet is gone: a call on its way still goes out, but there is nowhere left to ask for a code. */
    val closed = remember { AtomicBoolean(false) }
    // After the effect above, so that it is set before that one ends.
    DisposableEffect(Unit) { onDispose { closed.set(true) } }

    fun send(mode: AlarmMode, code: String?) {
        sending = mode
        val data = JsonObject(if (code == null) emptyMap() else mapOf("code" to JsonPrimitive(code)))
        confirmations.run(item, Trigger(name, listOf(s.entityId), s.domain, mode.service, data)) { ok ->
            if (ok) unreported = true
            // Unless another mode was asked for meanwhile: disarming doesn't wait for a slow arming.
            if (sending == mode) sending = null
        }
    }

    fun pick(mode: AlarmMode) {
        if (mode == sending) return
        // The state shown may be about to change: then even the mode it shows can be asked for.
        if (mode.state == s.state && sending == null && !unreported) return
        if (!alarmNeedsCode(s, mode)) return send(mode, null)
        sending = mode
        HaCommands.launchBefore(context) {
            // Home Assistant fills its default code in by itself. Not known soon enough, the user is
            // asked: a code typed in works either way. With the sheet closed Home Assistant decides,
            // and if it refuses, a message says so.
            val known = withTimeoutOrNull(DEFAULT_CODE_WAIT_MS) { defaultCode.await() }
            when {
                sending != mode -> Unit
                known == true || known == null && closed.get() -> send(mode, null)
                closed.get() -> ErrorToast.show(context, R.string.toast_alarm_refused)
                else -> {
                    sending = null
                    asking = mode
                }
            }
        }
    }

    val busy = s.state in ALARM_BUSY
    if (busy || unreported) {
        // Without live updates nothing else would bring the mode sent, or the end of the exit or entry delay.
        LaunchedEffect(s.entityId, busy) {
            while (true) {
                delay(REFRESH_MS)
                if (LiveStatusHolder.status.value != LiveStatus.CONNECTED) HaCommands.refresh(context, s.entityId)
            }
        }
    }
    if (busy) {
        AlarmBusy(s, color, sending == AlarmMode.DISARMED) { pick(AlarmMode.DISARMED) }
    } else {
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AlarmMode.supportedBy(s).forEach { mode ->
                AlarmModeRow(mode, selected = mode.state == s.state, busy = mode == sending, color) { pick(mode) }
            }
        }
    }

    asking?.let { mode ->
        AlarmCodeDialog(
            mode,
            number = s.attributes.string("code_format") == "number",
            onCode = { code ->
                asking = null
                send(mode, code)
            },
            onDismiss = { asking = null },
        )
    }
}

@Composable
private fun AlarmModeRow(mode: AlarmMode, selected: Boolean, busy: Boolean, color: Color, onClick: () -> Unit) {
    val content = if (selected) contentOn(color) else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) color else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AlarmIcon(mode.icon, busy, content)
        Spacer(Modifier.width(16.dp))
        Text(stringResource(mode.label), style = MaterialTheme.typography.titleMedium, color = content)
    }
}

/** [icon], or a spinner of its size while Home Assistant is being asked. */
@Composable
private fun AlarmIcon(icon: String, busy: Boolean, tint: Color) {
    if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = tint, strokeWidth = 2.dp)
    else MdiIcon(icon, null, tint = tint)
}

/** An alarm that is arming, waiting for the code after someone came in, or going off. */
@Composable
private fun AlarmBusy(s: EntityState, color: Color, disarming: Boolean, onDisarm: () -> Unit) {
    val alpha by rememberInfiniteTransition(label = "alarm")
        .animateFloat(1f, 0.3f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "alarm")
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(112.dp).clip(CircleShape).background(color.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.alpha(alpha)) {
                MdiIcon(if (s.state == "triggered") "bell-ring" else "shield-lock", null, size = 60.dp, tint = color)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            EntityPresenter.translate(LocalContext.current, s.state),
            style = MaterialTheme.typography.headlineSmall,
            color = color.asText(),
        )
        if (s.state != "disarming") {
            Spacer(Modifier.height(20.dp))
            FilledTonalButton(onClick = onDisarm, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)) {
                AlarmIcon(AlarmMode.DISARMED.icon, disarming, LocalContentColor.current)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.control_disarm), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** Asks for the alarm's code: a [number] on a keypad of its own, as Home Assistant does, any other on the phone's keyboard. */
@Composable
private fun AlarmCodeDialog(mode: AlarmMode, number: Boolean, onCode: (String) -> Unit, onDismiss: () -> Unit) {
    // Not rememberTextFieldState, which would save the code with the screen.
    val code = remember { TextFieldState() }
    val disarm = mode == AlarmMode.DISARMED
    val action = stringResource(if (disarm) R.string.control_disarm else R.string.control_arm)
    val title = if (disarm) action else "$action · ${stringResource(mode.label)}"
    val submit = { if (code.text.isNotEmpty()) onCode(code.text.toString()) }
    if (number) {
        AlarmKeypadDialog(title, action, code, submit, onDismiss)
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            DimBehind()
            Text(title)
        },
        text = { AlarmCodeField(code, KeyboardType.Password, submit) },
        confirmButton = { TextButton(onClick = submit, enabled = code.text.isNotEmpty()) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The field the code is in, focused, with an eye that shows it. */
@Composable
private fun AlarmCodeField(code: TextFieldState, keyboard: KeyboardType, onDone: () -> Unit) {
    val focus = remember { FocusRequester() }
    var visible by remember { mutableStateOf(false) }
    OutlinedSecureTextField(
        state = code,
        label = { Text(stringResource(R.string.alarm_code)) },
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                MdiIcon(
                    if (visible) "eye-off" else "eye",
                    stringResource(if (visible) R.string.alarm_code_hide else R.string.alarm_code_show),
                )
            }
        },
        textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.System,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Done),
        onKeyboardAction = { onDone() },
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/** The keypad: digits, a cross that clears the code and a check mark that sends it, named [action] for TalkBack. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
private fun AlarmKeypadDialog(title: String, action: String, code: TextFieldState, onSubmit: () -> Unit, onDismiss: () -> Unit) {
    // A phone on its side has no room for four rows. A window that is narrow too, as in split screen,
    // has none for six keys in a row either, and scrolls.
    val low = with(LocalDensity.current) {
        val window = LocalWindowInfo.current.containerSize
        window.height.toDp() < 480.dp && window.width.toDp() >= 440.dp
    }
    // Android makes a dialog on a wide screen 320 dp wide if its content can shrink to that, and the last
    // keys of a row of six would be squeezed. So with those the dialog has a width of its own.
    BasicAlertDialog(
        onDismissRequest = onDismiss,
        modifier = if (low) Modifier.width(LOW_KEYPAD_WIDTH) else Modifier,
        properties = DialogProperties(usePlatformDefaultWidth = !low),
    ) {
        DimBehind()
        Surface(
            shape = AlertDialogDefaults.shape,
            color = AlertDialogDefaults.containerColor,
            tonalElevation = AlertDialogDefaults.TonalElevation,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss, modifier = Modifier.offset(x = (-12).dp)) {
                        MdiIcon("close", stringResource(R.string.cancel))
                    }
                    Text(title, style = MaterialTheme.typography.headlineSmall, color = AlertDialogDefaults.titleContentColor)
                }
                Spacer(Modifier.height(12.dp))
                // Focused for the cursor and a real keyboard, but the phone's own stays away: the keys are here.
                // A tap on the field asks for it past the interceptor.
                InterceptPlatformTextInput(interceptor = { _, _ -> awaitCancellation() }) {
                    CompositionLocalProvider(LocalSoftwareKeyboardController provides NoKeyboard) {
                        AlarmCodeField(code, KeyboardType.NumberPassword, onSubmit)
                    }
                }
                Spacer(Modifier.height(20.dp))
                val rows = if (low) listOf("12345<", "67890>") else listOf("123", "456", "789", "<0>")
                Column(verticalArrangement = Arrangement.spacedBy(if (low) 8.dp else 16.dp)) {
                    rows.forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(if (low) 8.dp else 20.dp)) {
                            row.forEach { key -> AlarmKey(key, action, code, onSubmit, if (low) 44.dp else 60.dp) }
                        }
                    }
                }
            }
        }
    }
}

private object NoKeyboard : SoftwareKeyboardController {
    override fun show() = Unit
    override fun hide() = Unit
}

/** One [key]: a digit, '<' to clear the code or '>' to send it. */
@Composable
private fun AlarmKey(key: Char, action: String, code: TextFieldState, onSubmit: () -> Unit, size: Dp) {
    val view = LocalView.current
    val color = when (key) {
        '<' -> Color(EntityPresenter.RED)
        '>' -> Color(EntityPresenter.GREEN)
        else -> MaterialTheme.colorScheme.onSurface
    }
    FilledTonalIconButton(
        onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            when (key) {
                '<' -> code.clearText()
                '>' -> onSubmit()
                // Where the cursor is, or over what is selected, as from a keyboard.
                else -> code.edit {
                    val at = selection.min
                    replace(at, selection.max, key.toString())
                    // Replacing a selection leaves the digit selected, and the next one would replace it.
                    selection = TextRange(at + 1)
                }
            }
        },
        enabled = key.isDigit() || code.text.isNotEmpty(),
        modifier = Modifier.size(size),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = color.copy(alpha = if (key.isDigit()) 0.1f else 0.18f),
            contentColor = color,
            disabledContainerColor = color.copy(alpha = 0.08f),
            disabledContentColor = color.copy(alpha = 0.38f),
        ),
    ) {
        when (key) {
            '<' -> MdiIcon("close", stringResource(R.string.alarm_code_clear), tint = LocalContentColor.current)
            '>' -> MdiIcon("check", action, tint = LocalContentColor.current)
            else -> Text(key.toString(), style = MaterialTheme.typography.headlineSmall)
        }
    }
}

/** Six keys of 44 dp, the gaps of 8 dp between them and the padding of 24 dp around. */
private val LOW_KEYPAD_WIDTH = 352.dp

private const val DEFAULT_CODE_WAIT_MS = 2_000L
private const val REFRESH_MS = 3_000L
