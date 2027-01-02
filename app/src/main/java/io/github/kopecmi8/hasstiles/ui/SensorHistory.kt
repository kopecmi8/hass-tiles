package io.github.kopecmi8.hasstiles.ui

import android.content.Context
import android.icu.text.SimpleDateFormat
import android.text.format.DateFormat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.compose.cartesian.CartesianMeasuringContext
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.axis.Axis
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisGuidelineComponent
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.DefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.LineCartesianLayerMarkerTarget
import com.patrykandpatrick.vico.compose.cartesian.marker.rememberDefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.Insets
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.patrykandpatrick.vico.compose.common.component.ShapeComponent
import com.patrykandpatrick.vico.compose.common.component.rememberShapeComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.patrykandpatrick.vico.compose.common.data.ExtraStore
import com.patrykandpatrick.vico.compose.m3.common.rememberM3VicoTheme
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.data.string
import io.github.kopecmi8.hasstiles.ha.HaFailure
import io.github.kopecmi8.hasstiles.ha.HaHistory
import io.github.kopecmi8.hasstiles.ha.TokenRules
import io.github.kopecmi8.hasstiles.ha.HistoryPoint
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

private const val HOUR_MS = 3_600_000.0

/** The periods the graph offers, with the spacing of the time axis' labels in hours. */
internal enum class HistoryRange(val label: Int, val labelEveryHours: Int) {
    DAY(R.string.history_day, 6),
    WEEK(R.string.history_week, 24),
    MONTH(R.string.history_month, 24 * 7);

    /** Where the period up to [now] begins: on a whole hour or day, so the axis labels fall on round times. */
    fun start(now: Instant, zone: ZoneId): Instant = when (this) {
        DAY -> now.truncatedTo(ChronoUnit.HOURS).minus(24, ChronoUnit.HOURS)
        WEEK -> now.atZone(zone).toLocalDate().minusDays(6).atStartOfDay(zone).toInstant()
        MONTH -> now.atZone(zone).toLocalDate().minusDays(29).atStartOfDay(zone).toInstant()
    }
}

/** A history as far as it is loaded: [shown] stays the last one that arrived until the next does. */
internal class LoadedHistory<T : Any>(val shown: T?, val loading: Boolean, val failed: Boolean, val tokenRejected: Boolean) {
    /** What to say when there is nothing to draw. */
    val message: Int
        get() = when {
            tokenRejected -> R.string.history_token_rejected
            failed -> R.string.history_failed
            else -> R.string.history_empty
        }
}

/**
 * Loads [entityId]'s history for [range] with [load] and keeps the ranges already loaded. A new
 * [revision] means they may lack something: they are loaded again, quietly for the one on screen,
 * which stays when that fails.
 */
@Composable
internal fun <T : Any> rememberHistory(
    entityId: String,
    range: HistoryRange,
    revision: Any? = null,
    load: suspend () -> T,
): LoadedHistory<T> {
    val loadedRanges = remember(entityId, revision) { mutableStateMapOf<HistoryRange, T>() }
    var shown by remember(entityId) { mutableStateOf<Pair<HistoryRange, T>?>(null) }
    var loading by remember(entityId) { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var tokenRejected by remember { mutableStateOf(false) }

    LaunchedEffect(entityId, revision, range) {
        failed = false
        tokenRejected = false
        loadedRanges[range]?.let {
            shown = range to it
            loading = false
            return@LaunchedEffect
        }
        loading = shown?.first != range
        try {
            val history = load()
            loadedRanges[range] = history
            shown = range to history
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            tokenRejected = TokenRules.of(e) == HaFailure.TOKEN_REJECTED
            failed = tokenRejected || shown?.first != range
        }
        // Not when cancelled: another load is running by then.
        loading = false
    }
    return LoadedHistory(shown?.second, loading, failed, tokenRejected)
}

/** The choice of the period, the selected one tinted with the sensor's [color]. */
@Composable
internal fun HistoryRanges(range: HistoryRange, color: Color, onSelect: (HistoryRange) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HistoryRange.entries.forEach { r ->
            FilterChip(
                selected = r == range,
                onClick = { onSelect(r) },
                label = { Text(stringResource(r.label)) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = color.copy(alpha = 0.2f)),
            )
        }
    }
}

/** What the graph shows: [points] between [start] and [end]. */
private data class History(val range: HistoryRange, val start: Instant, val end: Instant, val points: List<HistoryPoint>)

/**
 * A numeric sensor's history over the last day, week or month, like the graph in Home
 * Assistant's more-info dialog, with its minimum, average and maximum.
 *
 * Switching the period keeps the graph in place until the new data arrives, then redraws it, so
 * the sheet doesn't change height; periods already loaded come back at once. [chosenColor] is the item's [WidgetItem.color].
 */
@Composable
fun SensorControl(s: EntityState, chosenColor: String? = null) {
    val context = LocalContext.current
    val unit = s.attributes.string("unit_of_measurement")
    val color = Color(EntityPresenter.present(context, WidgetItem(s.entityId, color = chosenColor), s).color)
    var range by rememberSaveable { mutableStateOf(HistoryRange.DAY) }
    val loaded = rememberHistory(s.entityId, range) { load(context, s, range) }
    val loading = loaded.loading

    HistoryRanges(range, color) { range = it }
    Spacer(Modifier.height(8.dp))

    val history = loaded.shown?.takeIf { it.points.size >= 2 && !loaded.failed }
    Box(Modifier.fillMaxWidth().height(CHART_HEIGHT.dp), contentAlignment = Alignment.Center) {
        when {
            history != null -> {
                val alpha by animateFloatAsState(if (loading) 0.35f else 1f, label = "chart alpha")
                Box(Modifier.alpha(alpha)) { HistoryChart(history, color, unit) }
                if (loading) CircularProgressIndicator(color = color)
            }
            loading -> CircularProgressIndicator(color = color)
            else -> HistoryMessage(stringResource(loaded.message))
        }
    }

    Spacer(Modifier.height(12.dp))
    Summary(history?.takeUnless { loading }, unit)
}

private const val CHART_HEIGHT = 220

@Composable
internal fun HistoryMessage(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Minimum, time-weighted average and maximum over the period; dashes until there is one. */
@Composable
private fun Summary(history: History?, unit: String?) {
    var min: Double? = null
    var max: Double? = null
    var average: Double? = null
    if (history != null) {
        val points = history.points
        min = points.minOf { it.min ?: it.value }
        max = points.maxOf { it.max ?: it.value }
        var weighted = 0.0
        var total = 0.0
        points.zipWithNext { a, b ->
            val span = (b.time - a.time).toDouble()
            weighted += a.value * span
            total += span
        }
        average = if (total > 0) weighted / total else points.map { it.value }.average()
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        SummaryValue(stringResource(R.string.history_min), min?.let { withUnit(it, unit) })
        SummaryValue(stringResource(R.string.history_average), average?.let { withUnit(it, unit) })
        SummaryValue(stringResource(R.string.history_max), max?.let { withUnit(it, unit) })
    }
}

@Composable
internal fun SummaryValue(label: String, value: String?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value ?: "–", style = MaterialTheme.typography.titleMedium)
    }
}

private fun withUnit(value: Double, unit: String?): String {
    val number = EntityPresenter.formatNumber(value)
    return if (unit.isNullOrBlank()) number else "$number $unit"
}

@Composable
private fun HistoryChart(history: History, color: Color, unit: String?) {
    val context = LocalContext.current
    val startMs = history.start.toEpochMilli()
    val modelProducer = remember { CartesianChartModelProducer() }

    // x is hours since the start of the period; Vico wants them ascending and distinct.
    val xs = ArrayList<Double>()
    val ys = ArrayList<Double>()
    history.points.forEach { p ->
        val x = (p.time - startMs) / HOUR_MS
        if (xs.isNotEmpty() && x <= xs.last()) {
            ys[ys.lastIndex] = p.value
        } else {
            xs += x
            ys += p.value
        }
    }
    LaunchedEffect(history) {
        modelProducer.runTransaction { lineModel { series(xs, ys) } }
    }

    val maxX = (history.end.toEpochMilli() - startMs) / HOUR_MS
    val rangeProvider = remember(history) { NiceRange(ys.min(), ys.max(), maxX) }
    val decimals = if (rangeProvider.step >= 1) 0 else if (rangeProvider.step >= 0.1) 1 else 2
    val separator = remember { DecimalFormatSymbols.getInstance().decimalSeparator.toString() }

    val timeFormatter = remember(history) { TimeLabels(context, startMs, history.range) }
    val markerFormatter = remember(history, unit) { MarkerLabel(context, startMs, unit) }

    ProvideVicoTheme(rememberM3VicoTheme()) {
        CartesianChartHost(
            chart = rememberCartesianChart(
                rememberLineCartesianLayer(
                    lineProvider = LineCartesianLayer.LineProvider.series(
                        LineCartesianLayer.rememberLine(
                            fill = LineCartesianLayer.LineFill.single(Fill(color)),
                            areaFill = LineCartesianLayer.AreaFill.single(
                                Fill(Brush.verticalGradient(listOf(color.copy(alpha = 0.3f), Color.Transparent)))
                            ),
                        )
                    ),
                    rangeProvider = rangeProvider,
                ),
                startAxis = VerticalAxis.rememberStart(
                    valueFormatter = remember(decimals) {
                        CartesianValueFormatter.decimal(decimalCount = decimals, decimalSeparator = separator)
                    },
                    itemPlacer = remember(rangeProvider) { VerticalAxis.ItemPlacer.step({ rangeProvider.step }) },
                ),
                bottomAxis = HorizontalAxis.rememberBottom(
                    valueFormatter = timeFormatter,
                    itemPlacer = remember(history.range) {
                        HorizontalAxis.ItemPlacer.aligned(spacing = { history.range.labelEveryHours }, shiftExtremeLabels = true)
                    },
                    guideline = null,
                ),
                marker = rememberDefaultCartesianMarker(
                    label = rememberTextComponent(
                        style = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp),
                        padding = Insets(8.dp, 4.dp),
                        background = rememberShapeComponent(
                            fill = Fill(MaterialTheme.colorScheme.surfaceContainerHighest),
                            shape = RoundedCornerShape(8.dp),
                        ),
                    ),
                    valueFormatter = markerFormatter,
                    indicator = { c -> ShapeComponent(Fill(c), CircleShape) },
                    guideline = rememberAxisGuidelineComponent(),
                ),
                getXStep = { _, _, _ -> 1.0 },
            ),
            modelProducer = modelProducer,
            modifier = Modifier.fillMaxWidth(),
            scrollState = rememberVicoScrollState(scrollEnabled = false),
            zoomState = rememberVicoZoomState(zoomEnabled = false, initialZoom = remember { Zoom.Content }),
            chartAreaHeight = (CHART_HEIGHT - 40).dp,
        )
    }
}

/**
 * The whole period on the x axis; on the y axis the data with some room, not starting at zero,
 * between round values [step] apart (1, 2 or 5 times a power of ten), about four steps in all.
 */
private class NiceRange(dataMin: Double, dataMax: Double, private val maxX: Double) : CartesianLayerRangeProvider {
    val step: Double
    val minY: Double
    val maxY: Double

    init {
        val span = max(dataMax - dataMin, max(abs(dataMax) * 0.02, 0.5))
        val raw = span / 4
        val magnitude = 10.0.pow(floor(log10(raw)))
        step = listOf(1.0, 2.0, 5.0, 10.0).map { it * magnitude }.first { it >= raw }
        minY = floor((dataMin - span * 0.05) / step) * step
        maxY = ceil((dataMax + span * 0.05) / step) * step
    }

    override fun getMinX(minX: Double, maxX: Double, extraStore: ExtraStore) = 0.0
    override fun getMaxX(minX: Double, maxX: Double, extraStore: ExtraStore) = this.maxX
    override fun getMinY(minY: Double, maxY: Double, extraStore: ExtraStore) = this.minY
    override fun getMaxY(minY: Double, maxY: Double, extraStore: ExtraStore) = this.maxY
}

/** The phone's format for [skeleton], which has its hours and minutes, if any, as "Hm". */
internal fun timeFormat(context: Context, skeleton: String): SimpleDateFormat {
    val locale = context.resources.configuration.locales[0]
    val fields = if (DateFormat.is24HourFormat(context)) skeleton else skeleton.replace("Hm", "hm")
    return SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, fields), locale)
}

/** Time axis labels: the hour over a day, the weekday over a week, the date over a month, in the phone's format. */
internal fun axisFormat(context: Context, range: HistoryRange) = timeFormat(
    context,
    when (range) {
        HistoryRange.DAY -> "Hm"
        // Dates don't fit seven times across; weekdays do.
        HistoryRange.WEEK -> "EEE"
        HistoryRange.MONTH -> "dM"
    },
)

private class TimeLabels(context: Context, private val startMs: Long, range: HistoryRange) : CartesianValueFormatter {
    private val format = axisFormat(context, range)

    override fun format(context: CartesianMeasuringContext, value: Double, verticalAxisPosition: Axis.Position.Vertical?) =
        format.format(java.util.Date(startMs + (value * HOUR_MS).toLong()))
}

/** The marker shows the value with its unit and when it was. */
private class MarkerLabel(context: Context, private val startMs: Long, private val unit: String?) :
    DefaultCartesianMarker.ValueFormatter {
    private val time = timeFormat(context, "dMHm")

    override fun format(context: CartesianDrawingContext, targets: List<CartesianMarker.Target>): CharSequence {
        val target = targets.firstOrNull() ?: return ""
        val y = (target as? LineCartesianLayerMarkerTarget)?.points?.firstOrNull()?.entry?.y ?: return ""
        return "${withUnit(y, unit)} · ${time.format(java.util.Date(startMs + (target.x * HOUR_MS).toLong()))}"
    }
}

private suspend fun load(context: Context, s: EntityState, range: HistoryRange): History {
    val server = Settings.server(context)
    val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
    val start = range.start(now, ZoneId.systemDefault())
    val points = if (range == HistoryRange.DAY) {
        HaHistory.states(server, s.entityId, start, now)
    } else {
        // Sensors without a state_class have no statistics; their recorded states still work.
        HaHistory.statistics(server, s.entityId, start, now)?.takeIf { it.isNotEmpty() }
            ?: HaHistory.states(server, s.entityId, start, now)
    }
    // Draw the line up to now with the current value.
    val current = s.state.toDoubleOrNull()
    val withNow = if (current != null && (points.lastOrNull()?.time ?: 0) < now.toEpochMilli()) {
        points + HistoryPoint(now.toEpochMilli(), current)
    } else points
    return History(range, start, now, withNow)
}
