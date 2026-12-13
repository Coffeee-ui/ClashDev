package dev.clashdev.game.render

data class GhostSnapshot(
    val id: Int,
    val kind: Int,
    val typeId: Int,
    val xTile: Float,
    val yTile: Float,
    val level: Int,
    val team: Int,
    val flipX: Boolean,
    val deathNs: Long,
)

data class GhostRenderState(
    val snapshot: GhostSnapshot,
    val alpha: Float,
    val tiltDeg: Float,
)

/**
 * Pure-Kotlin 400 ms death fade & 90° topple cache for eliminated mobile entities.
 * Buildings are never added to GhostCache (they switch immediately to rubble_NxN).
 */
class GhostCache(
    private val durationNs: Long = DEFAULT_DURATION_NS,
) {
    private val active = LinkedHashMap<Int, GhostSnapshot>(32)

    fun update(
        liveEntities: List<RenderEntity>,
        xTileProvider: (RenderEntity) -> Float,
        yTileProvider: (RenderEntity) -> Float,
        flipXProvider: (Int) -> Boolean,
        nowNs: Long,
    ): List<GhostRenderState> {
        val liveMobileIds = HashSet<Int>(liveEntities.size)
        for (e in liveEntities) {
            if ((e.kind == EntitySpriteMapper.KIND_UNIT && !EntitySpriteMapper.isCivilian(e.kind, e.typeId)) ||
                e.kind == EntitySpriteMapper.KIND_MONSTER
            ) {
                if (e.hpBp <= 0) {
                    if (!active.containsKey(e.id)) {
                        active[e.id] = GhostSnapshot(
                            id = e.id,
                            kind = e.kind,
                            typeId = e.typeId,
                            xTile = xTileProvider(e),
                            yTile = yTileProvider(e),
                            level = e.level,
                            team = e.team,
                            flipX = flipXProvider(e.id),
                            deathNs = nowNs,
                        )
                    }
                } else {
                    liveMobileIds.add(e.id)
                    lastSeen[e.id] = GhostSnapshot(
                        id = e.id,
                        kind = e.kind,
                        typeId = e.typeId,
                        xTile = xTileProvider(e),
                        yTile = yTileProvider(e),
                        level = e.level,
                        team = e.team,
                        flipX = flipXProvider(e.id),
                        deathNs = nowNs,
                    )
                    // In case id got recycled live
                    active.remove(e.id)
                }
            }
        }

        // Any previously live unit/monster missing from CDRB enters ghost cache
        val prevIt = lastSeen.entries.iterator()
        while (prevIt.hasNext()) {
            val (id, snap) = prevIt.next()
            if (!liveMobileIds.contains(id)) {
                if (!active.containsKey(id)) {
                    active[id] = snap.copy(deathNs = nowNs)
                }
                prevIt.remove()
            }
        }

        val out = ArrayList<GhostRenderState>(active.size)
        val ghostIt = active.entries.iterator()
        while (ghostIt.hasNext()) {
            val (_, snap) = ghostIt.next()
            val elapsed = nowNs - snap.deathNs
            if (elapsed >= durationNs) {
                ghostIt.remove()
                continue
            }
            val progress = (elapsed.toFloat() / durationNs.toFloat()).coerceIn(0f, 1f)
            out.add(
                GhostRenderState(
                    snapshot = snap,
                    alpha = (1f - progress).coerceIn(0f, 1f),
                    tiltDeg = 90f * progress,
                ),
            )
        }
        return out
    }

    fun clear() {
        lastSeen.clear()
        active.clear()
    }

    private val lastSeen = HashMap<Int, GhostSnapshot>(64)

    companion object {
        const val DEFAULT_DURATION_NS = 400_000_000L
    }
}
