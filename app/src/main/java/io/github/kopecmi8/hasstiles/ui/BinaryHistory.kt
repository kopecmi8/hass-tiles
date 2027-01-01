package io.github.kopecmi8.hasstiles.ui

import android.content.Context
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.HaHistory
import io.github.kopecmi8.hasstiles.ha.RecordedState
import io.github.kopecmi8.hasstiles.widget.EntityPresenter
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Date
import kotlin.math.max
import kotlinx.coroutines.delay

/** A time the sensor stayed in one [state], in epoch ms; [begun] is false when it was in it before the period. */
internal data class StateSpan(val state: String, val start: Long, val end: Long, val begun: Boolean) {
    val duration: Long get() = end - start
}

/** How many [times] the sensor was on, for how long in [total] and at the [longest] (ms). */
internal data class OnSummary(val times: Int, val total: Long, val longest: Long)

/** What Home Assistant has recorded since [start]. */
private class Recorded(val start: Instant, val states: List<RecordedState>)

private class BinaryHistory(val range: HistoryRange, val start: Instant, val end: Instant, val spans: List<StateSpan>)

/** Home Assistant's recorder writes every 5 seconds unless set otherwise; by this long (ms) it surely has. */
private const val RECORDER_DELAY = 10_000L

/**
 * An on/off sensor's history in the manner of [SensorControl]: a timeline in place of the graph,
 * how many times and for how long it was on, and its changes, the newest first.
 *
 * The record is loaded once; changes that come while the sheet is open are added to it here. The
 * recorder writes late, so asking again right after a change would miss it, and a sensor that
 * changes all the time would never stop asking. [chosenColor] is the item's [WidgetItem.color].
 */
@Composable
fun BinarySensorControl(s: EntityState, chosenColor: String? = null) {
    val context = LocalContext.current
    // The color it has when on, so the history looks the same whatever the sensor says now.
    val color = Color(EntityPresenter.present(context, WidgetItem(s.entityId, color = chosenColor), s.copy(state = "on")).color)
    var range by rememberSaveable { mutableStateOf(HistoryRange.DAY) }
    var revision by remember(s.entityId) { mutableIntStateOf(0) }
    // With the screen off no changes come, so the record is loaded again for those in between.
    LifecycleStartEffect(s.entityId) { onStopOrDispose { revision++ } }

    val seen = remember(s.entityId) { mutableStateListOf<RecordedState>() }
    val changed = HaHistory.changedAt(s)
    LaunchedEffect(s.entityId, s.state, changed) {
        seen += RecordedState(changed ?: System.currentTimeMillis(), s.state)
    }
    LaunchedEffect(s.entityId) {
        // Opened right after a change: the one before it may not be recorded yet either.
        if (changed != null && System.currentTimeMillis() - changed < RECORDER_DELAY) {
            delay(RECORDER_DELAY)
            revision++
        }
    }

    val loaded = rememberHistory(s.entityId, range, revision) { load(context, s, range) }
    val shown = loaded.shown?.takeUnless { loaded.failed }
    val changes = remember(shown, seen.size) { shown?.let { (_, r) -> joinChanges(r.states, seen, r.start.toEpochMilli()) }.orEmpty() }
    // The state it is in now goes on: its time, the total and the end of the timeline with it.
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(changes) {
        while (true) {
            now = Instant.now()
            val lasts = now.toEpochMilli() - (changes.lastOrNull()?.time ?: 0)
            delay(if (lasts < 60_000) 1_000 else 10_000)
        }
    }
    val history = if (shown == null || changes.isEmpty()) null else remember(shown, changes, now) {
        BinaryHistory(shown.first, shown.second.start, now, stateSpans(changes, shown.second.start.toEpochMilli(), now.toEpochMilli()))
    }

    HistoryRanges(range, color) { range = it }
    Spacer(Modifier.height(16.dp))

    val alpha by animateFloatAsState(if (loaded.loading) 0.35f else 1f, label = "timeline alpha")
    Box(Modifier.fillMaxWidth().height(TIMELINE_HEIGHT.dp), contentAlignment = Alignment.Center) {
        when {
            history != null -> {
                Timeline(history, color, Modifier.alpha(alpha))
                if (loaded.loading) CircularProgressIndicator(color = color)
            }
            loaded.loading -> CircularProgressIndicator(color = color)
            else -> HistoryMessage(stringResource(loaded.message))
        }
    }

    Spacer(Modifier.height(12.dp))
    val summary = history?.takeUnless { loaded.loading }?.let { onSummary(it.spans) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        SummaryValue(stateText(context, s, "on"), summary?.let { "${it.times}×" })
        SummaryValue(stringResource(R.string.history_total), summary?.let { duration(context, it.total) })
        SummaryValue(stringResource(R.string.history_longest), summary?.let { duration(context, it.longest) })
    }

    if (history != null) {
        Spacer(Modifier.height(16.dp))
        Changes(s, history, color, Modifier.alpha(alpha))
    }
}

private const val TIMELINE_HEIGHT = 64
private const val CHANGES_SHOWN = 5.5f
private val ROW_PADDING = 6.dp

@Composable
private fun offColor() = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.24f)

/** The period from left to right, [color] where the sensor was on; just a faint track where its state isn't known. */
@Composable
private fun Timeline(history: BinaryHistory, color: Color, modifier: Modifier) {
    val context = LocalContext.current
    val start = history.start.toEpochMilli()
    val length = (history.end.toEpochMilli() - start).coerceAtLeast(1).toFloat()
    val off = offColor()
    // Never too thin to see: a minute of motion in a day is a fraction of a pixel. Less in the longer
    // periods, where many of these next to each other would look like being on all the time.
    val thinnest = when (history.range) {
        HistoryRange.DAY -> 1.5.dp
        HistoryRange.WEEK -> 1.dp
        HistoryRange.MONTH -> 0.5.dp
    }
    Column(modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(8.dp))) {
            fun x(time: Long) = (time - start) / length * size.width
            drawRect(off.copy(alpha = 0.08f))
            history.spans.filter { it.state == "off" }.forEach { drawRect(off, Offset(x(it.start), 0f), Size(x(it.end) - x(it.start), size.height)) }
            history.spans.filter { it.state == "on" }.forEach {
                val width = max(x(it.end) - x(it.start), thinnest.toPx())
                drawRect(color, Offset(x(it.start).coerceAtMost(size.width - width), 0f), Size(width, size.height))
            }
        }
        Spacer(Modifier.height(4.dp))
        val format = remember(history.range) { axisFormat(context, history.range) }
        val times = remember(history) { axisTimes(history.range, history.start, history.end, ZoneId.systemDefault()) }
        Layout(content = {
            times.forEach {
                Text(format.format(Date.from(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }) { measurables, constraints ->
            val labels = measurables.map { it.measure(Constraints()) }
            layout(constraints.maxWidth, labels.maxOfOrNull { it.height } ?: 0) {
                labels.forEachIndexed { i, label ->
                    val x = (times[i].toEpochMilli() - start) / length * constraints.maxWidth - label.width / 2f
                    label.place(x.toInt().coerceIn(0, max(0, constraints.maxWidth - label.width)), 0)
                }
            }
        }
    }
}

/**
 * The changes, the newest first, with how long each state lasted. They scroll on their own, so the
 * sheet stays as it is however many there are; half a row at the bottom tells that there are more.
 */
@Composable
private fun Changes(s: EntityState, history: BinaryHistory, color: Color, modifier: Modifier) {
    val changes = remember(history) { history.spans.filter { it.begun }.asReversed() }
    if (changes.isEmpty()) {
        HistoryMessage(stringResource(R.string.history_unchanged))
        return
    }
    val zone = ZoneId.systemDefault()
    val midnight = history.end.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
    val style = MaterialTheme.typography.bodyMedium
    val row = with(LocalDensity.current) { style.lineHeight.toDp() } + ROW_PADDING * 2
    // Another period starts at its newest change again.
    val scroll = rememberSaveable(s.entityId, history.range, saver = LazyListState.Saver) { LazyListState() }
    LazyColumn(modifier.fillMaxWidth().heightIn(max = row * CHANGES_SHOWN), scroll) {
        items(changes) { Change(s, it, color, today = it.start >= midnight) }
    }
}

@Composable
private fun Change(s: EntityState, span: StateSpan, color: Color, today: Boolean) {
    val context = LocalContext.current
    val format = remember(today) { timeFormat(context, if (today) "Hm" else "dMHm") }
    Row(Modifier.fillMaxWidth().padding(vertical = ROW_PADDING), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(if (span.state == "on") color else offColor(), CircleShape))
        Spacer(Modifier.width(12.dp))
        Row(Modifier.weight(1f)) {
            Text(stateText(context, s, span.state), Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(8.dp))
            Text(
                duration(context, span.duration),
                Modifier.alignByBaseline(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            format.format(Date(span.start)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun stateText(context: Context, s: EntityState, state: String) =
    EntityPresenter.stateText(s.copy(state = state), context::getString)

/** [ms] in its two largest units: "35 s", "2 min", "1 h 20 min", "3 d 4 h" in the phone's language. */
private fun duration(context: Context, ms: Long): String {
    val format = MeasureFormat.getInstance(context.resources.configuration.locales[0], MeasureFormat.FormatWidth.SHORT)
    return format.formatMeasures(*durationParts(ms).map { (value, unit) -> Measure(value, unit) }.toTypedArray())
}

internal fun durationParts(ms: Long): List<Pair<Long, MeasureUnit>> {
    val seconds = ms / 1000
    val minutes = seconds / 60
    val hours = minutes / 60
    return when {
        minutes == 0L -> listOf(seconds to MeasureUnit.SECOND)
        hours == 0L -> listOf(minutes to MeasureUnit.MINUTE)
        hours < 24 -> listOf(hours to MeasureUnit.HOUR, minutes % 60 to MeasureUnit.MINUTE)
        else -> listOf(hours / 24 to MeasureUnit.DAY, hours % 24 to MeasureUnit.HOUR)
    }.filterIndexed { i, (value, _) -> i == 0 || value > 0 }
}

/** The times to label under the timeline, by the calendar: a day the clocks change on is not 24 hours long. */
internal fun axisTimes(range: HistoryRange, start: Instant, end: Instant, zone: ZoneId): List<Instant> {
    val first = start.atZone(zone)
    return generateSequence(0L) { it + range.labelEveryHours }
        .map { if (range == HistoryRange.DAY) start.plus(it, ChronoUnit.HOURS) else first.plusDays(it / 24).toInstant() }
        .takeWhile { it <= end }.toList()
}

/**
 * [recorded] states and those [seen] since [start] in order, repeated ones joined. Nothing without a
 * record: Home Assistant doesn't keep this sensor's history.
 */
internal fun joinChanges(recorded: List<RecordedState>, seen: List<RecordedState>, start: Long): List<RecordedState> {
    if (recorded.isEmpty()) return emptyList()
    val changes = ArrayList<RecordedState>()
    // One seen that began before the period is in the record as the state at its start.
    (recorded + seen.filter { it.time > start }).sortedBy { it.time }
        .forEach { if (changes.lastOrNull()?.state != it.state) changes += it }
    return changes
}

/** [changes] as spans up to [end]; with the phone's clock behind, one may be yet to happen by it. */
internal fun stateSpans(changes: List<RecordedState>, start: Long, end: Long): List<StateSpan> =
    changes.mapIndexed { i, r ->
        StateSpan(
            r.state, r.time.coerceAtMost(end), (changes.getOrNull(i + 1)?.time ?: end).coerceAtMost(end),
            begun = i > 0 || r.time > start,
        )
    }

/** Being on, then unavailable for a while (Home Assistant restarting) and on again counts as once. */
internal fun onSummary(spans: List<StateSpan>): OnSummary {
    var times = 0
    var total = 0L
    var longest = 0L
    var run: Long? = null
    spans.forEach { span ->
        when (span.state) {
            "on" -> {
                if (run == null) times++
                val sofar = (run ?: 0) + span.duration
                run = sofar
                total += span.duration
                longest = max(longest, sofar)
            }
            "off" -> run = null
        }
    }
    return OnSummary(times, total, longest)
}

private suspend fun load(context: Context, s: EntityState, range: HistoryRange): Pair<HistoryRange, Recorded> {
    val now = Instant.now()
    val start = range.start(now, ZoneId.systemDefault())
    return range to Recorded(start, HaHistory.changes(Settings.server(context), s.entityId, start, now))
}
