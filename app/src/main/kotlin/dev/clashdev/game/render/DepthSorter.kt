package dev.clashdev.game.render

/**
 * Pure-Kotlin Pass 3 Painter's Algorithm deterministic sorter (Prompt §4.4, DESIGN §7.3).
 * Sort key = front corner `(gx + w - 1) + (gy + h - 1)` for buildings;
 * interpolated fractional `gx + gy` for mobile entities.
 * Ties broken by `building (0) < civilian (1) < unit/monster (2)` then ascending `entity_id`.
 */
object DepthSorter {
    const val RANK_BUILDING = 0
    const val RANK_CIVILIAN = 1
    const val RANK_MOBILE = 2

    data class Item<T>(
        val entityId: Int,
        val categoryRank: Int,
        val depthKey: Float,
        val payload: T,
    )

    fun buildingDepthKey(gx: Float, gy: Float, wTiles: Int, hTiles: Int): Float =
        (gx + (wTiles - 1).coerceAtLeast(0)) + (gy + (hTiles - 1).coerceAtLeast(0))

    fun mobileDepthKey(xTile: Float, yTile: Float): Float = xTile + yTile

    fun categoryRankFor(kind: Int, typeId: Int): Int = when {
        kind == EntitySpriteMapper.KIND_BUILDING -> RANK_BUILDING
        EntitySpriteMapper.isCivilian(kind, typeId) -> RANK_CIVILIAN
        else -> RANK_MOBILE
    }

    private val comparator = Comparator<Item<*>> { a, b ->
        val d = a.depthKey.compareTo(b.depthKey)
        if (d != 0) return@Comparator d
        val r = a.categoryRank.compareTo(b.categoryRank)
        if (r != 0) return@Comparator r
        a.entityId.compareTo(b.entityId)
    }

    fun <T> sortInPlace(items: MutableList<Item<T>>) {
        items.sortWith(comparator)
    }
}
