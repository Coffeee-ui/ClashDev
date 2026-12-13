package dev.clashdev.game.render

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WalkBounceTest {
    @Test
    fun `stationary locks to frame 0 and moving advances 500ms stride hop cycle`() {
        val wb = WalkBounce()
        val stat = wb.update(1, moving = false, dtSec = 0.25f)
        assertEquals(0, stat.frame)
        assertEquals(0f, stat.offsetY, 0.001f)
        assertEquals(0f, stat.tiltDeg, 0.001f)

        // At 0.125s (t = 0.25) -> frame 1, sin(0.5pi) = 1.0 -> peak negative hop -3.5f
        val f1 = wb.update(1, moving = true, dtSec = 0.125f, actualSpeedTilesPerSec = WalkBounce.DEFAULT_NOMINAL_SPEED)
        assertEquals(1, f1.frame)
        assertEquals(-WalkBounce.HOP_AMPLITUDE_PX, f1.offsetY, 0.05f)

        // Another +0.25s (t = 0.75) -> frame 3, abs(sin(1.5pi)) = 1.0 -> peak negative hop -3.5f
        val f3 = wb.update(1, moving = true, dtSec = 0.25f, actualSpeedTilesPerSec = WalkBounce.DEFAULT_NOMINAL_SPEED)
        assertEquals(3, f3.frame)
        assertEquals(-WalkBounce.HOP_AMPLITUDE_PX, f3.offsetY, 0.05f)

        // Stopping immediately resets back to stationary frame 0
        val stopped = wb.update(1, moving = false, dtSec = 0.016f)
        assertEquals(0, stopped.frame)
        assertEquals(0f, stopped.offsetY, 0.001f)
        assertTrue(f3.tiltDeg < -1.5f)
    }
}
