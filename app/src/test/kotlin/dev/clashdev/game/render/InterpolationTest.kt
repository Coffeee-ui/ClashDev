package dev.clashdev.game.render

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InterpolationTest {
    private fun entity(id: Int, xMt: Int, yMt: Int, kind: Int = EntitySpriteMapper.KIND_UNIT, typeId: Int = 2) =
        RenderEntity(id = id, kind = kind, typeId = typeId, xMt = xMt, yMt = yMt, hpBp = 10000)

    @Test
    fun `alpha clamps cleanly between 0 and 1 across tick interval`() {
        val interp = SubTickInterpolator()
        interp.onSnapshotReceived(listOf(entity(1, 1000, 1000)), 1_000_000_000L)
        assertEquals(0f, interp.currentAlpha(1_000_000_000L), 0.001f)
        assertEquals(0.5f, interp.currentAlpha(1_025_000_000L), 0.001f)
        assertEquals(1f, interp.currentAlpha(1_080_000_000L), 0.001f)
    }

    @Test
    fun `ema tick interval tracks real spacing and clamps to 10ms_100ms`() {
        val interp = SubTickInterpolator()
        var t = 1_000_000_000L
        interp.onSnapshotReceived(listOf(entity(1, 1000, 1000)), t)
        repeat(10) {
            t += 200_000_000L // 200ms should clamp at MAX_TICK_DT_NS (100ms)
            interp.onSnapshotReceived(listOf(entity(1, 1100, 1000)), t)
        }
        assertTrue(interp.currentTickDtNs() <= SubTickInterpolator.MAX_TICK_DT_NS)

        repeat(15) {
            t += 5_000_000L // 5ms should clamp at MIN_TICK_DT_NS (10ms)
            interp.onSnapshotReceived(listOf(entity(1, 1200, 1000)), t)
        }
        assertTrue(interp.currentTickDtNs() >= SubTickInterpolator.MIN_TICK_DT_NS)
    }

    @Test
    fun `pause freezes alpha and resume snaps without extrapolating`() {
        val interp = SubTickInterpolator()
        interp.onSnapshotReceived(listOf(entity(1, 1000, 1000)), 1_000_000_000L)
        interp.onSnapshotReceived(listOf(entity(1, 2000, 1000)), 1_050_000_000L)
        val pausedAt = 1_075_000_000L // midpoint -> 0.5
        interp.setPaused(true, pausedAt)
        assertEquals(0.5f, interp.currentAlpha(pausedAt + 400_000_000L), 0.001f)

        interp.setPaused(false, pausedAt + 500_000_000L)
        assertEquals(2.0f, interp.sampleXTile(1, 2000, interp.currentAlpha(pausedAt + 500_000_000L)), 0.001f)
    }

    @Test
    fun `teleport displacement over 3 tiles snaps immediately and 150ms move hold prevents flicker`() {
        val interp = SubTickInterpolator()
        interp.onSnapshotReceived(listOf(entity(1, 1000, 1000)), 1_000_000_000L)
        // +200 mt triggers move hold for 150 ms
        interp.onSnapshotReceived(listOf(entity(1, 1200, 1000)), 1_050_000_000L)
        assertTrue(interp.isMoving(1, 1_100_000_000L))
        // Stationary tick still within 150 ms hold stays moving
        interp.onSnapshotReceived(listOf(entity(1, 1200, 1000)), 1_120_000_000L)
        assertTrue(interp.isMoving(1, 1_180_000_000L))
        assertFalse(interp.isMoving(1, 1_250_000_000L))

        // Displacement > 3000 mt snaps prev = curr
        interp.onSnapshotReceived(listOf(entity(1, 5000, 1000)), 1_300_000_000L)
        assertEquals(5.0f, interp.sampleXTile(1, 5000, 0f), 0.001f)
    }
}
