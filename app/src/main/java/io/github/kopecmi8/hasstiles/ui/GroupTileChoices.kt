package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.ha.Registry
import io.github.kopecmi8.hasstiles.widget.EntityPresenter

// What a group's tile, or an item's tap, can show and run, for their settings in the editors; kept
// free of Android and Compose so it can be unit tested.

/**
 * The area the group stands for: the one it was filled in from, otherwise the one most of its
 * members are in.
 */
internal fun groupArea(members: List<String>, registry: Registry, picked: String?): String? =
    picked ?: members.mapNotNull { registry.entities[it]?.areaId }
        .groupingBy { it }.eachCount()
        .maxByOrNull { it.value }?.key

/** The entities that can stand for the group on its tile, matching [query]: its own, then those in its [area], then the rest. */
internal fun mainCandidates(all: List<SearchEntry>, members: List<String>, area: String?, registry: Registry, query: String): List<EntityState> =
    nearestFirst(all, area, registry, query, members.toSet())

/**
 * What tapping an item, or a group's icon, can run instead of its own entity ([io.github.kopecmi8.hasstiles.data.ActionType.RUN_ENTITY]):
 * whatever has a quick action, those in the item's [area] first, matching [query].
 */
internal fun actionCandidates(all: List<SearchEntry>, area: String?, registry: Registry, query: String): List<EntityState> =
    nearestFirst(all.filter { EntityPresenter.hasQuickAction(it.entity.entityId) }, area, registry, query)

/** These with [entityId] moved to the front, if it is among them. */
internal fun List<EntityState>.withFirst(entityId: String?): List<EntityState> =
    if (entityId == null) this else sortedByDescending { it.entityId == entityId }

/** Those of [members] first, then the others in [area], then the rest, then config, diagnostic and hidden ones; those found only by area or type after those found by name; then how well they match. */
private fun nearestFirst(
    entries: List<SearchEntry>,
    area: String?,
    registry: Registry,
    query: String,
    members: Set<String> = emptySet(),
): List<EntityState> {
    val tokens = searchTokens(query)
    fun bucket(entry: SearchEntry): Int {
        val id = entry.entity.entityId
        return when {
            id in members -> 0
            // A device's own diagnostic thermometer and the like: last.
            registry.entities[id]?.secondary == true -> 3
            area != null && registry.entities[id]?.areaId == area -> 1
            else -> 2
        }
    }
    return entries
        .mapNotNull { entry -> matchRank(entry, tokens)?.let { entry to it } }
        .sortedWith(
            compareBy(
                { (entry, _) -> bucket(entry) == 3 },
                { (_, rank) -> byAreaOrType(rank) },
                { (entry, _) -> bucket(entry) },
                { (_, rank) -> rank },
                { (entry, _) -> entry.name },
            )
        )
        .map { it.first.entity }
}
