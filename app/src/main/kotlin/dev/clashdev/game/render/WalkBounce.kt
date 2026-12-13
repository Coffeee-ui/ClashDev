package dev.clashdev.game.render

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

data class WalkBounceSample(
    val cycleT: Float,
    val frame: Int,
    val offsetY: Float,
    val tiltDeg: Float,
)

/**
 * Pure-Kotlin 4-frame walk cycle + stride hop + tilt calculator (Prompt §4.3).
 */
class WalkBounce(
    private val baseCycleSec: Float = DEFAULT_CYCLE_SEC,
    private val nominalSpeedTilesPerSec: Float = DEFAULT_NOMINAL_SPEED,
) {
    private val cycles = HashMap<Int, Float>(128)

    fun update(
        entityId: Int,
        moving: Boolean,
        dtSec: Float,
        actualSpeedTilesPerSec: Float = nominalSpeedTilesPerSec,
    ): WalkBounceSample {
        if (!moving) {
            cycles[entityId] = 0f
            return STATIONARY
        }
        val ratio = if (actualSpeedTilesPerSec > 0.001f && nominalSpeedTilesPerSec > 0.001f) {
            (actualSpeedTilesPerSec / nominalSpeedTilesPerSec).coerceIn(0.5f, 1.5f)
        } else {
            1f
        }
        var t = cycles[entityId] ?: 0f
        if (dtSec > 0f) {
            t = (t + (dtSec / baseCycleSec) * ratio) % 1f
            if (t < 0f) t += 1f
        }
        cycles[entityId] = t
        val frame = floor(t * 4f).toInt().coerceIn(0, 3)
        val rad = (t * 2f * PI).toFloat()
        val offsetY = -abs(sin(rad)) * HOP_AMPLITUDE_PX
        val tilt = TILT_AMPLITUDE_DEG * sin(rad)
        return WalkBounceSample(t, frame, offsetY, tilt)
    }

    fun remove(entityId: Int) {
        cycles.remove(entityId)
    }

    companion object {
        const val DEFAULT_CYCLE_SEC = 0.50f
        const val DEFAULT_NOMINAL_SPEED = 2.5f
        const val HOP_AMPLITUDE_PX = 3.5f
        const val TILT_AMPLITUDE_DEG = 2.0f
        val STATIONARY = WalkBounceSample(0f, 0, 0f, 0f)
    }
}
