package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.double
import io.github.kopecmi8.hasstiles.ha.Registry
import io.github.kopecmi8.hasstiles.widget.EntityPresenter

// What a group's tile, or an item's tap, can show and run, for their settings in the editors; kept
// free of Android and Compose so it can be unit tested.

/** A reading a group's tile shows, and the sensors that measure it. */
internal enum class GroupReading(private val deviceClass: String) {
    TEMPERATURE("temperature"),
    HUMIDITY("humidity");

    /** A sensor of this kind, or for temperature also a thermostat, which measures it too. */
    fun measuredBy(entity: EntityState): Boolean = when (entity.domain) {
        "sensor" -> entity.deviceClass == deviceClass
        "climate" -> this == TEMPERATURE && entity.attributes.double("current_temperature") != null
        else -> false
    }
}

/**
 * The area the group stands for: the one it was filled in from, otherwise the one most of its
 * members are in.
 */
internal fun groupArea(members: List<String>, registry: Registry, picked: String?): String? =
    picked ?: members.mapNotNull { registry.entities[it]?.areaId }
        .groupingBy { it }.eachCount()
        .maxByOrNull { it.value }?.key

/**
 * The sensors that can show [reading] matching [query], nearest first: the group's own entities,
 * then the others in its [area], then the rest, then config, diagnostic and hidden ones; then how
 * well they match, then by name.
 */
internal fun readingCandidates(
    all: List<SearchEntry>,
    reading: GroupReading,
    members: List<String>,
    area: String?,
    registry: Registry,
    query: String,
): List<EntityState> = nearestFirst(all.filter { reading.measuredBy(it.entity) }, members, area, registry, query)

/** The scenes and scripts matching [query], those in the group's [area] first. */
internal fun sceneCandidates(all: List<SearchEntry>, area: String?, registry: Registry, query: String): List<EntityState> =
    nearestFirst(all.filter { it.entity.domain in SCENE_DOMAINS }, emptyList(), area, registry, query)

/**
 * What tapping an item can run instead of its own entity ([io.github.kopecmi8.hasstiles.data.ActionType.ENTITY_ACTION]):
 * whatever has a quick action, those in the item's [area] first, matching [query].
 */
internal fun actionCandidates(all: List<SearchEntry>, area: String?, registry: Registry, query: String): List<EntityState> =
    nearestFirst(all.filter { EntityPresenter.hasQuickAction(it.entity.entityId) }, emptyList(), area, registry, query)

/** What a group's icon can run: both start with turn_on. */
internal val SCENE_DOMAINS = setOf("scene", "script")

private fun nearestFirst(
    entries: List<SearchEntry>,
    members: List<String>,
    area: String?,
    registry: Registry,
    query: String,
): List<EntityState> {
    val tokens = searchTokens(query)
    val memberSet = members.toSet()
    return entries
        .mapNotNull { entry -> matchRank(entry, tokens)?.let { entry to it } }
        .sortedWith(
            compareBy(
                { (entry, _) ->
                    val id = entry.entity.entityId
                    when {
                        id in memberSet -> 0
                        // A device's own diagnostic thermometer and the like: last.
                        registry.entities[id]?.secondary == true -> 3
                        area != null && registry.entities[id]?.areaId == area -> 1
                        else -> 2
                    }
                },
                { (_, rank) -> rank },
                { (entry, _) -> entry.name },
            )
        )
        .map { it.first.entity }
}
