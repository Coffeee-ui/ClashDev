package dev.clashdev.game

import dev.clashdev.game.util.OfflineDeltaCalculator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ClockOfflineDeltaTest {
    @Test
    fun sameBootCountUsesMonotonicElapsedRealtimeAndIgnoresWallTampering() {
        val delta = OfflineDeltaCalculator.computeRawDeltaSec(
            savedEpochMs = 1_000_000L,
            savedElapsedMs = 100_000L,
            savedBootCount = 5,
            nowEpochMs = 999_999_000L, // wall clock tampered forward
            nowElapsedMs = 460_000L,   // +360s real elapsed
            nowBootCount = 5,
        )
        assertEquals(360L, delta)
    }

    @Test
    fun rebootFallsBackToClampedWallClockDelta() {
        val delta = OfflineDeltaCalculator.computeRawDeltaSec(
            savedEpochMs = 1_000_000L,
            savedElapsedMs = 500_000L,
            savedBootCount = 5,
            nowEpochMs = 1_600_000L, // +600s wall clock
            nowElapsedMs = 12_000L,  // reset after reboot
            nowBootCount = 6,
        )
        assertEquals(600L, delta)
    }

    @Test
    fun unknownBootCountOrBackwardsMonotonicClockFallsBackSafely() {
        val unknownBoot = OfflineDeltaCalculator.computeRawDeltaSec(
            savedEpochMs = 2_000_000L,
            savedElapsedMs = 100_000L,
            savedBootCount = -1,
            nowEpochMs = 2_120_000L,
            nowElapsedMs = 150_000L,
            nowBootCount = -1,
        )
        assertEquals(120L, unknownBoot)

        val backwardsWall = OfflineDeltaCalculator.computeRawDeltaSec(
            savedEpochMs = 2_000_000L,
            savedElapsedMs = 100_000L,
            savedBootCount = 3,
            nowEpochMs = 1_500_000L, // backwards wall clock
            nowElapsedMs = 50_000L,  // backwards monotonic clock
            nowBootCount = 3,
        )
        assertEquals(0L, backwardsWall)
    }

    @Test
    fun deltaClampsTo30DayMaxProcessSec() {
        val delta = OfflineDeltaCalculator.computeRawDeltaSec(
            savedEpochMs = 1_000L,
            savedElapsedMs = 1_000L,
            savedBootCount = 2,
            nowEpochMs = 10_000_000_000L,
            nowElapsedMs = 5_000_000_000L,
            nowBootCount = 2,
            maxProcessSec = 2_592_000L,
        )
        assertEquals(2_592_000L, delta)
    }
}
