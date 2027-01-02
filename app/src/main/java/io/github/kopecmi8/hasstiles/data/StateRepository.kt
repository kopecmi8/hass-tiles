package io.github.kopecmi8.hasstiles.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File

/**
 * Latest known entity states, shared by the widgets, the live connection and the refresh worker.
 * Kept on disk too, so widgets show the last known state right after the process restarts.
 */
object StateRepository {
    private val _states = MutableStateFlow<Map<String, EntityState>>(emptyMap())
    val states: StateFlow<Map<String, EntityState>> = _states.asStateFlow()

    /**
     * The widgets' entities Home Assistant doesn't have: deleted there, or given another ID. One
     * without a state that isn't here either just hasn't been loaded yet.
     */
    private val _missing = MutableStateFlow<Set<String>>(emptySet())
    val missing: StateFlow<Set<String>> = _missing.asStateFlow()

    /** The widgets' entities the last full load didn't have, and since when (epoch ms), see [loadedAll]. */
    private val absent = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** Home Assistant's unit of temperature, once known, see [setTemperatureUnit]. */
    private var temperatureUnit: String? = null

    /**
     * Counts what happens to the states, to tell which of two is newer. Not by Home Assistant's own
     * times: what is shown right after a tap, before it confirms, has none. See [loadStarts].
     */
    private var clock = 0L

    /** What [clock] said when each entity's state was last known to be current. None after a restart: any load is newer. */
    private val currentAt = mutableMapOf<String, Long>()

    private var cacheFile: File? = null
    private var missingFile: File? = null

    @OptIn(FlowPreview::class)
    fun init(context: Context, scope: CoroutineScope) {
        val file = File(context.filesDir, "states.json")
        cacheFile = file
        runCatching {
            if (file.exists()) _states.value = HaJson.decodeFromString(file.readText())
            // The thermostats' last known unit, until Home Assistant is asked again.
            temperatureUnit = _states.value.values.firstNotNullOfOrNull { it.temperatureUnit }
        }.onFailure { Log.w(TAG, "Could not read state cache", it) }
        val absences = File(context.filesDir, "missing.json")
        missingFile = absences
        runCatching {
            if (absences.exists()) HaJson.decodeFromString<Absences>(absences.readText()).let {
                // The states may be the older of the two files: while they keep changing they aren't written.
                _states.value -= it.missing
                _missing.value = it.missing
                absent.value = it.absent
            }
        }.onFailure { Log.w(TAG, "Could not read missing entities", it) }

        scope.launch(Dispatchers.IO) {
            _states.drop(1).debounce(2_000).collect { persist(cacheFile, HaJson.encodeToString(it)) }
        }
        // Kept too: without live updates the process often ends between two refreshes, and it takes
        // both to tell that an entity is missing.
        scope.launch(Dispatchers.IO) {
            combine(_missing, absent, ::Absences).drop(1).debounce(500).collect { persist(missingFile, HaJson.encodeToString(it)) }
        }
    }

    fun upsert(state: EntityState) = upsertAll(listOf(state))

    // Changes to the states and to what is missing go together, so an entity is never in both.
    @Synchronized
    fun upsertAll(states: Collection<EntityState>) {
        clock++
        put(states, clock)
    }

    /**
     * To be called before asking Home Assistant for states; what it returns goes with the answer to
     * [upsertLoaded] and [loadedAll]. The answer may say how an entity was before a change that came
     * while it was on its way.
     */
    @Synchronized
    fun loadStarts(): Long = ++clock

    /**
     * Takes in [states] asked for at [since] ([loadStarts]), but for the entities that have changed
     * since then or came with a later load: the live connection sends each change once, so an old
     * state put over it would stay until the next one.
     */
    @Synchronized
    fun upsertLoaded(states: Collection<EntityState>, since: Long) =
        put(states.filterNot { changedAfter(since, it.entityId) }, since)

    private fun changedAfter(since: Long, entityId: String) = (currentAt[entityId] ?: 0) > since

    private fun put(states: Collection<EntityState>, at: Long) {
        if (states.isEmpty()) return
        states.forEach { currentAt[it.entityId] = at }
        val byId = states.associate { it.entityId to withTemperatureUnit(it) }
        _states.update { it + byId }
        _missing.update { it - byId.keys }
        // A load without it, before this or still on its way, says nothing about it any more.
        absent.update { it - byId.keys }
    }

    /** Home Assistant's settings say temperatures are in [unit]: so are those of its thermostats. */
    @Synchronized
    fun setTemperatureUnit(unit: String) {
        temperatureUnit = unit
        _states.update { map -> map.mapValues { (_, state) -> withTemperatureUnit(state) } }
    }

    private fun withTemperatureUnit(state: EntityState): EntityState =
        if (state.domain == "climate") state.copy(temperatureUnit = temperatureUnit) else state

    /** How new [entityId]'s state is, for [change] to put it back later. */
    @Synchronized
    fun ageOf(entityId: String): Long = currentAt[entityId] ?: 0

    /**
     * Applies [transform] to one entity atomically; returning null removes it. A state put back from
     * before is only as new as it was then, [at] ([ageOf]): a load asked for since then still
     * replaces it. So does one of an entity [transform] left as it is.
     */
    @Synchronized
    fun change(entityId: String, at: Long? = null, transform: (EntityState?) -> EntityState?) {
        val old = _states.value[entityId]
        val next = transform(old)
        if (next !== old) currentAt[entityId] = at ?: ++clock
        _states.update { if (next == null) it - entityId else it + (entityId to next) }
        if (entityId in _states.value) {
            _missing.update { it - entityId }
            absent.update { it - entityId }
        }
    }

    /** Home Assistant says it no longer has [entityId] (renamed, deleted). */
    @Synchronized
    fun remove(entityId: String) {
        currentAt[entityId] = ++clock
        _states.update { it - entityId }
        _missing.update { it + entityId }
    }

    /** Another home, whose entities have nothing to do with these. */
    @Synchronized
    fun clear() {
        clock++
        currentAt.clear()
        temperatureUnit = null
        _states.value = emptyMap()
        _missing.value = emptySet()
        absent.value = emptyMap()
    }

    /**
     * Takes in a full load of Home Assistant's states: it had the entities [loaded], and the widgets'
     * are [wanted]. One Home Assistant no longer has would keep its last state for good, and with it
     * whatever a condition on it decided; forgotten, it doesn't hide anything. Only when missing in
     * every load for [ABSENT_MS]: while Home Assistant starts, the entities of an integration still
     * loading are missing too. A load without any entity says only that it is starting. One removed
     * after the load was asked for, at [since] ([loadStarts]), stays so.
     */
    @Synchronized
    fun loadedAll(wanted: Set<String>, loaded: Set<String>, since: Long = clock, now: Long = System.currentTimeMillis()) {
        if (loaded.isEmpty()) return
        val removed = _missing.value.filterTo(mutableSetOf()) { changedAfter(since, it) }
        // Not from the future, if the phone's clock was set back.
        val absentNow = (wanted - (loaded - removed)).associateWith { minOf(absent.value[it] ?: now, now) }
        val gone = absentNow.filter { (id, since) -> id in _missing.value || now - since >= ABSENT_MS }.keys
        absent.value = absentNow
        _states.update { it - gone }
        _missing.value = gone
    }

    private fun persist(file: File?, text: String) {
        if (file == null) return
        runCatching {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(text)
            tmp.renameTo(file)
        }.onFailure { Log.w(TAG, "Could not write ${file.name}", it) }
    }

    @Serializable
    private data class Absences(val missing: Set<String> = emptySet(), val absent: Map<String, Long> = emptyMap())

    private const val TAG = "StateRepository"

    /** How long an entity has to be missing from full loads before it counts as gone. */
    internal const val ABSENT_MS = 5 * 60_000L
}
