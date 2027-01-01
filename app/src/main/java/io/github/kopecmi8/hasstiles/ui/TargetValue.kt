package io.github.kopecmi8.hasstiles.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.double
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * A value the user sets by steps or by dragging, sent once they settle on one: a few quick taps on +
 * become one call. Until Home Assistant confirms it, it is what shows.
 */
internal class TargetValue {
    /** What the user picked but Home Assistant hasn't confirmed yet. */
    var pending by mutableStateOf<Double?>(null)
        private set
    var dragging by mutableStateOf(false)

    /** Whether [pending] is still to be sent. */
    var unsent = false
        private set

    fun pick(value: Double) {
        pending = value
        unsent = true
    }

    /** The value to send now, once. */
    fun take(): Double? = pending?.takeIf { unsent }.also { unsent = false }

    fun clear() {
        pending = null
        unsent = false
    }
}

/**
 * The [TargetValue] of something set to [target] now. [onSet] gets the value to send; also when what
 * shows it goes (the sheet is closed right after a tap), so that the tap isn't lost.
 */
@Composable
internal fun rememberTargetValue(target: Double?, onSet: (Double) -> Unit): TargetValue {
    val value = remember { TargetValue() }
    val latestOnSet by rememberUpdatedState(onSet)
    // The answer to the value before must not undo the one being picked.
    LaunchedEffect(target) { if (!value.dragging && !value.unsent) value.clear() }
    LaunchedEffect(value.pending, value.dragging) {
        if (value.pending == null || value.dragging) return@LaunchedEffect
        delay(SETTLE_MILLIS)
        value.take()?.let(latestOnSet)
        delay(UNCONFIRMED_MILLIS) // no answer: show what HA says again
        value.clear()
    }
    DisposableEffect(Unit) { onDispose { value.take()?.let(latestOnSet) } }
    return value
}

/** How long after the last change a picked value is sent. */
internal const val SETTLE_MILLIS = 600L

/** How long a sent value shows without Home Assistant confirming it. */
private const val UNCONFIRMED_MILLIS = 5_000L

/** The temperature the thermostat [s] is set to (null for none, as with a range or often when off), and what it can be. */
internal class TargetTemperature(private val s: EntityState) {
    private val min = s.attributes.double("min_temp") ?: 7.0
    val target: Double? = s.attributes.double("temperature")
    val step: Double = s.attributes.double("target_temp_step")?.takeIf { it > 0 } ?: 0.5
    val range: ClosedFloatingPointRange<Double> = min..(s.attributes.double("max_temp") ?: 35.0).coerceAtLeast(min + 1)

    /** Without its unit. */
    fun format(value: Double): String =
        if (step < 1) String.format(Locale.getDefault(), "%.1f", value) else value.roundToInt().toString()

    fun withUnit(formatted: String): String = EntityPresenter.temperature(formatted, s)
}

/** [value] on the nearest [step], within [range]. */
internal fun snapToStep(value: Double, step: Double, range: ClosedFloatingPointRange<Double>): Double =
    ((value / step).roundToInt() * step).coerceIn(range)

/**
 * A thermostat's "− 21.5° +" at the end of its row in a group's sheet, where others have a button
 * ([RowActions]): the temperature it is set to, and steps down and up. Nothing for one that is off or
 * has no single temperature set; its controls have the rest. A tap on the number is a tap on the row.
 */
@Composable
internal fun RowThermostat(name: String, s: EntityState, onSet: (Double) -> Unit) {
    if (s.state in setOf("off", "unavailable", "unknown")) return
    val temperature = TargetTemperature(s)
    val target = temperature.target ?: return
    val value = rememberTargetValue(target, onSet)
    val shown = value.pending ?: target
    val text = temperature.format(shown)
    val withUnit = temperature.withUnit(text)
    val label = stringResource(R.string.control_target_temperature)
    val haptics = LocalHapticFeedback.current

    @Composable
    fun StepButton(icon: String, description: String, by: Double) {
        fun after(from: Double) = snapToStep(from + by, temperature.step, temperature.range)
        val enabled = if (by > 0) after(shown) > shown else after(shown) < shown
        Box(
            Modifier
                // Higher than what shows, for a finger.
                .size(40.dp, 48.dp)
                .clip(CircleShape)
                .clickable(enabled = enabled, role = Role.Button) {
                    // From what is picked by now: a second tap may come before this is drawn again.
                    value.pick(after(value.pending ?: target))
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                }
                .semantics {
                    contentDescription = description
                    stateDescription = withUnit
                }
                .alpha(if (enabled) 1f else 0.38f),
            contentAlignment = Alignment.Center,
        ) { MdiIcon(icon, null, size = 18.dp, tint = MaterialTheme.colorScheme.onSecondaryContainer) }
    }

    Box(contentAlignment = Alignment.Center) {
        // As high as the other rows' buttons.
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth().height(32.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton("minus", stringResource(R.string.row_action_entity, stringResource(R.string.control_lower), name), -temperature.step)
            Text(
                "$text°",
                Modifier.widthIn(min = 44.dp).semantics { contentDescription = "$label: $withUnit" },
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
            StepButton("plus", stringResource(R.string.row_action_entity, stringResource(R.string.control_raise), name), temperature.step)
        }
    }
}
