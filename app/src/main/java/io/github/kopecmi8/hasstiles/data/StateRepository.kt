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

    /** The widgets' entities the last full load didn't have, see [loadedAll]. */
    private val absent = MutableStateFlow<Set<String>>(emptySet())

    private var cacheFile: File? = null
    private var missingFile: File? = null

    @OptIn(FlowPreview::class)
    fun init(context: Context, scope: CoroutineScope) {
        val file = File(context.filesDir, "states.json")
        cacheFile = file
        runCatching {
            if (file.exists()) _states.value = HaJson.decodeFromString(file.readText())
        }.onFailure { Log.w(TAG, "Could not read state cache", it) }
        val absences = File(context.filesDir, "missing.json")
        missingFile = absences
        runCatching {
            if (absences.exists()) HaJson.decodeFromString<Absences>(absences.readText()).let {
                _missing.value = it.missing - _states.value.keys
                absent.value = it.absent
            }
        }.onFailure { Log.w(TAG, "Could not read missing entities", it) }

        scope.launch(Dispatchers.IO) {
            _states.drop(1).debounce(2_000).collect { persist(cacheFile, HaJson.encodeToString(it)) }
        }
        // Kept too: without live updates the process often ends between two refreshes, and an entity
        // is missing only after both.
        scope.launch(Dispatchers.IO) {
            combine(_missing, absent, ::Absences).drop(1).debounce(500).collect { persist(missingFile, HaJson.encodeToString(it)) }
        }
    }

    fun upsert(state: EntityState) = upsertAll(listOf(state))

    // Changes to the states and to what is missing go together, so an entity is never in both.
    @Synchronized
    fun upsertAll(states: Collection<EntityState>) {
        if (states.isEmpty()) return
        val byId = states.associateBy { it.entityId }
        _states.update { it + byId }
        _missing.update { it - byId.keys }
    }

    /** Applies [transform] to one entity atomically; returning null removes it. */
    @Synchronized
    fun change(entityId: String, transform: (EntityState?) -> EntityState?) {
        _states.update { map ->
            when (val next = transform(map[entityId])) {
                null -> map - entityId
                else -> map + (entityId to next)
            }
        }
        if (entityId in _states.value) _missing.update { it - entityId }
    }

    /** Home Assistant says it no longer has [entityId] (renamed, deleted). */
    @Synchronized
    fun remove(entityId: String) {
        _states.update { it - entityId }
        _missing.update { it + entityId }
    }

    /**
     * Takes in a full load of Home Assistant's states, which had [present] of the [wanted] entities,
     * the widgets'. One Home Assistant no longer has would keep its last state for good, and with it
     * whatever a condition on it decided; forgotten, it doesn't hide anything. Only when missing
     * twice in a row: while Home Assistant starts, the entities of an integration still loading are
     * missing too.
     */
    @Synchronized
    fun loadedAll(wanted: Set<String>, present: Set<String>) {
        val absentNow = wanted - present
        val gone = absentNow intersect (absent.value + _missing.value)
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
    private data class Absences(val missing: Set<String> = emptySet(), val absent: Set<String> = emptySet())

    private const val TAG = "StateRepository"
}
