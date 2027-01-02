package io.github.kopecmi8.hasstiles.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.double
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

    /** [value] wasn't sent after all, as when Home Assistant can't be reached. */
    fun refused(value: Double) {
        if (pending == value && !unsent) clear()
    }

    /** Home Assistant says it is set to [target] now: the answer to what was sent, or to something sent before it. */
    fun answered(target: Double?) {
        when {
            // Turned off meanwhile, or set to a range: there is nothing to set.
            target == null -> clear()
            dragging || unsent -> Unit
            pending?.let { abs(it - target) < 0.01 } == true -> clear()
        }
    }

    fun clear() {
        pending = null
        unsent = false
    }
}

/**
 * The [TargetValue] of something set to [target] now, null while it can't be set. [onSet] gets the value
 * to send and what to call with whether it went through; also when what shows it goes (the sheet is closed
 * right after a tap), so that the tap isn't lost. One still being dragged then is not sent, as it wasn't
 * picked yet.
 */
@Composable
internal fun rememberTargetValue(target: Double?, onSet: (Double, onDone: (Boolean) -> Unit) -> Unit): TargetValue {
    val value = remember { TargetValue() }
    val scope = rememberCoroutineScope()
    val latestOnSet by rememberUpdatedState(onSet)
    fun send() {
        val picked = value.take() ?: return
        latestOnSet(picked) { ok -> if (!ok) scope.launch { value.refused(picked) } }
    }
    LaunchedEffect(target) { value.answered(target) }
    LaunchedEffect(value.pending, value.dragging) {
        if (value.pending == null || value.dragging) return@LaunchedEffect
        delay(SETTLE_MILLIS)
        send()
        delay(UNCONFIRMED_MILLIS) // no answer: show what HA says again
        value.clear()
    }
    DisposableEffect(Unit) { onDispose { if (!value.dragging) send() } }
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

/** How long after the last tap a row goes on showing the temperature set by it. */
internal const val PICKED_MILLIS = 2_500L

/** What a thermostat's − and + in its row work with ([RowThermostat]). */
internal class ThermostatSteps(val temperature: TargetTemperature, val target: Double, val value: TargetValue, private val touched: MutableIntState) {
    val shown: Double get() = value.pending ?: target

    /** Whether the row is to show [shown]: while it is being picked and a moment after. */
    val picking: Boolean get() = touched.intValue > 0 || value.pending != null

    val withUnit: String get() = temperature.withUnit(temperature.format(shown))

    fun after(from: Double, by: Double): Double = snapToStep(from + by, temperature.step, temperature.range)

    fun step(by: Double) {
        // From what is picked by now: a second tap may come before this is drawn again.
        value.pick(after(shown, by))
        touched.intValue++
    }
}

/** The [ThermostatSteps] of [s]; null for one that is off or has no single temperature set: its controls have the rest. */
@Composable
internal fun rememberThermostatSteps(s: EntityState, onSet: (Double, onDone: (Boolean) -> Unit) -> Unit): ThermostatSteps? {
    val temperature = TargetTemperature(s)
    val target = temperature.target.takeUnless { s.state in setOf("off", "unavailable", "unknown") }
    // Kept while there is nothing to set, so that turning off doesn't count as closing the sheet.
    val value = rememberTargetValue(target, onSet)
    val touched = remember { mutableIntStateOf(0) }
    LaunchedEffect(touched.intValue) {
        if (touched.intValue == 0) return@LaunchedEffect
        delay(PICKED_MILLIS)
        touched.intValue = 0
    }
    return target?.let { ThermostatSteps(temperature, it, value, touched) }
}

/**
 * A thermostat's − and + at the end of its row in a group's sheet, which look like the others' button
 * ([RowButton]). The temperature they set shows under the name, and only while they are used.
 */
@Composable
internal fun RowThermostat(name: String, steps: ThermostatSteps) {
    val haptics = LocalHapticFeedback.current

    @Composable
    fun StepButton(icon: String, label: Int, by: Double) {
        val description = stringResource(R.string.row_action_entity, stringResource(label), name)
        val after = steps.after(steps.shown, by)
        FilledTonalButton(
            onClick = {
                steps.step(by)
                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            },
            enabled = if (by > 0) after > steps.shown else after < steps.shown,
            modifier = Modifier
                .height(32.dp)
                .semantics {
                    contentDescription = description
                    stateDescription = steps.withUnit
                },
            contentPadding = PaddingValues(horizontal = 14.dp),
        ) { MdiIcon(icon, contentDescription = null, size = 18.dp) }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StepButton("minus", R.string.control_lower, -steps.temperature.step)
        StepButton("plus", R.string.control_raise, steps.temperature.step)
    }
}
