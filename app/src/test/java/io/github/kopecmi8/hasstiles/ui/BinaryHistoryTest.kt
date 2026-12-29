package io.github.kopecmi8.hasstiles.ui

import android.app.Application
import android.icu.util.MeasureUnit
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ha.HaHistory
import io.github.kopecmi8.hasstiles.ha.RecordedState
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** An on/off sensor's history: what is made of the recorded states and what its sheet shows. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp")
class BinaryHistoryTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private var controller: ActivityController<EntityControlActivity>? = null
    @Volatile private var recorded = "[]"

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path.startsWith("/api/history/") -> MockResponse(body = recorded)
                    path == "/api/" -> MockResponse(body = """{"message": "API running."}""")
                    else -> MockResponse(code = 404)
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        StateRepository.remove(DOOR)
        server.close()
    }

    @Test
    fun `repeated states are one span and the one at the start is not a change`() {
        val spans = stateSpans(listOf(r(0, "off"), r(10, "off"), r(20, "on"), r(30, "on"), r(50, "off")), "off", 50, 0, 100)
        assertEquals(
            listOf(StateSpan("off", 0, 20, begun = false), StateSpan("on", 20, 50, begun = true), StateSpan("off", 50, 100, begun = true)),
            spans,
        )
    }

    @Test
    fun `a change the recorder hasn't written yet is added`() {
        assertEquals(StateSpan("on", 90, 100, begun = true), stateSpans(listOf(r(0, "off")), "on", 90, 0, 100).last())
        // By a phone with its clock behind, it is yet to happen.
        assertEquals(StateSpan("on", 100, 100, begun = true), stateSpans(listOf(r(0, "off")), "on", 130, 0, 100).last())
        // The app's state is the older one: the record wins.
        assertEquals("on", stateSpans(listOf(r(0, "off"), r(40, "on")), "off", 0, 0, 100).last().state)
    }

    @Test
    fun `without a record there is nothing, not a guess from the current state`() {
        assertEquals(emptyList<StateSpan>(), stateSpans(emptyList(), "on", 90, 0, 100))
    }

    @Test
    fun `the summary counts being on, once across a restart of Home Assistant`() {
        val spans = stateSpans(
            listOf(r(0, "on"), r(10, "off"), r(20, "on"), r(40, "unavailable"), r(45, "on"), r(60, "off"), r(70, "unavailable"), r(80, "off")),
            "off", 80, 0, 100,
        )
        assertEquals(OnSummary(times = 2, total = 45, longest = 35), onSummary(spans))
        assertEquals(OnSummary(0, 0, 0), onSummary(stateSpans(listOf(r(0, "off")), "off", 0, 0, 100)))
    }

    @Test
    fun `durations keep the two largest units`() {
        assertEquals(listOf(0L to MeasureUnit.SECOND), durationParts(400))
        assertEquals(listOf(2L to MeasureUnit.MINUTE), durationParts(125_000))
        assertEquals(listOf(1L to MeasureUnit.HOUR), durationParts(3_600_000))
        assertEquals(listOf(1L to MeasureUnit.HOUR, 20L to MeasureUnit.MINUTE), durationParts(4_800_000))
        assertEquals(listOf(3L to MeasureUnit.DAY, 4L to MeasureUnit.HOUR), durationParts(76 * 3_600_000L))
    }

    @Test
    fun `days on the axis begin at midnight also when the clocks change`() {
        val zone = ZoneId.of("Europe/Prague")
        val now = Instant.parse("2026-10-27T10:00:00Z")
        val times = axisTimes(HistoryRange.WEEK, HistoryRange.WEEK.start(now, zone), now, zone)
        assertEquals((21..27).toList(), times.map { it.atZone(zone).dayOfMonth })
        assertTrue(times.all { it.atZone(zone).hour == 0 })
    }

    @Test
    fun `both ways Home Assistant sends the time of a change are read`() {
        val at = Instant.parse("2026-12-26T15:28:01Z").toEpochMilli()
        assertEquals(at, HaHistory.changedAt(EntityState(DOOR, "on", lastChanged = "2026-12-26T15:28:01+00:00")))
        assertEquals(at + 500, HaHistory.changedAt(EntityState(DOOR, "on", lastChanged = "${at / 1000}.5")))
    }

    @Test
    fun `the sheet lists the changes and older ones on request, and follows a new one`() {
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        fun ago(minutes: Long) = now.minus(minutes, ChronoUnit.MINUTES)
        // Open for a minute eight times.
        val changes = listOf(ago(2000) to "off") + (8 downTo 1).flatMap { listOf(ago(it * 60L) to "on", ago(it * 60L - 1) to "off") }
        recorded = changes.joinToString(",", "[[", "]]") { (at, state) -> """{"state": "$state", "last_changed": "$at"}""" }
        open(door("off", ago(59)))

        await { compose.onAllNodesWithText("8×").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(2, count("Open"))
        compose.onNodeWithText(app.getString(R.string.history_older)).performScrollTo().performClick()
        await { count("Open") == 8 }
        compose.onNodeWithText(app.getString(R.string.history_older)).assertDoesNotExist()

        StateRepository.upsert(door("on", now))
        await { compose.onAllNodesWithText("9×").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `an unrecorded sensor says it has no history`() {
        open(door("off", Instant.now()))
        await { compose.onAllNodesWithText(app.getString(R.string.history_empty)).fetchSemanticsNodes().isNotEmpty() }
    }

    /** The changes to [state] listed; one more is the summary's label. */
    private fun count(state: String) = compose.onAllNodesWithText(state).fetchSemanticsNodes().size - 1

    private fun r(time: Long, state: String) = RecordedState(time, state)

    private fun door(state: String, since: Instant) = EntityState(
        DOOR, state, JsonObject(mapOf("friendly_name" to JsonPrimitive("Front"), "device_class" to JsonPrimitive("door"))), since.toString(),
    )

    private fun open(state: EntityState) {
        runBlocking {
            Settings.saveServer(app, ServerSettings("http://127.0.0.1:${server.port}", "", "made-up-token"))
            StateRepository.upsert(state)
        }
        controller = Robolectric.buildActivity(EntityControlActivity::class.java, EntityControlActivity.intent(app, WidgetItem(DOOR))).setup()
    }

    private fun await(condition: () -> Boolean) = compose.waitUntil(10_000) { compose.waitForIdle(); condition() }

    private companion object {
        const val DOOR = "binary_sensor.front_door"
    }
}
