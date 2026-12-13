package dev.clashdev.game.render

import kotlin.math.abs

data class InterpTrack(
    val id: Int,
    var kind: Int,
    var typeId: Int,
    var prevXMt: Int,
    var prevYMt: Int,
    var currXMt: Int,
    var currYMt: Int,
    var lastMoveHoldUntilNs: Long = 0L,
    var speedTilesPerSec: Float = 0f,
)

/**
 * Pure-Kotlin 20 Hz -> 60 FPS sub-tick interpolator with EMA tick interval estimation,
 * pause freeze, resume snap, large-displacement teleport snap, and 150 ms move hysteresis.
 */
class SubTickInterpolator(
    private val defaultTickDtNs: Long = DEFAULT_TICK_DT_NS,
    private val moveEpsilonMt: Int = DEFAULT_MOVE_EPSILON_MT,
    private val moveHoldNs: Long = DEFAULT_MOVE_HOLD_NS,
    private val snapDisplacementMt: Int = DEFAULT_SNAP_DISPLACEMENT_MT,
) {
    private val tracks = HashMap<Int, InterpTrack>(128)
    private var lastSnapshotRecvNs: Long = 0L
    private var hasSnapshot: Boolean = false
    private var tickDtNs: Long = defaultTickDtNs
    private var paused: Boolean = false
    private var frozenAlpha: Float = 1f
    private val seenIds = HashSet<Int>(128)

    fun currentTickDtNs(): Long = tickDtNs

    fun setPaused(isPaused: Boolean, nowNs: Long) {
        if (isPaused && !paused) {
            frozenAlpha = computeAlphaUnpaused(nowNs)
            paused = true
        } else if (!isPaused && paused) {
            paused = false
            resetOnResume(nowNs)
        }
    }

    fun resetOnResume(nowNs: Long) {
        lastSnapshotRecvNs = nowNs
        frozenAlpha = 1f
        for (track in tracks.values) {
            track.prevXMt = track.currXMt
            track.prevYMt = track.currYMt
            track.lastMoveHoldUntilNs = 0L
        }
    }

    fun onSnapshotReceived(entities: List<RenderEntity>, nowNs: Long) {
        if (hasSnapshot && nowNs > lastSnapshotRecvNs) {
            val measured = (nowNs - lastSnapshotRecvNs).coerceIn(MIN_TICK_DT_NS, MAX_TICK_DT_NS)
            // EMA weighted over ~4 snapshots (alpha = 0.4)
            tickDtNs = ((tickDtNs * 6L + measured * 4L) / 10L).coerceIn(MIN_TICK_DT_NS, MAX_TICK_DT_NS)
        }
        lastSnapshotRecvNs = nowNs
        hasSnapshot = true

        seenIds.clear()
        val snapSq = snapDisplacementMt.toLong() * snapDisplacementMt.toLong()
        val dtSec = (tickDtNs / 1_000_000_000f).coerceAtLeast(0.01f)

        for (e in entities) {
            seenIds.add(e.id)
            val existing = tracks[e.id]
            if (existing == null || existing.kind != e.kind || existing.typeId != e.typeId) {
                tracks[e.id] = InterpTrack(
                    id = e.id,
                    kind = e.kind,
                    typeId = e.typeId,
                    prevXMt = e.xMt,
                    prevYMt = e.yMt,
                    currXMt = e.xMt,
                    currYMt = e.yMt,
                )
            } else {
                val dx = (e.xMt - existing.currXMt).toLong()
                val dy = (e.yMt - existing.currYMt).toLong()
                val distSq = dx * dx + dy * dy
                if (distSq > snapSq) {
                    existing.prevXMt = e.xMt
                    existing.prevYMt = e.yMt
                    existing.currXMt = e.xMt
                    existing.currYMt = e.yMt
                    existing.speedTilesPerSec = 0f
                } else {
                    existing.prevXMt = existing.currXMt
                    existing.prevYMt = existing.currYMt
                    existing.currXMt = e.xMt
                    existing.currYMt = e.yMt
                    if (abs(dx) > moveEpsilonMt || abs(dy) > moveEpsilonMt) {
                        existing.lastMoveHoldUntilNs = nowNs + moveHoldNs
                        val distTiles = kotlin.math.sqrt(distSq.toFloat()) / 1000f
                        existing.speedTilesPerSec = distTiles / dtSec
                    } else if (nowNs > existing.lastMoveHoldUntilNs) {
                        existing.speedTilesPerSec = 0f
                    }
                }
            }
        }

        val it = tracks.keys.iterator()
        while (it.hasNext()) {
            if (!seenIds.contains(it.next())) {
                it.remove()
            }
        }
    }

    fun currentAlpha(nowNs: Long): Float =
        if (paused) frozenAlpha else computeAlphaUnpaused(nowNs)

    private fun computeAlphaUnpaused(nowNs: Long): Float {
        if (!hasSnapshot || tickDtNs <= 0L) return 1f
        return ((nowNs - lastSnapshotRecvNs).toFloat() / tickDtNs.toFloat()).coerceIn(0f, 1f)
    }

    fun getTrack(id: Int): InterpTrack? = tracks[id]

    fun sampleXTile(id: Int, fallbackXMt: Int, alpha: Float): Float {
        val t = tracks[id] ?: return fallbackXMt / 1000f
        return (t.prevXMt + (t.currXMt - t.prevXMt) * alpha) / 1000f
    }

    fun sampleYTile(id: Int, fallbackYMt: Int, alpha: Float): Float {
        val t = tracks[id] ?: return fallbackYMt / 1000f
        return (t.prevYMt + (t.currYMt - t.prevYMt) * alpha) / 1000f
    }

    fun isMoving(id: Int, nowNs: Long): Boolean {
        val t = tracks[id] ?: return false
        return nowNs <= t.lastMoveHoldUntilNs
    }

    companion object {
        const val DEFAULT_TICK_DT_NS = 50_000_000L
        const val MIN_TICK_DT_NS = 10_000_000L
        const val MAX_TICK_DT_NS = 100_000_000L
        const val DEFAULT_MOVE_EPSILON_MT = 20
        const val DEFAULT_MOVE_HOLD_NS = 150_000_000L
        const val DEFAULT_SNAP_DISPLACEMENT_MT = 3000
    }
}
