package io.github.kopecmi8.hasstiles.fakeha.home

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

/** An entity's state, as Home Assistant reports it. */
data class EntityState(
    val entityId: String,
    val state: String,
    val attributes: JsonObject,
    val lastChanged: Instant,
    val lastUpdated: Instant,
) {
    val domain: String get() = entityId.substringBefore('.')
}

/** One entity's change: [old] to [new]. */
data class StateChange(val old: EntityState, val new: EntityState)

/** Home Assistant refusing a service call, with its reason: a wrong alarm code. */
class ServiceRefused(message: String) : Exception(message)

/** A service call as it was asked for: [data] without the entity ids, which are in [entityIds]. */
data class ServiceCall(val time: Instant, val domain: String, val service: String, val entityIds: List<String>, val data: JsonObject)

/** One recorded state of an entity's history. */
data class HistoryPoint(val state: String, val lastChanged: Instant)

/** One hour of an entity's long-term statistics. */
data class StatisticsRow(val start: Instant, val end: Instant, val mean: Double, val min: Double, val max: Double)

/** An area with the entities a group of it shows: its own and its devices', without hidden or config/diagnostic ones. */
data class AreaMembers(val area: Area, val members: List<String>)

/**
 * A Home Assistant home without any network: the states of a [Scenario]'s entities and what service calls
 * do to them. Transitions that take time in Home Assistant (a cover's opening, a vacuum's return) end
 * after [settle]. Thread-safe; [listen] hears every change, whoever made it.
 */
class FakeHome(scenario: Scenario, private val settle: Duration = Duration.ofSeconds(2)) : AutoCloseable {
    val config: JsonObject = JsonObject(DEFAULT_CONFIG + scenario.config)
    val areas: List<Area> = scenario.areas
    val devices: List<Device> = scenario.devices

    private val lock = Any()
    private val states = LinkedHashMap<String, EntityState>()
    private val registry = LinkedHashMap<String, RegistryEntry>()
    // Read without [lock] by history() and statistics(), so it must be safe for that on its own.
    private val history = ConcurrentHashMap<String, HistoryShape>()
    private val phases = ConcurrentHashMap<String, Double>()
    private val calls = ArrayList<ServiceCall>()
    private val listeners = CopyOnWriteArrayList<(List<StateChange>) -> Unit>()
    /** A switched-off light's brightness and colour, to turn it back on with, as Home Assistant does. */
    internal val offLight = ConcurrentHashMap<String, Map<String, JsonElement>>()
    private val alarmCodes: Map<String, String> =
        scenario.entities.mapNotNull { e -> e.alarmCode?.let { e.entityId to it } }.toMap()
    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "fake-home-settle").apply { isDaemon = true } }

    init {
        val now = Instant.now()
        for (e in scenario.entities) {
            states[e.entityId] = EntityState(e.entityId, e.state, e.attributes, now, now)
            registry[e.entityId] = e.registry
            history[e.entityId] = e.history
        }
    }

    // ---- reading ----

    fun states(): List<EntityState> = synchronized(lock) { states.values.toList() }

    fun state(entityId: String): EntityState? = synchronized(lock) { states[entityId] }

    fun registry(): Map<String, RegistryEntry> = synchronized(lock) { LinkedHashMap(registry) }

    fun registryEntry(entityId: String): RegistryEntry? = synchronized(lock) { registry[entityId] }

    fun calls(): List<ServiceCall> = synchronized(lock) { calls.toList() }

    fun clearCalls() = synchronized(lock) { calls.clear() }

    /** The area of [entityId]: its own, or else its device's. */
    fun areaOf(entityId: String): String? {
        val entry = registryEntry(entityId) ?: return null
        return entry.areaId ?: devices.firstOrNull { it.id == entry.deviceId }?.areaId
    }

    fun area(areaId: String): AreaMembers? {
        val area = areas.firstOrNull { it.id == areaId } ?: return null
        val members = registry().filter { (id, r) -> areaOf(id) == areaId && r.entityCategory == null && !r.hidden }.keys
        return AreaMembers(area, members.toList())
    }

    /** Hears every change from now on, until the returned handle is closed. */
    fun listen(listener: (List<StateChange>) -> Unit): AutoCloseable {
        listeners += listener
        return AutoCloseable { listeners -= listener }
    }

    // ---- history ----

    /** The states recorded from [start] to [end], the first being the state at [start]. Empty for an unknown entity. */
    fun history(entityId: String, start: Instant, end: Instant): List<HistoryPoint> {
        val s = state(entityId) ?: return emptyList()
        // Not recorded: no history at all, as for an entity the recorder leaves out.
        if (history[entityId]?.recorded == false) return emptyList()
        if (entityId.startsWith("binary_sensor.") && s.state in setOf("on", "off")) return onOff(s, start, end)
        val base = s.state.toDoubleOrNull() ?: return listOf(HistoryPoint(s.state, start))
        val now = Instant.now()
        val step = max(Duration.between(start, end).seconds / 96, 300)
        val points = generateSequence(start) { it.plusSeconds(step) }.takeWhile { it < end }
            .map { HistoryPoint(oneDecimal(wave(entityId, base, it)), it) }.toMutableList()
        points += HistoryPoint(s.state, minOf(end, now))
        return points
    }

    /** Eight times a day on for up to 40 minutes, the same ones every time it is asked, until [s] got the state it is in. */
    private fun onOff(s: EntityState, start: Instant, end: Instant): List<HistoryPoint> {
        val day = Duration.ofDays(1).seconds
        val flips = (start.epochSecond / day - 1..end.epochSecond / day).flatMap { d ->
            val random = Random(s.entityId.hashCode() + d)
            (0 until 8).flatMap { part ->
                val on = d * day + part * day / 8 + random.nextInt(8_000)
                listOf(on to "on", on + 30 + random.nextInt(2_400) to "off")
            }
        }.map { (at, state) -> HistoryPoint(state, Instant.ofEpochSecond(at)) }.filter { it.lastChanged < s.lastChanged }
        val (before, during) = (flips + HistoryPoint(s.state, s.lastChanged)).partition { it.lastChanged <= start }
        return listOf(HistoryPoint(before.lastOrNull()?.state ?: "off", start)) + during.filter { it.lastChanged <= end }
    }

    /** Hourly mean, min and max from [start] to [end], for entities with a `state_class`; others have none. */
    fun statistics(entityId: String, start: Instant, end: Instant): List<StatisticsRow> {
        val s = state(entityId) ?: return emptyList()
        val base = s.state.toDoubleOrNull()
        if ("state_class" !in s.attributes || history[entityId]?.recorded == false || base == null) return emptyList()
        val now = Instant.now()
        val until = minOf(end, now)
        // A year at most: hourly rows since 2000 would be more than a WebSocket message can carry.
        val from = maxOf(start, now.minus(Duration.ofDays(366)))
        return generateSequence(Instant.ofEpochSecond(from.epochSecond / 3600 * 3600)) { it.plusSeconds(3600) }
            .takeWhile { it < until }
            .map { hour ->
                val mean = wave(entityId, base, hour.plusSeconds(1800))
                StatisticsRow(hour, hour.plusSeconds(3600), twoDecimals(mean), twoDecimals(mean - 0.4), twoDecimals(mean + 0.4))
            }.toList()
    }

    /** A daily wave around [base] that reaches [base] now; the same entity always draws the same line. */
    private fun wave(entityId: String, base: Double, at: Instant): Double {
        val amplitude = history[entityId]?.amplitude ?: max(abs(base) * 0.1, 1.0)
        val phase = phases.getOrPut(entityId) {
            val digest = MessageDigest.getInstance("MD5").digest(entityId.toByteArray())
            (((digest[0].toInt() and 0xFF) shl 16) or ((digest[1].toInt() and 0xFF) shl 8) or (digest[2].toInt() and 0xFF)) % 628 / 100.0
        }
        fun day(t: Instant) = sin(2 * PI * (t.toEpochMilli() / 1000.0) / 86_400 + phase)
        return base + amplitude * (day(at) - day(Instant.now()))
    }

    // ---- changes ----

    /** Changes an entity as if something outside the app did, creating it if it is new; returns its new state. */
    fun setState(entityId: String, state: String? = null, attributes: Map<String, JsonElement> = emptyMap()): EntityState {
        val change = synchronized(lock) {
            val now = Instant.now()
            val old = states[entityId] ?: EntityState(entityId, "unknown", JsonObject(emptyMap()), now, now).also {
                registry[entityId] = RegistryEntry()
                history[entityId] = HistoryShape()
            }
            val changed = state != null && state != old.state
            val new = old.copy(
                state = if (changed) state!! else old.state,
                attributes = if (attributes.isEmpty()) old.attributes else JsonObject(old.attributes + attributes),
                lastChanged = if (changed) now else old.lastChanged,
                lastUpdated = now,
            )
            states[entityId] = new
            StateChange(old, new)
        }
        listeners.forEach { runCatching { it(listOf(change)) } }
        return change.new
    }

    /**
     * Throws [ServiceRefused] unless [code], or else the default code in the alarm's registry options, is the
     * one [entityId] wants. [arming] an alarm that wants a code for it needs some code even if it has none set.
     */
    internal fun checkAlarmCode(entityId: String, code: String?, arming: Boolean = false) {
        val used = code?.takeIf { it.isNotEmpty() }
            ?: registryEntry(entityId)?.options?.obj("alarm_control_panel")?.string("default_code")
        if (arming && used == null) throw ServiceRefused("Arming requires a code but none was given for $entityId")
        val wanted = alarmCodes[entityId] ?: return
        if (used != wanted) throw ServiceRefused("Invalid alarm code provided")
    }

    /**
     * Records a service call and applies it; returns the states it changed, as Home Assistant does.
     * Throws [ServiceRefused] when Home Assistant would refuse it; the call is recorded all the same.
     */
    fun callService(domain: String, service: String, data: JsonObject, record: (ServiceCall) -> Unit = {}): List<EntityState> {
        val ids = when (val e = data["entity_id"]) {
            is JsonArray -> e.mapNotNull { (it as? JsonPrimitive)?.content }
            is JsonPrimitive -> if (e is JsonNull) emptyList() else listOf(e.content)
            else -> emptyList()
        }
        val call = ServiceCall(Instant.now(), domain, service, ids, JsonObject(data - "entity_id"))
        synchronized(lock) { calls += call }
        record(call)
        return ids.mapNotNull { id -> state(id)?.let { Transitions.apply(this, it, service, call.data) } }
    }

    /** After [settle], moves [entityId] on to [state] if it is still [expected] (opening -> open). */
    internal fun later(entityId: String, expected: String, state: String, attributes: Map<String, JsonElement> = emptyMap()) {
        timer.schedule({
            if (state(entityId)?.state == expected) setState(entityId, state, attributes)
        }, settle.toMillis(), TimeUnit.MILLISECONDS)
    }

    override fun close() {
        timer.shutdownNow()
    }

    private companion object {
        val DEFAULT_CONFIG: Map<String, JsonElement> = buildJsonObject {
            put("location_name", JsonPrimitive("Fake Home"))
            put("version", JsonPrimitive("2026.12.0"))
            put("unit_system", JsonObject(mapOf("temperature" to JsonPrimitive("°C"))))
            put("time_zone", JsonPrimitive("Europe/Prague"))
            put("state", JsonPrimitive("RUNNING"))
        }

        fun oneDecimal(x: Double) = String.format(Locale.ROOT, "%.1f", x)

        fun twoDecimals(x: Double) = Math.round(x * 100) / 100.0
    }
}

private fun minOf(a: Instant, b: Instant) = if (a <= b) a else b

private fun maxOf(a: Instant, b: Instant) = if (a >= b) a else b
