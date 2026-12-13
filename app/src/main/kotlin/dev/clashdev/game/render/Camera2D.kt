package dev.clashdev.game.render

import kotlin.math.floor

/**
 * 2D Isometric camera (64x32 diamond tiles at 1.0x zoom; zoom clamped 0.5x..2.0x per SPEC §30.2 & §30.7).
 */
class Camera2D {
    @Volatile
    var viewportWidth: Int = 1280

    @Volatile
    var viewportHeight: Int = 720

    @Volatile
    var camWorldX: Float = 0f

    @Volatile
    var camWorldY: Float = 640f

    @Volatile
    var zoom: Float = 1.15f

    fun setViewport(w: Int, h: Int) {
        viewportWidth = w.coerceAtLeast(1)
        viewportHeight = h.coerceAtLeast(1)
    }

    fun panByScreenDelta(dxPx: Float, dyPx: Float) {
        camWorldX -= dxPx / zoom
        camWorldY -= dyPx / zoom
        clampWorld()
    }

    fun zoomBy(factor: Float) {
        zoom = (zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    fun focusTile(tileX: Float, tileY: Float) {
        camWorldX = tileToWorldX(tileX, tileY)
        camWorldY = tileToWorldY(tileX, tileY)
        clampWorld()
    }

    fun screenToTile(screenX: Float, screenY: Float): Pair<Int, Int> {
        val wx = (screenX - viewportWidth * 0.5f) / zoom + camWorldX
        val wy = (screenY - viewportHeight * 0.5f) / zoom + camWorldY
        val tx = (wx / HALF_TILE_W + wy / HALF_TILE_H) * 0.5f
        val ty = (wy / HALF_TILE_H - wx / HALF_TILE_W) * 0.5f
        return Pair(floor(tx).toInt(), floor(ty).toInt())
    }

    fun worldToScreenX(worldX: Float): Float =
        (worldX - camWorldX) * zoom + viewportWidth * 0.5f

    fun worldToScreenY(worldY: Float): Float =
        (worldY - camWorldY) * zoom + viewportHeight * 0.5f

    private fun clampWorld() {
        camWorldX = camWorldX.coerceIn(-1400f, 1400f)
        camWorldY = camWorldY.coerceIn(-100f, 1400f)
    }

    companion object {
        const val HALF_TILE_W = 32f
        const val HALF_TILE_H = 16f
        const val MIN_ZOOM = 0.5f
        const val MAX_ZOOM = 2.0f

        fun tileToWorldX(tileX: Float, tileY: Float): Float = (tileX - tileY) * HALF_TILE_W
        fun tileToWorldY(tileX: Float, tileY: Float): Float = (tileX + tileY) * HALF_TILE_H
    }
}
