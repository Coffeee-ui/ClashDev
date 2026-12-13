package dev.clashdev.game.util

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import kotlin.math.max
import kotlin.math.min

interface Clock {
    fun elapsedRealtimeMs(): Long
    fun wallMs(): Long
    fun bootCount(): Int
}

class AndroidClock(private val context: Context) : Clock {
    override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()

    override fun wallMs(): Long = System.currentTimeMillis()

    override fun bootCount(): Int =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
}

object OfflineDeltaCalculator {
    const val DEFAULT_MAX_PROCESS_SEC: Long = 2_592_000L

    /**
     * Computes clamped offline delta in whole seconds per SPEC §24.1.
     */
    fun computeRawDeltaSec(
        savedEpochMs: Long,
        savedElapsedMs: Long,
        savedBootCount: Int,
        nowEpochMs: Long,
        nowElapsedMs: Long,
        nowBootCount: Int,
        maxProcessSec: Long = DEFAULT_MAX_PROCESS_SEC,
    ): Long {
        if (savedEpochMs <= 0L && savedElapsedMs <= 0L) {
            return 0L
        }
        val rawSec = if (
            nowBootCount != -1 &&
            nowBootCount == savedBootCount &&
            nowElapsedMs >= savedElapsedMs
        ) {
            (nowElapsedMs - savedElapsedMs) / 1000L
        } else {
            max(0L, nowEpochMs - savedEpochMs) / 1000L
        }
        return min(max(0L, rawSec), maxProcessSec)
    }
}
