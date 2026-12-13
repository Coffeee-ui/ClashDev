package dev.clashdev.game.render

import dev.clashdev.game.data.MapTerrainConfig
import dev.clashdev.game.data.TerrainRect
import kotlin.math.max
import kotlin.math.sin

data class PlacementOverlay(
    val active: Boolean = false,
    val tiles: List<Pair<Int, Int>> = emptyList(),
    val width: Int = 1,
    val height: Int = 1,
    val valid: Boolean = false,
)

data class DropFeedbackMarker(
    val tx: Int,
    val ty: Int,
    val valid: Boolean,
    val createdMs: Long,
)

/**
 * Procedural isometric placeholder renderer matching SPEC §30.7 and DESIGN.md §7, §9, §11, §13.
 */
class PlaceholderSprites {
    private val terrainCache = Array(40 * 40) { TERRAIN_OPEN }
    private var terrainBuilt = false

    fun buildTerrain(config: MapTerrainConfig) {
        terrainCache.fill(TERRAIN_OPEN)
        fun paint(r: TerrainRect, code: Int, overrideShore: Boolean = false) {
            for (y in r.y0.coerceAtLeast(0)..r.y1.coerceAtMost(config.height - 1)) {
                for (x in r.x0.coerceAtLeast(0)..r.x1.coerceAtMost(config.width - 1)) {
                    val idx = y * 40 + x
                    if (terrainCache[idx] == TERRAIN_OPEN || (overrideShore && terrainCache[idx] == TERRAIN_SHORE)) {
                        terrainCache[idx] = code
                    }
                }
            }
        }
        config.forest.forEach { paint(it, TERRAIN_FOREST) }
        config.rock.forEach { paint(it, TERRAIN_ROCK) }
        config.shore.forEach { paint(it, TERRAIN_SHORE) }
        config.water.forEach { paint(it, TERRAIN_WATER, overrideShore = true) }
        paint(config.goldVein, TERRAIN_GOLD_VEIN)
        paint(config.grass, TERRAIN_GRASS)
        terrainBuilt = true
    }

    fun drawPass1Terrain(
        batch: SpriteBatch,
        cam: Camera2D,
        overlay: PlacementOverlay,
        selectedEntity: RenderEntity?,
        entities: List<RenderEntity> = emptyList(),
        openGrassOnly: Boolean = false,
        showDeployBand: Boolean = false,
        dropFeedbacks: List<DropFeedbackMarker> = emptyList(),
        nowMs: Long = 0L,
        colorblind: Boolean = false,
        density: Float = 1f,
    ) {
        if (!terrainBuilt && !openGrassOnly) return
        for (y in 0 until 40) {
            for (x in 0 until 40) {
                val code = if (openGrassOnly) TERRAIN_GRASS else terrainCache[y * 40 + x]
                val checker = ((x + y) and 1) == 0
                val (r, g, b) = terrainColor(code, checker)
                drawIsoDiamond(batch, cam, x.toFloat(), y.toFloat(), 1f, 1f, r, g, b, 1f)
                if (showDeployBand) {
                    val edgeDist = minOf(x, y, 39 - x, 39 - y)
                    val walkable = openGrassOnly || (code != TERRAIN_ROCK && code != TERRAIN_WATER)
                    if (edgeDist <= 1 && walkable) {
                        drawIsoDiamond(batch, cam, x.toFloat(), y.toFloat(), 1f, 1f, 0.85f, 0.26f, 0.26f, 0.14f)
                    }
                }
            }
        }

        // Subtle grass grid lines
        val gridMin = if (openGrassOnly) 0 else 4
        val gridMax = if (openGrassOnly) 40 else 36
        for (i in gridMin..gridMax) {
            val sx0 = cam.worldToScreenX(Camera2D.tileToWorldX(i.toFloat(), gridMin.toFloat()))
            val sy0 = cam.worldToScreenY(Camera2D.tileToWorldY(i.toFloat(), gridMin.toFloat()))
            val sx1 = cam.worldToScreenX(Camera2D.tileToWorldX(i.toFloat(), gridMax.toFloat()))
            val sy1 = cam.worldToScreenY(Camera2D.tileToWorldY(i.toFloat(), gridMax.toFloat()))
            batch.drawLine(sx0, sy0, sx1, sy1, 1f, 0.16f, 0.25f, 0.18f, 0.35f)

            val rx0 = cam.worldToScreenX(Camera2D.tileToWorldX(gridMin.toFloat(), i.toFloat()))
            val ry0 = cam.worldToScreenY(Camera2D.tileToWorldY(gridMin.toFloat(), i.toFloat()))
            val rx1 = cam.worldToScreenX(Camera2D.tileToWorldX(gridMax.toFloat(), i.toFloat()))
            val ry1 = cam.worldToScreenY(Camera2D.tileToWorldY(gridMax.toFloat(), i.toFloat()))
            batch.drawLine(rx0, ry0, rx1, ry1, 1f, 0.16f, 0.25f, 0.18f, 0.35f)
        }

        // Pulsing red dashed deploy perimeter line along inner boundary of outer 2-tile band (DESIGN §12, §14)
        if (showDeployBand) {
            val recentInvalid = dropFeedbacks.any { !it.valid && (nowMs - it.createdMs) <= 350L }
            val alpha = if (recentInvalid || colorblind) {
                0.98f
            } else {
                0.55f + 0.30f * sin(nowMs / 240.0).toFloat()
            }
            val lineW = when {
                colorblind -> max(3f * density, (if (recentInvalid) 3.8f else 3.0f) * cam.zoom)
                recentInvalid -> 3.5f * cam.zoom
                else -> 2.2f * cam.zoom
            }
            fun drawDashedTileEdge(x0: Float, y0: Float, x1: Float, y1: Float, steps: Int) {
                for (s in 0 until steps) {
                    val t0 = s.toFloat() / steps
                    val t1 = (s + 0.55f) / steps
                    val ax = x0 + (x1 - x0) * t0
                    val ay = y0 + (y1 - y0) * t0
                    val bx = x0 + (x1 - x0) * t1
                    val by = y0 + (y1 - y0) * t1
                    val sx0 = cam.worldToScreenX(Camera2D.tileToWorldX(ax, ay))
                    val sy0 = cam.worldToScreenY(Camera2D.tileToWorldY(ax, ay))
                    val sx1 = cam.worldToScreenX(Camera2D.tileToWorldX(bx, by))
                    val sy1 = cam.worldToScreenY(Camera2D.tileToWorldY(bx, by))
                    if (colorblind) {
                        batch.drawLine(sx0, sy0, sx1, sy1, lineW + 1.5f * density, 0.98f, 0.98f, 0.98f, alpha)
                    }
                    batch.drawLine(sx0, sy0, sx1, sy1, lineW, 0.85f, 0.26f, 0.26f, alpha)
                }
            }
            drawDashedTileEdge(2f, 2f, 38f, 2f, 24)
            drawDashedTileEdge(38f, 2f, 38f, 38f, 24)
            drawDashedTileEdge(38f, 38f, 2f, 38f, 24)
            drawDashedTileEdge(2f, 38f, 2f, 2f, 24)
        }

        if (selectedEntity != null) {
            val tx = selectedEntity.xMt / 1000f
            val ty = selectedEntity.yMt / 1000f
            drawIsoDiamond(
                batch,
                cam,
                tx,
                ty,
                selectedEntity.wTiles.toFloat(),
                selectedEntity.hTiles.toFloat(),
                0.96f,
                0.72f,
                0.18f,
                0.42f,
            )
        }

        if (overlay.active) {
            val r = if (overlay.valid) 0.18f else 0.85f
            val g = if (overlay.valid) 0.62f else 0.26f
            val b = if (overlay.valid) 0.36f else 0.26f
            for ((tx, ty) in overlay.tiles) {
                drawIsoDiamond(
                    batch,
                    cam,
                    tx.toFloat(),
                    ty.toFloat(),
                    overlay.width.toFloat(),
                    overlay.height.toFloat(),
                    r,
                    g,
                    b,
                    0.55f,
                )
            }
        }

        // Destroyed building rubble decals (Pass 1 per DESIGN §7 & §11)
        for (e in entities) {
            if (e.kind == 1 && (e.flags and 4) != 0 && e.typeId != 9) {
                drawIsoDiamond(
                    batch,
                    cam,
                    e.xMt / 1000f,
                    e.yMt / 1000f,
                    e.wTiles.toFloat(),
                    e.hTiles.toFloat(),
                    0.30f,
                    0.27f,
                    0.25f,
                    0.92f,
                )
            }
        }

        // Valid green drop ring (250 ms) / Invalid red ✗ marker (350 ms) (DESIGN §12)
        for (fb in dropFeedbacks) {
            val age = nowMs - fb.createdMs
            val cx = fb.tx + 0.5f
            val cy = fb.ty + 0.5f
            if (fb.valid && age in 0..250L) {
                val frac = age / 250f
                val rad = (0.35f + frac * 0.55f)
                val a = (1f - frac).coerceIn(0f, 1f)
                val sx0 = cam.worldToScreenX(Camera2D.tileToWorldX(cx - rad, cy - rad))
                val sy0 = cam.worldToScreenY(Camera2D.tileToWorldY(cx - rad, cy - rad))
                val sx1 = cam.worldToScreenX(Camera2D.tileToWorldX(cx + rad, cy - rad))
                val sy1 = cam.worldToScreenY(Camera2D.tileToWorldY(cx + rad, cy - rad))
                val sx2 = cam.worldToScreenX(Camera2D.tileToWorldX(cx + rad, cy + rad))
                val sy2 = cam.worldToScreenY(Camera2D.tileToWorldY(cx + rad, cy + rad))
                val sx3 = cam.worldToScreenX(Camera2D.tileToWorldX(cx - rad, cy + rad))
                val sy3 = cam.worldToScreenY(Camera2D.tileToWorldY(cx - rad, cy + rad))
                val lw = 2.5f * cam.zoom
                batch.drawLine(sx0, sy0, sx1, sy1, lw, 0.18f, 0.62f, 0.36f, a)
                batch.drawLine(sx1, sy1, sx2, sy2, lw, 0.18f, 0.62f, 0.36f, a)
                batch.drawLine(sx2, sy2, sx3, sy3, lw, 0.18f, 0.62f, 0.36f, a)
                batch.drawLine(sx3, sy3, sx0, sy0, lw, 0.18f, 0.62f, 0.36f, a)
            } else if (!fb.valid && age in 0..350L) {
                val a = (1f - age / 350f).coerceIn(0f, 1f)
                val sx = cam.worldToScreenX(Camera2D.tileToWorldX(cx, cy))
                val sy = cam.worldToScreenY(Camera2D.tileToWorldY(cx, cy))
                val arm = 10f * cam.zoom
                val lw = 3f * cam.zoom
                batch.drawLine(sx - arm, sy - arm, sx + arm, sy + arm, lw, 0.85f, 0.26f, 0.26f, a)
                batch.drawLine(sx + arm, sy - arm, sx - arm, sy + arm, lw, 0.85f, 0.26f, 0.26f, a)
            }
        }
    }

    fun drawPass2Entity(batch: SpriteBatch, cam: Camera2D, e: RenderEntity, nowMs: Long) {
        val tx = e.xMt / 1000f
        val ty = e.yMt / 1000f
        when (e.kind) {
            1 -> {
                if ((e.flags and 4) == 0 || e.typeId == 9) {
                    drawBuildingPrism(batch, cam, e, tx, ty, nowMs)
                }
            }
            2 -> {
                if (e.typeId >= 101) {
                    drawCivilian(batch, cam, e, tx, ty, nowMs)
                } else {
                    drawCombatUnit(batch, cam, e, tx, ty, nowMs)
                }
            }
            3 -> drawMonster(batch, cam, e, tx, ty, nowMs)
        }
    }

    fun drawPass3Fx(batch: SpriteBatch, cam: Camera2D, entities: List<RenderEntity>, nowMs: Long) {
        val phase = ((nowMs / 180L) % 4L).toInt()
        for (e in entities) {
            if (e.kind == 1 && (e.flags and 2) != 0) {
                // Construction sparks (DESIGN §11)
                val cx = cam.worldToScreenX(Camera2D.tileToWorldX(e.xMt / 1000f + e.wTiles * 0.5f, e.yMt / 1000f + e.hTiles * 0.5f))
                val cy = cam.worldToScreenY(Camera2D.tileToWorldY(e.xMt / 1000f + e.wTiles * 0.5f, e.yMt / 1000f + e.hTiles * 0.5f)) - 14f * cam.zoom
                val off = (phase - 1.5f) * 6f * cam.zoom
                batch.drawRect(cx + off, cy - phase * 3f * cam.zoom, 4f * cam.zoom, 4f * cam.zoom, 0.96f, 0.72f, 0.18f, 0.9f)
            } else if (e.kind == 1 && (e.flags and 4) == 0 && e.hpBp in 1..5000) {
                // Damaged building smoke (DESIGN §11)
                val cx = cam.worldToScreenX(Camera2D.tileToWorldX(e.xMt / 1000f + e.wTiles * 0.5f, e.yMt / 1000f + e.hTiles * 0.5f))
                val cy = cam.worldToScreenY(Camera2D.tileToWorldY(e.xMt / 1000f + e.wTiles * 0.5f, e.yMt / 1000f + e.hTiles * 0.5f)) - (16f + phase * 4f) * cam.zoom
                batch.drawRect(cx - 4f * cam.zoom, cy, 8f * cam.zoom, 8f * cam.zoom, 0.55f, 0.58f, 0.62f, 0.55f)
            } else if (e.kind == 1 && e.typeId == 9 && e.state == 0) {
                // Active Ancient Gold Mine glint
                val cx = cam.worldToScreenX(Camera2D.tileToWorldX(e.xMt / 1000f + 2f, e.yMt / 1000f + 2f))
                val cy = cam.worldToScreenY(Camera2D.tileToWorldY(e.xMt / 1000f + 2f, e.yMt / 1000f + 2f)) - 22f * cam.zoom
                val alpha = 0.4f + 0.5f * ((phase % 2).toFloat())
                batch.drawRect(cx - 3f * cam.zoom, cy, 5f * cam.zoom, 5f * cam.zoom, 0.96f, 0.85f, 0.25f, alpha)
            } else if (e.kind == 4) {
                // Projectile (SPEC §30.7, DESIGN §7)
                val sx = cam.worldToScreenX(Camera2D.tileToWorldX(e.xMt / 1000f, e.yMt / 1000f))
                val sy = cam.worldToScreenY(Camera2D.tileToWorldY(e.xMt / 1000f, e.yMt / 1000f))
                val isMortar = e.state == 1 || e.typeId == 5
                val arcLift = if (isMortar) 18f * cam.zoom else 6f * cam.zoom
                val sz = (if (isMortar) 7f else if (e.typeId == 4) 6f else 4f) * cam.zoom
                val (pr, pg, pb) = when (e.typeId) {
                    4 -> Triple(0.25f, 0.28f, 0.32f) // Cannonball
                    5 -> Triple(0.95f, 0.45f, 0.16f) // Mortar shell
                    2 -> Triple(0.75f, 0.88f, 0.96f) // Bolt
                    else -> Triple(0.96f, 0.86f, 0.45f) // Arrow/stone
                }
                if (isMortar) {
                    batch.drawRect(sx - sz * 0.4f, sy - sz * 0.2f, sz * 0.8f, sz * 0.4f, 0f, 0f, 0f, 0.30f)
                }
                batch.drawRect(sx - sz * 0.5f, sy - arcLift - sz * 0.5f, sz, sz, pr, pg, pb, 1f)
            } else if (e.kind == 5) {
                // Combat FX (shield block, hit splinter, boss cleave, hero rally aura)
                val sx = cam.worldToScreenX(Camera2D.tileToWorldX(e.xMt / 1000f, e.yMt / 1000f))
                val sy = cam.worldToScreenY(Camera2D.tileToWorldY(e.xMt / 1000f, e.yMt / 1000f))
                when (e.typeId) {
                    1 -> {
                        val s = 12f * cam.zoom
                        batch.drawRect(sx - s * 0.5f, sy - s * 1.1f, s, s, 0.11f, 0.78f, 0.86f, 0.85f)
                    }
                    3 -> {
                        val rad = 36f * cam.zoom
                        batch.drawRect(sx - rad, sy - rad * 0.5f, rad * 2f, rad, 0.85f, 0.26f, 0.26f, 0.30f)
                    }
                    4 -> {
                        drawIsoDiamond(batch, cam, e.xMt / 1000f - 3f, e.yMt / 1000f - 3f, 6f, 6f, 0.96f, 0.72f, 0.18f, 0.22f)
                    }
                    5 -> {
                        // UNIT_LEVEL_UP golden chevron burst (DESIGN §12)
                        val lift = (phase * 5f + 14f) * cam.zoom
                        val cw = 9f * cam.zoom
                        val ch = 6f * cam.zoom
                        val lw = 2.5f * cam.zoom
                        batch.drawLine(sx - cw, sy - lift + ch, sx, sy - lift, lw, 0.96f, 0.72f, 0.18f, 0.95f)
                        batch.drawLine(sx, sy - lift, sx + cw, sy - lift + ch, lw, 0.96f, 0.72f, 0.18f, 0.95f)
                    }
                    else -> {
                        val s = 7f * cam.zoom
                        batch.drawRect(sx - s * 0.5f, sy - s, s, s, 0.96f, 0.85f, 0.45f, 0.85f)
                    }
                }
            }
        }
    }

    fun drawPass4Overlays(
        batch: SpriteBatch,
        cam: Camera2D,
        entities: List<RenderEntity>,
        selectedId: Int?,
        colorblind: Boolean,
    ) {
        for (e in entities) {
            val isSelected = (selectedId != null && e.id == selectedId) || ((e.flags and 1) != 0)
            if (e.kind == 1 && (e.hpBp < 10000 || isSelected) && (e.flags and 4) == 0 && e.state != 3) {
                val tx = e.xMt / 1000f + e.wTiles * 0.5f
                val ty = e.yMt / 1000f + e.hTiles * 0.5f
                val sx = cam.worldToScreenX(Camera2D.tileToWorldX(tx, ty))
                val sy = cam.worldToScreenY(Camera2D.tileToWorldY(tx, ty)) -
                    (12f * max(e.wTiles, e.hTiles) + 18f) * cam.zoom
                val barW = 44f * cam.zoom
                val barH = 5f * cam.zoom
                drawHpBar(batch, sx, sy, barW, barH, e.hpBp, e.team == 0, colorblind)
            } else if ((e.kind == 2 && e.typeId < 101 || e.kind == 3) && e.hpBp < 10000) {
                val sx = cam.worldToScreenX(Camera2D.tileToWorldX(e.xMt / 1000f, e.yMt / 1000f))
                val sy = cam.worldToScreenY(Camera2D.tileToWorldY(e.xMt / 1000f, e.yMt / 1000f)) - 28f * cam.zoom
                val barW = 28f * cam.zoom
                val barH = 4f * cam.zoom
                drawHpBar(batch, sx, sy, barW, barH, e.hpBp, e.team == 0, colorblind)
            }
        }
    }

    private fun drawHpBar(
        batch: SpriteBatch,
        centerX: Float,
        topY: Float,
        barW: Float,
        barH: Float,
        hpBp: Int,
        friendly: Boolean,
        colorblind: Boolean,
    ) {
        val frac = (hpBp / 10000f).coerceIn(0f, 1f)
        val x0 = centerX - barW * 0.5f
        val fillW = barW * frac
        batch.drawRect(x0 - 1f, topY - 1f, barW + 2f, barH + 2f, 0.06f, 0.08f, 0.11f, 0.9f)
        val (r, g, b) = if (friendly) Triple(0.18f, 0.62f, 0.36f) else Triple(0.85f, 0.26f, 0.26f)
        batch.drawRect(x0, topY, fillW, barH, r, g, b, 1f)
        if (colorblind && !friendly && fillW > 0.5f) {
            val xEnd = x0 + fillW
            val stripeW = max(barH * 0.45f, 1.5f)
            val step = max(barH * 1.35f, 4.0f)
            var offset = 0f
            while (offset < fillW + barH) {
                val t0 = (x0 + offset).coerceIn(x0, xEnd)
                val t1 = (x0 + offset + stripeW).coerceIn(x0, xEnd)
                val b0 = (x0 + offset - barH).coerceIn(x0, xEnd)
                val b1 = (x0 + offset - barH + stripeW).coerceIn(x0, xEnd)
                if (t1 > t0 || b1 > b0) {
                    batch.drawQuad(
                        t0, topY,
                        t1, topY,
                        b1, topY + barH,
                        b0, topY + barH,
                        0.98f, 0.98f, 0.98f, 0.88f,
                    )
                }
                offset += step
            }
        }
    }

    private fun drawBuildingPrism(
        batch: SpriteBatch,
        cam: Camera2D,
        e: RenderEntity,
        tx: Float,
        ty: Float,
        nowMs: Long,
    ) {
        val w = e.wTiles.toFloat()
        val h = e.hTiles.toFloat()
        // Drop shadow (DESIGN §7: alpha 0.28)
        drawIsoDiamond(batch, cam, tx + 0.15f, ty + 0.15f, w, h, 0f, 0f, 0f, 0.28f)

        val isRuined = (e.flags and 4) != 0 || e.state == 3
        val isConstructing = (e.flags and 2) != 0 || e.state == 1 || e.state == 2
        val recoilLift = if (e.anim == 1) 4f * cam.zoom else 0f
        val prismHeight = if (isRuined) {
            6f * cam.zoom
        } else if (e.typeId == 3) {
            14f * cam.zoom
        } else {
            (12f * max(e.wTiles, e.hTiles) * cam.zoom) - recoilLift
        }

        val (topR, topG, topB) = buildingColor(e.typeId, isRuined)
        val alpha = if (isConstructing) 0.85f else 1f

        val nX = cam.worldToScreenX(Camera2D.tileToWorldX(tx, ty))
        val nY = cam.worldToScreenY(Camera2D.tileToWorldY(tx, ty))
        val eX = cam.worldToScreenX(Camera2D.tileToWorldX(tx + w, ty))
        val eY = cam.worldToScreenY(Camera2D.tileToWorldY(tx + w, ty))
        val sX = cam.worldToScreenX(Camera2D.tileToWorldX(tx + w, ty + h))
        val sY = cam.worldToScreenY(Camera2D.tileToWorldY(tx + w, ty + h))
        val wX = cam.worldToScreenX(Camera2D.tileToWorldX(tx, ty + h))
        val wY = cam.worldToScreenY(Camera2D.tileToWorldY(tx, ty + h))

        // Left face (W -> S)
        batch.drawQuad(
            wX, wY - prismHeight,
            sX, sY - prismHeight,
            sX, sY,
            wX, wY,
            topR * 0.72f, topG * 0.72f, topB * 0.72f, alpha,
        )
        // Right face (S -> E)
        batch.drawQuad(
            sX, sY - prismHeight,
            eX, eY - prismHeight,
            eX, eY,
            sX, sY,
            topR * 0.54f, topG * 0.54f, topB * 0.54f, alpha,
        )
        // Top diamond
        batch.drawQuad(
            nX, nY - prismHeight,
            eX, eY - prismHeight,
            sX, sY - prismHeight,
            wX, wY - prismHeight,
            topR, topG, topB, alpha,
        )

        if (isConstructing) {
            // Amber scaffold framing (DESIGN §11)
            val pulse = 0.65f + 0.25f * sin((nowMs / 250.0)).toFloat()
            batch.drawLine(wX, wY - prismHeight, sX, sY - prismHeight, 2f * cam.zoom, 0.90f, 0.54f, 0.12f, pulse)
            batch.drawLine(sX, sY - prismHeight, eX, eY - prismHeight, 2f * cam.zoom, 0.90f, 0.54f, 0.12f, pulse)
            batch.drawLine(sX, sY, sX, sY - prismHeight, 2f * cam.zoom, 0.90f, 0.54f, 0.12f, pulse)
        }

        // Level pips (SPEC §30.7)
        if (!isRuined && e.level > 0 && e.typeId != 2) {
            val pipSize = 4f * cam.zoom
            val startX = sX - ((e.level - 1) * pipSize * 0.8f)
            val pipY = nY - prismHeight + (sY - nY) * 0.45f
            for (lv in 0 until e.level) {
                batch.drawRect(
                    startX + lv * pipSize * 1.5f - pipSize * 0.5f,
                    pipY,
                    pipSize,
                    pipSize,
                    0.96f,
                    0.96f,
                    0.98f,
                    0.95f,
                )
            }
        }
    }

    private fun drawCivilian(
        batch: SpriteBatch,
        cam: Camera2D,
        e: RenderEntity,
        tx: Float,
        ty: Float,
        nowMs: Long,
    ) {
        val sx = cam.worldToScreenX(Camera2D.tileToWorldX(tx, ty))
        val sy = cam.worldToScreenY(Camera2D.tileToWorldY(tx, ty))
        val bob = if (e.anim == 1) {
            sin((nowMs + e.id * 90L) / 140.0).toFloat() * 3.5f * cam.zoom
        } else {
            0f
        }
        val sz = 7f * cam.zoom
        // Shadow
        batch.drawRect(sx - sz, sy - sz * 0.3f, sz * 2f, sz * 0.7f, 0f, 0f, 0f, 0.28f)

        val (r, g, b) = when (e.typeId) {
            101 -> Triple(0.83f, 0.66f, 0.26f) // Chief (gold cloak)
            102 -> Triple(0.90f, 0.54f, 0.12f) // Builder (amber)
            103 -> Triple(0.35f, 0.78f, 0.42f) // Farmer (green)
            104 -> Triple(0.11f, 0.78f, 0.86f) // Fisherman (cyan)
            else -> Triple(0.96f, 0.72f, 0.18f) // Gold miner (bright gold)
        }
        // Body
        batch.drawRect(sx - sz * 0.7f, sy - sz * 2.0f + bob, sz * 1.4f, sz * 1.7f, r, g, b, 1f)
        // Head
        batch.drawRect(sx - sz * 0.45f, sy - sz * 2.8f + bob, sz * 0.9f, sz * 0.85f, 0.96f, 0.85f, 0.72f, 1f)
    }

    private fun drawCombatUnit(
        batch: SpriteBatch,
        cam: Camera2D,
        e: RenderEntity,
        tx: Float,
        ty: Float,
        nowMs: Long,
    ) {
        val sx = cam.worldToScreenX(Camera2D.tileToWorldX(tx, ty))
        val sy = cam.worldToScreenY(Camera2D.tileToWorldY(tx, ty))
        val isHero = (e.flags and 8) != 0 || e.typeId == 1
        val scale = if (isHero) 1.25f else 1.0f
        val hopOffset = when (e.anim) {
            2 -> -10f * cam.zoom // Mortar knockback hop (DESIGN §8)
            1 -> sin((nowMs + e.id * 70L) / 90.0).toFloat() * 3.5f * cam.zoom
            else -> sin((nowMs + e.id * 110L) / 160.0).toFloat() * 1.5f * cam.zoom
        }
        val sz = 8f * cam.zoom * scale
        batch.drawRect(sx - sz, sy - sz * 0.35f, sz * 2f, sz * 0.75f, 0f, 0f, 0f, 0.28f)
        if (isHero) {
            batch.drawRect(sx - sz * 1.3f, sy - sz * 0.55f, sz * 2.6f, sz * 1.1f, 0.96f, 0.72f, 0.18f, 0.28f)
        }
        val (r, g, b) = if (isHero) {
            Triple(0.96f, 0.72f, 0.18f)
        } else if (e.team == 0) {
            when (e.typeId) {
                5, 3 -> Triple(0.24f, 0.52f, 0.88f) // Tanks (Spartan/Knight)
                6, 7 -> Triple(0.18f, 0.72f, 0.45f) // Ranged (Archer/Xbow)
                8, 9 -> Triple(0.20f, 0.75f, 0.85f) // Cavalry
                else -> Triple(0.32f, 0.62f, 0.92f)
            }
        } else {
            Triple(0.85f, 0.32f, 0.32f)
        }
        batch.drawRect(sx - sz * 0.85f, sy - sz * 2.1f + hopOffset, sz * 1.7f, sz * 1.8f, r, g, b, 1f)
        // Level tier trim pip (Tier I slate, Tier II blue, Tier III gold)
        val (tr, tg, tb) = when {
            e.level >= 5 -> Triple(0.83f, 0.66f, 0.26f)
            e.level >= 3 -> Triple(0.23f, 0.51f, 0.96f)
            else -> Triple(0.58f, 0.64f, 0.72f)
        }
        batch.drawRect(sx - sz * 0.65f, sy - sz * 2.85f + hopOffset, sz * 1.3f, sz * 0.75f, tr, tg, tb, 1f)
    }

    private fun drawMonster(
        batch: SpriteBatch,
        cam: Camera2D,
        e: RenderEntity,
        tx: Float,
        ty: Float,
        nowMs: Long,
    ) {
        val sx = cam.worldToScreenX(Camera2D.tileToWorldX(tx, ty))
        val sy = cam.worldToScreenY(Camera2D.tileToWorldY(tx, ty))
        val isBoss = (e.flags and 16) != 0 || e.typeId >= 5
        val scale = if (isBoss) 1.5f else if (e.typeId == 4) 1.2f else 0.95f
        val hopOffset = when (e.anim) {
            2 -> -10f * cam.zoom
            1 -> sin((nowMs + e.id * 70L) / 90.0).toFloat() * 4.0f * cam.zoom
            else -> sin((nowMs + e.id * 110L) / 160.0).toFloat() * 1.5f * cam.zoom
        }
        val sz = 8.5f * cam.zoom * scale
        batch.drawRect(sx - sz, sy - sz * 0.35f, sz * 2f, sz * 0.75f, 0f, 0f, 0f, 0.28f)
        val enraged = isBoss && e.hpBp < 3000
        val (r, g, b) = when {
            enraged -> Triple(0.95f, 0.22f, 0.22f)
            isBoss -> Triple(0.58f, 0.20f, 0.52f)
            e.typeId == 4 -> Triple(0.45f, 0.32f, 0.26f)
            e.typeId == 3 -> Triple(0.48f, 0.44f, 0.48f)
            else -> Triple(0.28f, 0.62f, 0.24f)
        }
        batch.drawRect(sx - sz * 0.85f, sy - sz * 2.1f + hopOffset, sz * 1.7f, sz * 1.8f, r, g, b, 1f)
        if ((e.flags and 32) != 0) {
            batch.drawRect(sx - sz * 0.5f, sy - sz * 2.5f + hopOffset, sz, sz * 0.5f, 0.96f, 0.52f, 0.14f, 0.9f)
        }
    }

    private fun drawIsoDiamond(
        batch: SpriteBatch,
        cam: Camera2D,
        tx: Float,
        ty: Float,
        w: Float,
        h: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
    ) {
        val nX = cam.worldToScreenX(Camera2D.tileToWorldX(tx, ty))
        val nY = cam.worldToScreenY(Camera2D.tileToWorldY(tx, ty))
        val eX = cam.worldToScreenX(Camera2D.tileToWorldX(tx + w, ty))
        val eY = cam.worldToScreenY(Camera2D.tileToWorldY(tx + w, ty))
        val sX = cam.worldToScreenX(Camera2D.tileToWorldX(tx + w, ty + h))
        val sY = cam.worldToScreenY(Camera2D.tileToWorldY(tx + w, ty + h))
        val wX = cam.worldToScreenX(Camera2D.tileToWorldX(tx, ty + h))
        val wY = cam.worldToScreenY(Camera2D.tileToWorldY(tx, ty + h))
        batch.drawQuad(nX, nY, eX, eY, sX, sY, wX, wY, r, g, b, a)
    }

    private fun terrainColor(code: Int, checker: Boolean): Triple<Float, Float, Float> {
        val delta = if (checker) 0.025f else 0f
        return when (code) {
            TERRAIN_FOREST -> Triple(0.13f + delta, 0.34f + delta, 0.19f + delta)
            TERRAIN_ROCK -> Triple(0.39f + delta, 0.43f + delta, 0.49f + delta)
            TERRAIN_WATER -> Triple(0.11f + delta, 0.42f + delta, 0.64f + delta)
            TERRAIN_SHORE -> Triple(0.76f + delta, 0.68f + delta, 0.47f + delta)
            TERRAIN_GOLD_VEIN -> Triple(0.65f + delta, 0.50f + delta, 0.22f + delta)
            TERRAIN_GRASS -> Triple(0.24f + delta, 0.50f + delta, 0.27f + delta)
            else -> Triple(0.19f + delta, 0.38f + delta, 0.21f + delta)
        }
    }

    private fun buildingColor(typeId: Int, isRuined: Boolean): Triple<Float, Float, Float> {
        if (isRuined) return Triple(0.38f, 0.34f, 0.28f)
        return when (typeId) {
            1 -> Triple(0.86f, 0.68f, 0.22f)            // Town Hall (core gold)
            2 -> Triple(0.55f, 0.62f, 0.72f)            // Builder Hut (slate/support)
            3 -> Triple(0.58f, 0.61f, 0.66f)            // Wall (grey)
            4 -> Triple(0.24f, 0.52f, 0.88f)            // Barracks (military blue)
            5, 6, 7, 8 -> Triple(0.22f, 0.64f, 0.38f)   // Resource generators (green)
            9 -> Triple(0.95f, 0.74f, 0.18f)            // Ancient Gold Mine (gold)
            10, 11, 12 -> Triple(0.84f, 0.28f, 0.28f)   // Defenses (red)
            else -> Triple(0.42f, 0.22f, 0.48f)         // Enemy structures
        }
    }

    companion object {
        private const val TERRAIN_OPEN = 0
        private const val TERRAIN_FOREST = 1
        private const val TERRAIN_ROCK = 2
        private const val TERRAIN_WATER = 3
        private const val TERRAIN_SHORE = 4
        private const val TERRAIN_GRASS = 5
        private const val TERRAIN_GOLD_VEIN = 6
    }
}
