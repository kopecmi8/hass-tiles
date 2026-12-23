package io.github.kopecmi8.hasstiles.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/**
 * Latest known entity states, shared by the widgets, the live connection and the refresh worker.
 * Kept on disk too, so widgets show the last known state right after the process restarts.
 */
object StateRepository {
    private val _states = MutableStateFlow<Map<String, EntityState>>(emptyMap())
    val states: StateFlow<Map<String, EntityState>> = _states.asStateFlow()

    private var cacheFile: File? = null

    @OptIn(FlowPreview::class)
    fun init(context: Context, scope: CoroutineScope) {
        val file = File(context.filesDir, "states.json")
        cacheFile = file
        runCatching {
            if (file.exists()) _states.value = HaJson.decodeFromString(file.readText())
        }.onFailure { Log.w(TAG, "Could not read state cache", it) }

        scope.launch(Dispatchers.IO) {
            _states.drop(1).debounce(2_000).collect { persist(it) }
        }
    }

    fun upsert(state: EntityState) = _states.update { it + (state.entityId to state) }

    fun upsertAll(states: Collection<EntityState>) {
        if (states.isEmpty()) return
        _states.update { old -> old + states.associateBy { it.entityId } }
    }

    /** Applies [transform] to one entity atomically; returning null removes it. */
    fun change(entityId: String, transform: (EntityState?) -> EntityState?) = _states.update { map ->
        when (val next = transform(map[entityId])) {
            null -> map - entityId
            else -> map + (entityId to next)
        }
    }

    fun remove(entityId: String) = _states.update { it - entityId }

    /** Forgets [entityIds]: Home Assistant no longer has them (renamed, deleted). */
    fun removeAll(entityIds: Collection<String>) {
        if (entityIds.isEmpty()) return
        _states.update { it - entityIds.toSet() }
    }

    private fun persist(map: Map<String, EntityState>) {
        val file = cacheFile ?: return
        runCatching {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(HaJson.encodeToString(map))
            tmp.renameTo(file)
        }.onFailure { Log.w(TAG, "Could not write state cache", it) }
    }

    private const val TAG = "StateRepository"
}
