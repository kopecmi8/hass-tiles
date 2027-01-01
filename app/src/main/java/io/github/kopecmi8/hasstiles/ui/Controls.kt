package io.github.kopecmi8.hasstiles.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.MowerFeature
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.VacuumFeature
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.data.double
import io.github.kopecmi8.hasstiles.data.int
import io.github.kopecmi8.hasstiles.data.intList
import io.github.kopecmi8.hasstiles.data.string
import io.github.kopecmi8.hasstiles.ha.BatteryEntities
import io.github.kopecmi8.hasstiles.ha.HaCommands
import io.github.kopecmi8.hasstiles.ha.HaRegistry
import io.github.kopecmi8.hasstiles.ha.VacuumAreas
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import io.github.kopecmi8.hasstiles.widget.Glass
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

// The color picked for the item ([WidgetItem.color]), `picked` in the controls below, takes the place of the
// entity's own there, as on its tile. What has a color by its meaning keeps it: a thermostat's modes, a light's
// colors to choose from, gray for what is off.

/** Below this contrast a text is too hard to read; the app's yellow, orange and cyan are, with white. */
private const val MIN_CONTRAST = 2.5

/** The color of a text or an icon on a shape filled with [fill]: white, or dark where white is hard to read. */
internal fun contentOn(fill: Color): Color =
    if (ColorUtils.calculateContrast(Color.White.toArgb(), fill.toArgb()) >= MIN_CONTRAST) Color.White else Color(Glass.iconOn(fill.toArgb()))

/** This color for a text on the sheet: closer to the usual text's where it is hard to read, like yellow in the light theme. */
@Composable
internal fun Color.asText(): Color {
    val surface = MaterialTheme.colorScheme.surface.toArgb()
    val text = MaterialTheme.colorScheme.onSurface
    if (ColorUtils.calculateContrast(toArgb(), surface) >= MIN_CONTRAST) return this
    return (1..10).map { lerp(this, text, it / 10f) }.first { ColorUtils.calculateContrast(it.toArgb(), surface) >= 3 }
}

private typealias Call = (domain: String, service: String, data: JsonObject) -> Unit

private fun JsonObject.strings(key: String): List<String> =
    (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()

// ---- thermostat ----

private fun climateColor(mode: String): Color = Color(
    when (mode) {
        "heat" -> EntityPresenter.DEEP_ORANGE
        "cool" -> EntityPresenter.BLUE
        "heat_cool", "auto" -> EntityPresenter.GREEN
        "dry" -> EntityPresenter.AMBER
        "fan_only" -> EntityPresenter.CYAN
        else -> EntityPresenter.GRAY
    }
)

private fun modeIcon(mode: String) = when (mode) {
    "off" -> "power"
    "heat" -> "fire"
    "cool" -> "snowflake"
    "heat_cool" -> "sun-snowflake-variant"
    "auto" -> "thermostat-auto"
    "dry" -> "water-percent"
    "fan_only" -> "fan"
    else -> "thermostat"
}

/** 270° dial, open at the bottom, like Home Assistant's thermostat and humidifier cards. */
private const val DIAL_START = 135f
private const val DIAL_SWEEP = 270f

/**
 * What a thermostat or a humidifier is set to: a dial to drag, with what it does now and what it
 * measures inside, and buttons to step by. [onSet] gets the value once the user settles on one;
 * until Home Assistant confirms it, the dial keeps showing it. With no [target] there is only the dial.
 */
@Composable
private fun TargetDial(
    label: String,
    /** What it does now, and its state, shown in place of the number when there is no [target]. */
    status: String,
    state: String,
    target: Double?,
    range: ClosedFloatingPointRange<Double>,
    step: Double,
    color: Color,
    /** The number as it is shown, without its unit. */
    format: (Double) -> String,
    /** A formatted number with its unit, for a screen reader. */
    withUnit: (String) -> String,
    /** The unit, small after the large number. */
    unit: String,
    /** What it measures now, with its unit. */
    current: String?,
    currentIcon: String,
    /** Fills the ring from the value up: it works towards lower values, as a dehumidifier does. */
    fromEnd: Boolean = false,
    onSet: (Double) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val min = range.start
    val max = range.endInclusive

    // What the user picked but Home Assistant hasn't confirmed yet.
    var pending by remember { mutableStateOf<Double?>(null) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(target) { if (!dragging) pending = null }
    LaunchedEffect(pending, dragging) {
        val value = pending ?: return@LaunchedEffect
        if (dragging) return@LaunchedEffect
        delay(600) // a few quick taps on + become one call
        onSet(value)
        delay(5_000) // no answer: show what HA says again
        pending = null
    }
    val shown = pending ?: target
    // The drag outlives recompositions, so it has to ask what is shown by now.
    val latestShown by rememberUpdatedState(shown)

    fun snap(value: Double) = ((value / step).roundToInt() * step).coerceIn(min, max)
    fun pick(value: Double) {
        if (value != latestShown) {
            pending = value
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }

    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(240.dp)
                .semantics {
                    contentDescription = label
                    stateDescription = shown?.let { withUnit(format(it)) } ?: state
                }
                .pointerInput(target != null, min, max, step) {
                    if (target == null) return@pointerInput
                    val stroke = 22.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val radius = size.width / 2f - stroke / 2 - 6.dp.toPx()
                        // Only touches on the ring move the value; the rest can drag the sheet.
                        if (abs((down.position - center).getDistance() - radius) > 36.dp.toPx()) return@awaitEachGesture
                        down.consume()
                        fun valueAt(position: Offset): Double {
                            val d = position - center
                            val degrees = Math.toDegrees(atan2(d.y, d.x).toDouble())
                            var rel = (degrees - DIAL_START + 720) % 360
                            if (rel > DIAL_SWEEP) rel = if (rel < (DIAL_SWEEP + 360) / 2) DIAL_SWEEP.toDouble() else 0.0
                            return snap(min + rel / DIAL_SWEEP * (max - min))
                        }
                        dragging = true
                        try {
                            pick(valueAt(down.position))
                            drag(down.id) { change ->
                                pick(valueAt(change.position))
                                change.consume()
                            }
                        } finally {
                            dragging = false
                        }
                    }
                },
        ) {
            val track = color.copy(alpha = 0.18f)
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 22.dp.toPx()
                val inset = stroke / 2 + 6.dp.toPx()
                val arc = Size(size.width - 2 * inset, size.height - 2 * inset)
                val topLeft = Offset(inset, inset)
                drawArc(track, DIAL_START, DIAL_SWEEP, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
                if (shown != null) {
                    val fraction = ((shown - min) / (max - min)).toFloat().coerceIn(0f, 1f)
                    val from = if (fromEnd) fraction else 0f
                    val filled = if (fromEnd) 1 - fraction else fraction
                    drawArc(
                        color, DIAL_START + DIAL_SWEEP * from, DIAL_SWEEP * filled, false, topLeft, arc,
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                    val angle = Math.toRadians((DIAL_START + DIAL_SWEEP * fraction).toDouble())
                    val r = arc.width / 2
                    val knob = Offset(center.x + r * cos(angle).toFloat(), center.y + r * sin(angle).toFloat())
                    drawCircle(Color.White, radius = stroke * 0.36f, center = knob)
                }
            }
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(status, style = MaterialTheme.typography.titleMedium, color = color.asText())
                if (shown != null) {
                    val text = format(shown)
                    val split = text.indexOfFirst { !it.isDigit() && it != '-' }.takeIf { it > 0 } ?: text.length
                    Text(
                        buildAnnotatedString {
                            append(text.substring(0, split))
                            withStyle(SpanStyle(fontSize = MaterialTheme.typography.headlineSmall.fontSize)) {
                                append(text.substring(split))
                                append(unit)
                            }
                        },
                        style = MaterialTheme.typography.displayLarge,
                    )
                } else {
                    Text(state, style = MaterialTheme.typography.headlineMedium)
                }
                if (current != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MdiIcon(currentIcon, null, size = 18.dp, tint = color)
                        Text(current, style = MaterialTheme.typography.titleMedium, color = color.asText())
                    }
                }
            }
        }
    }

    if (target != null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            OutlinedIconButton(onClick = { pick(snap((shown ?: target) - step)) }, modifier = Modifier.size(56.dp)) {
                MdiIcon("minus", stringResource(R.string.control_lower))
            }
            Spacer(Modifier.width(32.dp))
            OutlinedIconButton(onClick = { pick(snap((shown ?: target) + step)) }, modifier = Modifier.size(56.dp)) {
                MdiIcon("plus", stringResource(R.string.control_raise))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThermostatControl(s: EntityState, picked: Color?, call: Call) {
    val context = LocalContext.current
    val a = s.attributes
    val min = a.double("min_temp") ?: 7.0
    val step = a.double("target_temp_step")?.takeIf { it > 0 } ?: 0.5
    TargetDial(
        label = stringResource(R.string.control_target_temperature),
        status = EntityPresenter.translate(context, a.string("hvac_action") ?: s.state),
        state = EntityPresenter.translate(context, s.state),
        target = a.double("temperature"),
        range = min..(a.double("max_temp") ?: 35.0).coerceAtLeast(min + 1),
        step = step,
        color = picked?.takeIf { s.state != "off" } ?: climateColor(s.state),
        format = { if (step < 1) String.format(Locale.getDefault(), "%.1f", it) else it.roundToInt().toString() },
        withUnit = { EntityPresenter.temperature(it, s) },
        unit = s.temperatureUnit ?: "°",
        current = a.double("current_temperature")?.let { EntityPresenter.temperature(it, s) },
        currentIcon = "thermometer",
    ) { call("climate", "set_temperature", buildJsonObject { put("temperature", it) }) }

    val modes = a.strings("hvac_modes")
    if (modes.size > 1) {
        Spacer(Modifier.height(16.dp))
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            modes.forEach { mode ->
                FilterChip(
                    selected = s.state == mode,
                    onClick = { call("climate", "set_hvac_mode", buildJsonObject { put("hvac_mode", mode) }) },
                    label = { Text(EntityPresenter.translate(context, mode)) },
                    leadingIcon = { MdiIcon(modeIcon(mode), null, size = 18.dp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = climateColor(mode).copy(alpha = 0.2f),
                        selectedLeadingIconColor = climateColor(mode),
                    ),
                )
            }
        }
    }
}

// ---- humidifier ----

private fun humidifierModeIcon(mode: String) = when (mode) {
    "auto" -> "refresh-auto"
    "away" -> "account-arrow-right"
    "baby" -> "baby-carriage"
    "boost" -> "rocket-launch"
    "comfort" -> "sofa"
    "eco" -> "leaf"
    "home" -> "home"
    "normal" -> "water-percent"
    "sleep" -> "power-sleep"
    else -> "circle-medium"
}

/**
 * Like Home Assistant's humidifier dialog: the target humidity on a dial, with what it does and the
 * humidity it measures, and its modes. As there, both can be set while it is off.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HumidifierControl(s: EntityState, picked: Color?, call: Call) {
    val context = LocalContext.current
    val a = s.attributes
    val color = if (s.state == "on") picked ?: Color(EntityPresenter.BLUE) else Color(EntityPresenter.GRAY)
    val min = a.double("min_humidity") ?: 0.0
    TargetDial(
        label = stringResource(R.string.control_target_humidity),
        status = EntityPresenter.humidifierWord(EntityPresenter.humidifierAction(s) ?: s.state, context::getString),
        state = EntityPresenter.translate(context, s.state),
        target = a.double("humidity"),
        range = min..(a.double("max_humidity") ?: 100.0).coerceAtLeast(min + 1),
        // Home Assistant takes whole percents only.
        step = (a.double("target_humidity_step") ?: 1.0).coerceAtLeast(1.0),
        color = color,
        format = { it.roundToInt().toString() },
        withUnit = { "$it %" },
        unit = " %",
        current = a.double("current_humidity")?.let { "${EntityPresenter.formatNumber(it)} %" },
        currentIcon = "water-percent",
        fromEnd = s.deviceClass == "dehumidifier",
    ) { call("humidifier", "set_humidity", buildJsonObject { put("humidity", it.roundToInt()) }) }

    val modes = a.strings("available_modes")
    if (modes.isNotEmpty()) {
        Spacer(Modifier.height(16.dp))
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            modes.forEach { mode ->
                FilterChip(
                    selected = a.string("mode") == mode,
                    onClick = { call("humidifier", "set_mode", buildJsonObject { put("mode", mode) }) },
                    label = { Text(EntityPresenter.humidifierWord(mode, context::getString)) },
                    leadingIcon = { MdiIcon(humidifierModeIcon(mode), null, size = 18.dp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = color.copy(alpha = 0.2f),
                        selectedLeadingIconColor = color,
                    ),
                )
            }
        }
    }
}

// ---- sliders ----

/**
 * A slider that shows Home Assistant's [value], follows the finger while dragging and sends the
 * result once on release; it keeps showing the picked value until HA reports back.
 */
@Composable
private fun ValueSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: (Float) -> String,
    color: Color = MaterialTheme.colorScheme.primary,
    onCommit: (Float) -> Unit,
) {
    var local by remember { mutableStateOf<Float?>(null) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(value) { if (!dragging) local = null }
    LaunchedEffect(local, dragging) {
        if (!dragging && local != null) {
            delay(5_000)
            local = null
        }
    }
    val shown = local ?: value
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(valueText(shown), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = shown.coerceIn(range),
            onValueChange = {
                dragging = true
                local = it
            },
            onValueChangeFinished = {
                dragging = false
                local?.let(onCommit)
            },
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = color, activeTrackColor = color),
        )
    }
}

// ---- light ----

private val PRESET_COLORS = listOf(
    intArrayOf(255, 59, 48), intArrayOf(255, 149, 0), intArrayOf(255, 204, 0), intArrayOf(52, 199, 89),
    intArrayOf(0, 199, 190), intArrayOf(0, 122, 255), intArrayOf(175, 82, 222), intArrayOf(255, 45, 85),
)

@Composable
fun LightControl(s: EntityState, picked: Color?, call: Call) {
    val a = s.attributes
    val modes = a.strings("supported_color_modes")
    val dimmable = modes.any { it != "onoff" }
    val on = s.state == "on"
    val rgb = a.intList("rgb_color")
    val accent = picked ?: rgb?.takeIf { it.size == 3 && it.min() <= 200 }?.let { Color(it[0], it[1], it[2]) }
        ?: Color(EntityPresenter.AMBER)

    if (dimmable) {
        val brightness = if (on) ((a.int("brightness") ?: 0) / 2.55f) else 0f
        ValueSlider(
            stringResource(R.string.control_brightness), brightness, 1f..100f, { "${it.roundToInt()} %" }, accent,
        ) { call("light", "turn_on", buildJsonObject { put("brightness_pct", it.roundToInt()) }) }
    }
    if ("color_temp" in modes) {
        val minK = (a.int("min_color_temp_kelvin") ?: 2000).toFloat()
        val maxK = (a.int("max_color_temp_kelvin") ?: 6500).toFloat().coerceAtLeast(minK + 100)
        val kelvin = (a.int("color_temp_kelvin") ?: ((minK + maxK) / 2).roundToInt()).toFloat()
        ValueSlider(
            stringResource(R.string.control_color_temp), kelvin, minK..maxK, { "${(it / 50).roundToInt() * 50} K" }, accent,
        ) { call("light", "turn_on", buildJsonObject { put("color_temp_kelvin", (it / 50).roundToInt() * 50) }) }
    }
    if (modes.any { it in setOf("hs", "xy", "rgb", "rgbw", "rgbww") }) {
        Text(stringResource(R.string.control_color), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            PRESET_COLORS.forEach { c ->
                val selected = on && rgb != null && rgb.size == 3 && (0..2).all { abs(rgb[it] - c[it]) < 40 }
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(c[0], c[1], c[2]))
                        .border(if (selected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                        .clickable {
                            call("light", "turn_on", buildJsonObject { putJsonArray("rgb_color") { c.forEach { add(JsonPrimitive(it)) } } })
                        },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ---- fan ----

@Composable
fun FanControl(s: EntityState, picked: Color?, call: Call) {
    val pct = s.attributes.int("percentage") ?: return
    ValueSlider(
        stringResource(R.string.control_speed), if (s.state == "on") pct.toFloat() else 0f, 0f..100f, { "${it.roundToInt()} %" },
        picked ?: Color(EntityPresenter.CYAN),
    ) { call("fan", "set_percentage", buildJsonObject { put("percentage", it.roundToInt()) }) }
}

// ---- cover ----

@Composable
fun CoverControl(s: EntityState, picked: Color?, call: Call) {
    val features = s.attributes.int("supported_features") ?: 0
    val color = picked ?: Color(EntityPresenter.PURPLE)
    if (features and 4 != 0) {
        val position = (s.attributes.int("current_position") ?: 0).toFloat()
        ValueSlider(stringResource(R.string.control_position), position, 0f..100f, { "${it.roundToInt()} %" }, color) {
            call("cover", "set_cover_position", buildJsonObject { put("position", it.roundToInt()) })
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (features and 1 != 0) CoverButton("arrow-up", R.string.control_open) { call("cover", "open_cover", JsonObject(emptyMap())) }
        if (features and 8 != 0) CoverButton("stop", R.string.control_stop) { call("cover", "stop_cover", JsonObject(emptyMap())) }
        if (features and 2 != 0) CoverButton("arrow-down", R.string.control_close) { call("cover", "close_cover", JsonObject(emptyMap())) }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.CoverButton(
    icon: String,
    label: Int,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    // Narrower padding than the default, so three of them fit labels like "Zastavit" side by side.
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.weight(1f),
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        MdiIcon(icon, null, size = 18.dp)
        Spacer(Modifier.width(6.dp))
        Text(stringResource(label), maxLines = 1)
    }
}

// ---- valve ----

/**
 * A valve (water, gas, heating zone), like Home Assistant's valve dialog: its state in a big
 * circle, the position if it reports one, and open / stop / close as far as it supports them.
 * Opening what's already open, or closing what's closed, is off.
 */
@Composable
fun ValveControl(s: EntityState, picked: Color?, call: Call) {
    val features = s.attributes.int("supported_features") ?: 0
    val color = picked ?: Color(EntityPresenter.BLUE)
    val position = s.attributes.int("current_position")
    val moving = s.state == "opening" || s.state == "closing"
    val open = s.state != "closed"

    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(112.dp).clip(CircleShape)
                .background(if (open) color.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            MdiIcon(
                if (open) "valve-open" else "valve-closed", null, size = 56.dp,
                tint = if (open) color else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (features and 4 != 0) {
        ValueSlider(stringResource(R.string.control_position), (position ?: 0).toFloat(), 0f..100f, { "${it.roundToInt()} %" }, color) {
            call("valve", "set_valve_position", buildJsonObject { put("position", it.roundToInt()) })
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val fullyOpen = if (position != null) position >= 100 else s.state == "open"
        val fullyClosed = s.state == "closed"
        if (features and 1 != 0) {
            CoverButton("valve-open", R.string.control_open, enabled = moving || !fullyOpen) {
                call("valve", "open_valve", JsonObject(emptyMap()))
            }
        }
        if (features and 8 != 0) {
            CoverButton("stop", R.string.control_stop, enabled = moving) { call("valve", "stop_valve", JsonObject(emptyMap())) }
        }
        if (features and 2 != 0) {
            CoverButton("valve-closed", R.string.control_close, enabled = moving || !fullyClosed) {
                call("valve", "close_valve", JsonObject(emptyMap()))
            }
        }
    }
}

// ---- lock, scenes and buttons ----

@Composable
fun LockControl(s: EntityState, call: Call) {
    val locked = s.state == "locked"
    FilledTonalButton(
        onClick = { call("lock", EntityPresenter.lockService(s), JsonObject(emptyMap())) },
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    ) {
        MdiIcon(if (locked) "lock-open-variant" else "lock", null, size = 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (locked) R.string.control_unlock else R.string.control_lock))
    }
}

@Composable
fun RunControl(s: EntityState, call: Call) {
    val (service, label) = when (s.domain) {
        "scene" -> "turn_on" to R.string.control_activate
        "script" -> "turn_on" to R.string.control_run
        else -> "press" to R.string.control_press
    }
    FilledTonalButton(
        onClick = { call(s.domain, service, JsonObject(emptyMap())) },
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    ) { Text(stringResource(label)) }
}

// ---- media ----

@Composable
fun MediaControl(s: EntityState, picked: Color?, call: Call) {
    val none = JsonObject(emptyMap())
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        OutlinedIconButton(onClick = { call("media_player", "media_previous_track", none) }) {
            MdiIcon("skip-previous", stringResource(R.string.control_previous))
        }
        OutlinedIconButton(onClick = { call("media_player", "media_play_pause", none) }, modifier = Modifier.size(56.dp)) {
            MdiIcon(if (s.state == "playing") "pause" else "play", stringResource(R.string.control_play_pause))
        }
        OutlinedIconButton(onClick = { call("media_player", "media_next_track", none) }) {
            MdiIcon("skip-next", stringResource(R.string.control_next))
        }
    }
    s.attributes.double("volume_level")?.let { volume ->
        ValueSlider(stringResource(R.string.control_volume), (volume * 100).toFloat(), 0f..100f, { "${it.roundToInt()} %" }, picked ?: MaterialTheme.colorScheme.primary) {
            call("media_player", "volume_set", buildJsonObject { put("volume_level", it / 100.0) })
        }
    }
}

// ---- vacuum ----

/**
 * Like Home Assistant's vacuum dialog: the status with the battery, a row of commands the vacuum
 * supports (start / pause, stop, return home, locate, spot clean), its fan speeds and the areas it
 * can clean.
 */
@Composable
fun VacuumControl(s: EntityState, item: WidgetItem, name: String, picked: Color?, call: Call) {
    val context = LocalContext.current
    val a = s.attributes
    val features = a.int("supported_features") ?: 0
    fun has(bit: Int) = features and bit != 0
    val unavailable = s.state == "unavailable"
    val cleaning = s.state in setOf("cleaning", "on")
    val paused = s.state == "paused"
    // Paused shows in color too: it's out of its dock, partway through cleaning.
    val active = cleaning || paused || s.state == "returning"
    val color = picked ?: Color(EntityPresenter.TEAL)
    val none = JsonObject(emptyMap())

    val status = a.string("status")?.takeIf { has(VacuumFeature.STATUS) }
        ?: EntityPresenter.translate(context, s.state)
    RobotStatus(s, "robot-vacuum", status, active, paused, color, picked ?: Color(EntityPresenter.RED))

    // Old vacuums without START or STATE only know start_pause, which HA shows as one button.
    val legacy = !has(VacuumFeature.STATE) && !has(VacuumFeature.START)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        if (has(VacuumFeature.START) || has(VacuumFeature.PAUSE)) {
            val pause = cleaning && has(VacuumFeature.PAUSE)
            RobotButton(
                icon = when { legacy -> "play-pause"; pause -> "pause"; else -> "play" },
                label = when {
                    legacy -> R.string.control_start_pause
                    pause -> R.string.control_pause
                    paused -> R.string.control_resume
                    else -> R.string.control_start
                },
                // Cleaning without pause support: stop or send it home instead.
                enabled = !unavailable && (legacy || pause || !cleaning),
                color = color,
            ) {
                call("vacuum", when { legacy -> "start_pause"; pause -> "pause"; else -> "start" }, none)
            }
        }
        if (has(VacuumFeature.STOP)) {
            // Off when paused too (unlike HA): it isn't moving, and resume or return home is what's left.
            RobotButton("stop", R.string.control_stop, !unavailable && s.state !in setOf("docked", "off", "idle", "paused"), color) {
                call("vacuum", "stop", none)
            }
        }
        if (has(VacuumFeature.RETURN_HOME)) {
            // Unlike HA, also off when docked: it's home already.
            RobotButton("home-import-outline", R.string.control_return_home, !unavailable && s.state !in setOf("returning", "docked"), color) {
                call("vacuum", "return_to_base", none)
            }
        }
        if (has(VacuumFeature.LOCATE)) {
            RobotButton("map-marker", R.string.control_locate, !unavailable, color) { call("vacuum", "locate", none) }
        }
        if (has(VacuumFeature.CLEAN_SPOT)) {
            RobotButton("target-variant", R.string.control_clean_spot, !unavailable, color) { call("vacuum", "clean_spot", none) }
        }
    }

    val speeds = a.strings("fan_speed_list")
    if (has(VacuumFeature.FAN_SPEED) && speeds.isNotEmpty()) {
        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.control_fan_speed), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        val current = a.string("fan_speed")
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            speeds.forEach { speed ->
                FilterChip(
                    selected = speed == current,
                    enabled = !unavailable,
                    onClick = { call("vacuum", "set_fan_speed", buildJsonObject { put("fan_speed", speed) }) },
                    label = { Text(speedLabel(speed)) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = color.copy(alpha = 0.2f)),
                )
            }
        }
    }
    if (has(VacuumFeature.CLEAN_AREA)) {
        Spacer(Modifier.height(20.dp))
        VacuumAreasSection(item, name, color)
    }
}

/** The data for `vacuum.clean_area`: the areas in the order picked, which HA passes on to the vacuum. */
internal fun cleanAreaData(areaIds: List<String>): JsonObject = buildJsonObject {
    putJsonArray("cleaning_area_id") { areaIds.forEach { add(JsonPrimitive(it)) } }
}

/** [picked] after a tap on [areaId]: picked last, or no longer picked. */
internal fun togglePicked(picked: List<String>, areaId: String): List<String> =
    if (areaId in picked) picked - areaId else picked + areaId

/**
 * Cleaning by area, as in Home Assistant's "Clean areas" view: the areas the vacuum's segments are
 * matched to in HA, picked in the order to clean them, and a button that sends it off. The areas
 * are read from the registries when the sheet opens (it closes once left, so the next time reads
 * them again); until then only the heading shows.
 */
@Composable
private fun VacuumAreasSection(item: WidgetItem, name: String, color: Color) {
    val entityId = item.entityId
    val context = LocalContext.current
    val confirmations = LocalConfirmations.current
    // null while loading; failed when HA couldn't be asked.
    var areas by remember(entityId) { mutableStateOf<VacuumAreas?>(null) }
    var failed by remember(entityId) { mutableStateOf(false) }
    // Kept over rotation; HA's area ids, in the order picked.
    var picked by rememberSaveable(entityId) { mutableStateOf(listOf<String>()) }
    var sending by remember(entityId) { mutableStateOf(false) }
    LaunchedEffect(entityId) {
        val result = HaRegistry.vacuumAreas(Settings.server(context), entityId)
        if (result == null) {
            failed = true
        } else {
            areas = result
            // After a rotation, what's no longer mapped can't be cleaned.
            picked = picked.filter { id -> result.mapped.any { it.id == id } }
        }
    }

    Text(stringResource(R.string.control_clean_areas), style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(8.dp))
    val loaded = areas
    val hint = MaterialTheme.typography.bodySmall
    val hintColor = MaterialTheme.colorScheme.onSurfaceVariant
    when {
        failed -> Text(stringResource(R.string.control_clean_areas_failed), style = hint, color = hintColor)
        loaded == null -> Unit
        !loaded.configured || loaded.mapped.isEmpty() ->
            Text(stringResource(R.string.control_clean_areas_not_set_up), style = hint, color = hintColor)
        else -> {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                loaded.mapped.forEach { area ->
                    val order = picked.indexOf(area.id)
                    FilterChip(
                        selected = order >= 0,
                        onClick = { picked = togglePicked(picked, area.id) },
                        label = { Text(area.name) },
                        leadingIcon = {
                            if (order >= 0) {
                                // The order it will be cleaned in, as HA's view numbers them.
                                Box(
                                    Modifier.size(18.dp).clip(CircleShape).background(color),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("${order + 1}", style = MaterialTheme.typography.labelSmall, color = contentOn(color))
                                }
                            } else {
                                MdiIcon(area.icon ?: "texture-box", null, size = 18.dp)
                            }
                        },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = color.copy(alpha = 0.2f)),
                    )
                }
            }
            if (loaded.mapped.size > 1) {
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.control_clean_areas_order), style = hint, color = hintColor)
            }
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(
                onClick = {
                    val sent = picked
                    sending = true
                    confirmations.run(item, Trigger(name, listOf(entityId), "vacuum", "clean_area", cleanAreaData(sent))) { ok ->
                        withContext(Dispatchers.Main) {
                            sending = false
                            // Kept on failure, which has its message already, and when the user cancels: to try again.
                            if (ok) picked = picked - sent.toSet()
                        }
                    }
                },
                enabled = picked.isNotEmpty() && !sending,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = color.copy(alpha = 0.16f),
                    contentColor = color.asText(),
                ),
            ) {
                Text(
                    if (picked.isEmpty()) stringResource(R.string.control_clean_selected_none)
                    else stringResource(R.string.control_clean_selected, picked.size)
                )
            }
        }
    }
}

// ---- lawn mower ----

/**
 * Like Home Assistant's lawn mower dialog: the status with the battery and a row of commands the
 * mower supports (start / pause, stop, return home). They work as the vacuum's do.
 */
@Composable
fun MowerControl(s: EntityState, picked: Color?, call: Call) {
    val features = s.attributes.int("supported_features") ?: 0
    fun has(bit: Int) = features and bit != 0
    val mowing = s.state == "mowing"
    val paused = s.state == "paused"
    val color = picked ?: Color(EntityPresenter.GREEN)
    val none = JsonObject(emptyMap())

    RobotStatus(
        s, "robot-mower", EntityPresenter.translate(LocalContext.current, s.state),
        out = mowing || paused || s.state == "returning", paused = paused, outColor = color,
        errorColor = picked ?: Color(EntityPresenter.RED),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        if (has(MowerFeature.START_MOWING) || has(MowerFeature.PAUSE)) {
            val pause = mowing && has(MowerFeature.PAUSE)
            RobotButton(
                icon = if (pause) "pause" else "play",
                label = when {
                    pause -> R.string.control_pause
                    paused -> R.string.control_resume
                    else -> R.string.control_start
                },
                enabled = pause || (has(MowerFeature.START_MOWING) && !mowing),
                color = color,
            ) {
                call("lawn_mower", if (pause) "pause" else "start_mowing", none)
            }
        }
        if (has(MowerFeature.STOP)) {
            RobotButton("stop", R.string.control_stop, s.state !in setOf("docked", "idle", "paused"), color) {
                call("lawn_mower", "stop", none)
            }
        }
        if (has(MowerFeature.DOCK)) {
            RobotButton("home-import-outline", R.string.control_return_home, s.state !in setOf("returning", "docked"), color) {
                call("lawn_mower", "dock", none)
            }
        }
    }
}

// ---- robots: vacuums and mowers ----

/** A robot's large icon, in [outColor] while it is [out] and [errorColor] in an error, with [status] and the battery under it. */
@Composable
private fun RobotStatus(s: EntityState, icon: String, status: String, out: Boolean, paused: Boolean, outColor: Color, errorColor: Color) {
    val error = s.state == "error"
    val active = out || error
    val color = if (error) errorColor else outColor
    val battery = robotBattery(s)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(112.dp)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(if (active) color.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                MdiIcon(icon, null, size = 60.dp, tint = if (active) color else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (paused) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(3.dp)
                        .clip(CircleShape)
                        .background(color),
                    contentAlignment = Alignment.Center,
                ) {
                    MdiIcon("pause", null, size = 20.dp, tint = contentOn(color))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(status, style = MaterialTheme.typography.headlineSmall, color = if (active) color.asText() else Color.Unspecified)
        Spacer(Modifier.height(4.dp))
        // Its room is there before it loads, so that the buttons don't move under a finger.
        Row(Modifier.heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            if (battery != null) {
                MdiIcon(batteryIcon(battery.level, battery.charging), null, size = 18.dp,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Text("${battery.level} %", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Spacer(Modifier.height(20.dp))
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.RobotButton(
    icon: String, label: Int, enabled: Boolean, color: Color, onClick: () -> Unit,
) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(56.dp),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = color.copy(alpha = 0.16f),
                contentColor = color.asText(),
            ),
        ) {
            MdiIcon(icon, stringResource(label), size = 26.dp, tint = LocalContentColor.current)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(label),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        )
    }
}

/** Fan speeds come as the integration's raw values: "super_silent" reads "Super silent". */
private fun speedLabel(speed: String): String =
    speed.replace('_', ' ').replaceFirstChar { it.uppercase() }

private data class Battery(val level: Int, val charging: Boolean)

/**
 * A robot's battery: a vacuum's old battery_level attribute, or (newer integrations) the battery sensor
 * of the same device. That one is seldom on a widget, so nothing keeps its state up to date: it is
 * fetched when the sheet opens and when the robot's state changes. Null until then.
 */
@Composable
private fun robotBattery(s: EntityState): Battery? {
    s.attributes.int("battery_level")?.let { level ->
        return Battery(level, s.attributes.string("battery_icon")?.contains("charging") == true)
    }
    val context = LocalContext.current
    val states by StateRepository.states.collectAsState()
    var found by remember(s.entityId) { mutableStateOf<BatteryEntities?>(null) }
    LaunchedEffect(s.entityId, s.state) {
        val battery = found
            ?: withContext(Dispatchers.IO) { HaRegistry.batteryEntities(Settings.server(context), s.entityId) }
            ?: return@LaunchedEffect
        listOfNotNull(battery.level, battery.charging).forEach { HaCommands.refresh(context, it) }
        found = battery
    }
    val level = found?.level?.let(states::get)?.state?.toDoubleOrNull()?.roundToInt() ?: return null
    return Battery(level, found?.charging?.let(states::get)?.state == "on")
}

private fun batteryIcon(level: Int, charging: Boolean): String {
    val tens = (level.coerceIn(0, 100) / 10) * 10
    return when {
        charging -> if (tens >= 100) "battery-charging-100" else if (tens < 10) "battery-charging-outline" else "battery-charging-$tens"
        tens >= 100 -> "battery"
        tens < 10 -> "battery-outline"
        else -> "battery-$tens"
    }
}
