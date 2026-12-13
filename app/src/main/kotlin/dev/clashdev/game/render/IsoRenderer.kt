package dev.clashdev.game.render

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.SystemClock
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import dev.clashdev.game.BuildConfig
import dev.clashdev.game.data.MapTerrainConfig
import dev.clashdev.game.data.TerrainRect
import dev.clashdev.game.engine.EngineHost
import dev.clashdev.game.engine.PopupKind
import dev.clashdev.game.engine.WorldPopupEvent
import dev.clashdev.game.session.GameSessionMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class ScreenFloatingPopup(
    val id: Long,
    val kind: PopupKind,
    val amount: Long,
    val screenX: Float,
    val screenY: Float,
    val alpha: Float,
)

private data class ActiveWorldPopup(
    val id: Long,
    val tileX: Float,
    val tileY: Float,
    val kind: PopupKind,
    val amount: Long,
    val createdNs: Long,
)

/**
 * 60 FPS OpenGL ES 3.0 4-pass Painter's Algorithm isometric renderer (SPEC §30.7, DESIGN §7).
 */
class IsoRenderer(
    private val context: Context,
    private val engineHost: EngineHost,
    private val density: Float = 1f,
) : GLSurfaceView.Renderer {
    val camera = Camera2D()
    private val batch = SpriteBatch()
    private val atlasLoader = AssetAtlasLoader(context)
    private val placeholder = PlaceholderSprites()
    private val renderBuffer = RenderBuffer()
    private val interpolator = SubTickInterpolator()
    private val walkBounce = WalkBounce()
    private val animMachine = AnimStateMachine()
    private val ghostCache = GhostCache()

    private val terrainGrid = IntArray(40 * 40)
    private var terrainBuilt = false
    private var lastAppliedTerrain: MapTerrainConfig? = null

    private var lastSnapshotUpdateMs: Long = -1L
    private var lastFrameNs: Long = 0L
    private var lastSessionMode: GameSessionMode = GameSessionMode.BASE
    private var repairSparkleUntilNs: Long = 0L

    private val wallLookup = HashMap<Long, RenderEntity>(128)
    private val maxRemainingByProject = HashMap<String, Int>(16)
    private val scaffoldStageByEntity = HashMap<Int, Int>(16)
    private val sortItems = ArrayList<DepthSorter.Item<RenderEntity>>(192)
    private val ghostSortItems = ArrayList<DepthSorter.Item<GhostRenderState>>(32)
    private val seenIdsScratch = HashSet<Int>(192)

    private val pendingPopupDrain = ArrayList<WorldPopupEvent>(32)
    private val activePopups = ArrayList<ActiveWorldPopup>(MAX_POPUPS)
    private val _floatingPopups = MutableStateFlow<List<ScreenFloatingPopup>>(emptyList())
    val floatingPopups: StateFlow<List<ScreenFloatingPopup>> = _floatingPopups.asStateFlow()

    @Volatile
    private var placementOverlay = PlacementOverlay()

    @Volatile
    var selectedEntityNumericId: Int? = null

    @Volatile
    var colorblindMode: Boolean = false

    @Volatile
    var campaignOpenGrassMode: Boolean = false

    @Volatile
    var showDeployBand: Boolean = false

    private val dropFeedbackLock = Any()
    private val dropFeedbacks = ArrayList<DropFeedbackMarker>()

    private var perfFrames = 0
    private var perfWindowStartNs = 0L

    @Volatile
    var lastMeasuredFps: Int = 60
        private set

    @Volatile
    var lastDrawCallCount: Int = 0
        private set

    fun pushDeployFeedback(tx: Int, ty: Int, valid: Boolean) {
        val now = SystemClock.elapsedRealtime()
        synchronized(dropFeedbackLock) {
            dropFeedbacks.removeAll { now - it.createdMs > 500L }
            dropFeedbacks.add(DropFeedbackMarker(tx, ty, valid, now))
        }
    }

    fun setPlacementOverlay(overlay: PlacementOverlay) {
        placementOverlay = overlay
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.08f, 0.14f, 0.11f, 1.0f)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        batch.init()
        atlasLoader.loadAll(engineHost.spriteOverridesDir)
        lastFrameNs = System.nanoTime()
        perfWindowStartNs = lastFrameNs
        perfFrames = 0
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        camera.setViewport(width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        val nowNs = System.nanoTime()
        val nowMs = SystemClock.elapsedRealtime()
        val dtSec = if (lastFrameNs == 0L) 0.016f else ((nowNs - lastFrameNs).coerceIn(1_000_000L, 100_000_000L) / 1_000_000_000f)
        lastFrameNs = nowNs

        val terrainCfg = engineHost.terrain.value
        if (terrainCfg != null && terrainCfg !== lastAppliedTerrain) {
            lastAppliedTerrain = terrainCfg
            buildTerrainGrid(terrainCfg)
            placeholder.buildTerrain(terrainCfg)
        }

        val currentMode = engineHost.sessionMode.value
        if (currentMode != lastSessionMode) {
            ghostCache.clear()
        }
        if (lastSessionMode == GameSessionMode.RAID && currentMode == GameSessionMode.BASE) {
            repairSparkleUntilNs = nowNs + REPAIR_SPARKLE_NS
        }
        lastSessionMode = currentMode

        val paused = engineHost.battlePaused.value || !engineHost.isForegroundState
        interpolator.setPaused(paused, nowNs)

        val snap = engineHost.getLatestRenderSnapshot()
        if (snap != null && snap.updatedElapsedMs != lastSnapshotUpdateMs) {
            lastSnapshotUpdateMs = snap.updatedElapsedMs
            renderBuffer.parse(snap.bytes, snap.byteLength)
            interpolator.onSnapshotReceived(renderBuffer.entities, nowNs)
        }

        val alpha = interpolator.currentAlpha(nowNs)
        val entities = renderBuffer.entities

        // Map construction progress stages from EngineHost queue (OQ-011)
        scaffoldStageByEntity.clear()
        val activeProjects = engineHost.queue.value.activeProjects
        for (proj in activeProjects) {
            val numericId = proj.buildingId.substringAfterLast('_').toIntOrNull() ?: continue
            val prevMax = maxRemainingByProject[proj.projectId] ?: proj.displayRemainingSec.coerceAtLeast(1)
            val total = maxOf(prevMax, proj.displayRemainingSec, 1)
            maxRemainingByProject[proj.projectId] = total
            val stage = if (proj.displayRemainingSec >= total && prevMax == proj.displayRemainingSec) {
                2
            } else {
                val progress = 1f - (proj.displayRemainingSec.toFloat() / total.toFloat())
                when {
                    progress < 0.33f -> 1
                    progress < 0.67f -> 2
                    else -> 3
                }
            }
            scaffoldStageByEntity[numericId] = stage
        }

        val selected = selectedEntityNumericId?.let { id -> entities.firstOrNull { it.id == id } }
        val dropSnapshot = synchronized(dropFeedbackLock) {
            dropFeedbacks.removeAll { nowMs - it.createdMs > 500L }
            if (dropFeedbacks.isEmpty()) emptyList() else dropFeedbacks.toList()
        }

        batch.begin(camera.viewportWidth, camera.viewportHeight)

        // PASS 1: Terrain tiles + grid + placement overlay + deploy perimeter + drop markers
        drawPass1Terrain(nowMs, selected, entities, dropSnapshot)

        // PASS 2: Rubble footprints & Rally ground decals
        drawPass2Decals(entities, alpha)

        // PASS 3: Depth-sorted active/damaged buildings, scaffolds, civilians, units, monsters & dying ghosts
        drawPass3Entities(entities, alpha, dtSec, nowNs, nowMs, currentMode)

        // PASS 4: Airborne projectiles, world FX & world-space HP bars
        drawPass4AirAndOverlays(entities, alpha, nowNs, nowMs, selected?.id)

        batch.flush()
        lastDrawCallCount = batch.drawCallCount

        updateFloatingPopups(nowNs)

        perfFrames++
        if (nowNs - perfWindowStartNs >= PERF_LOG_INTERVAL_NS) {
            val secs = (nowNs - perfWindowStartNs) / 1_000_000_000f
            lastMeasuredFps = (perfFrames / secs).roundToInt()
            if (BuildConfig.DEBUG) {
                Log.d(
                    PERF_TAG,
                    "fps=$lastMeasuredFps drawCalls=$lastDrawCallCount missingKeys=${atlasLoader.missingKeyCount()} entities=${entities.size}",
                )
            }
            perfFrames = 0
            perfWindowStartNs = nowNs
        }
    }

    private fun drawPass1Terrain(
        nowMs: Long,
        selected: RenderEntity?,
        entities: List<RenderEntity>,
        dropSnapshot: List<DropFeedbackMarker>,
    ) {
        val worldAtlas = atlasLoader.worldAtlas
        if (worldAtlas == null || (!terrainBuilt && !campaignOpenGrassMode)) {
            placeholder.drawPass1Terrain(
                batch, camera, placementOverlay, selected, entities,
                campaignOpenGrassMode, showDeployBand, dropSnapshot, nowMs, colorblindMode, density,
            )
            return
        }

        val waterFrame = ((nowMs / 500L) and 1L).toInt()
        val scale = camera.zoom
        for (y in 0 until 40) {
            for (x in 0 until 40) {
                val code = if (campaignOpenGrassMode) TERRAIN_GRASS else terrainGrid[y * 40 + x]
                val regionKey = terrainKeyFor(code, x, y, waterFrame)
                val resolved = atlasLoader.resolveWorld(regionKey)
                val sx = camera.worldToScreenX(Camera2D.tileToWorldX(x + 0.5f, y + 0.5f))
                val sy = camera.worldToScreenY(Camera2D.tileToWorldY(x + 0.5f, y + 0.5f))
                if (resolved != null) {
                    batch.drawRegion(resolved.first.textureId, resolved.second, sx, sy, scale)
                }
                if (code == TERRAIN_FOREST) {
                    val treeKey = if (((x * 7 + y * 13) and 1) == 0) {
                        "terrain/forest_tree_01"
                    } else {
                        "terrain/forest_tree_02"
                    }
                    atlasLoader.resolveWorld(treeKey)?.let { (atlas, reg) ->
                        batch.drawRegion(atlas.textureId, reg, sx, sy, scale)
                    }
                }
                if (showDeployBand) {
                    val edgeDist = minOf(x, y, 39 - x, 39 - y)
                    val walkable = campaignOpenGrassMode || (code != TERRAIN_ROCK && code != TERRAIN_WATER)
                    if (edgeDist <= 1 && walkable) {
                        atlasLoader.resolveWorld("terrain/deploy_perimeter_tile")?.let { (atlas, reg) ->
                            batch.drawRegion(atlas.textureId, reg, sx, sy, scale, alpha = 0.65f)
                        }
                    }
                }
            }
        }

        // Subtle grid + deploy band dashed border + selection + placement + drop feedback
        drawTerrainLinesAndOverlays(nowMs, selected, dropSnapshot)
    }

    private fun drawTerrainLinesAndOverlays(
        nowMs: Long,
        selected: RenderEntity?,
        dropFeedbacks: List<DropFeedbackMarker>,
    ) {
        val gridMin = if (campaignOpenGrassMode) 0 else 4
        val gridMax = if (campaignOpenGrassMode) 40 else 36
        for (i in gridMin..gridMax) {
            val sx0 = camera.worldToScreenX(Camera2D.tileToWorldX(i.toFloat(), gridMin.toFloat()))
            val sy0 = camera.worldToScreenY(Camera2D.tileToWorldY(i.toFloat(), gridMin.toFloat()))
            val sx1 = camera.worldToScreenX(Camera2D.tileToWorldX(i.toFloat(), gridMax.toFloat()))
            val sy1 = camera.worldToScreenY(Camera2D.tileToWorldY(i.toFloat(), gridMax.toFloat()))
            batch.drawLine(sx0, sy0, sx1, sy1, 1f, 0.14f, 0.22f, 0.16f, 0.22f)

            val rx0 = camera.worldToScreenX(Camera2D.tileToWorldX(gridMin.toFloat(), i.toFloat()))
            val ry0 = camera.worldToScreenY(Camera2D.tileToWorldY(gridMin.toFloat(), i.toFloat()))
            val rx1 = camera.worldToScreenX(Camera2D.tileToWorldX(gridMax.toFloat(), i.toFloat()))
            val ry1 = camera.worldToScreenY(Camera2D.tileToWorldY(gridMax.toFloat(), i.toFloat()))
            batch.drawLine(rx0, ry0, rx1, ry1, 1f, 0.14f, 0.22f, 0.16f, 0.22f)
        }

        if (showDeployBand) {
            val recentInvalid = dropFeedbacks.any { !it.valid && (nowMs - it.createdMs) <= 350L }
            val alpha = if (recentInvalid || colorblindMode) {
                0.98f
            } else {
                0.55f + 0.30f * sin(nowMs / 240.0).toFloat()
            }
            val lineW = when {
                colorblindMode -> maxOf(3f * density, (if (recentInvalid) 3.8f else 3.0f) * camera.zoom)
                recentInvalid -> 3.5f * camera.zoom
                else -> 2.2f * camera.zoom
            }
            fun drawDashedEdge(x0: Float, y0: Float, x1: Float, y1: Float, steps: Int) {
                for (s in 0 until steps) {
                    val t0 = s.toFloat() / steps
                    val t1 = (s + 0.55f) / steps
                    val sx0 = camera.worldToScreenX(Camera2D.tileToWorldX(x0 + (x1 - x0) * t0, y0 + (y1 - y0) * t0))
                    val sy0 = camera.worldToScreenY(Camera2D.tileToWorldY(x0 + (x1 - x0) * t0, y0 + (y1 - y0) * t0))
                    val sx1 = camera.worldToScreenX(Camera2D.tileToWorldX(x0 + (x1 - x0) * t1, y0 + (y1 - y0) * t1))
                    val sy1 = camera.worldToScreenY(Camera2D.tileToWorldY(x0 + (x1 - x0) * t1, y0 + (y1 - y0) * t1))
                    if (colorblindMode) {
                        batch.drawLine(sx0, sy0, sx1, sy1, lineW + 1.5f * density, 0.98f, 0.98f, 0.98f, alpha)
                    }
                    batch.drawLine(sx0, sy0, sx1, sy1, lineW, 0.85f, 0.26f, 0.26f, alpha)
                }
            }
            drawDashedEdge(2f, 2f, 38f, 2f, 24)
            drawDashedEdge(38f, 2f, 38f, 38f, 24)
            drawDashedEdge(38f, 38f, 2f, 38f, 24)
            drawDashedEdge(2f, 38f, 2f, 2f, 24)
        }

        if (selected != null) {
            drawIsoOutlineHighlight(selected.xMt / 1000f, selected.yMt / 1000f, selected.wTiles.toFloat(), selected.hTiles.toFloat(), 0.95f, 0.82f, 0.47f, 0.45f)
        }

        val overlay = placementOverlay
        if (overlay.active) {
            val r = if (overlay.valid) 0.18f else 0.85f
            val g = if (overlay.valid) 0.62f else 0.26f
            val b = if (overlay.valid) 0.36f else 0.26f
            for ((tx, ty) in overlay.tiles) {
                drawIsoOutlineHighlight(tx.toFloat(), ty.toFloat(), overlay.width.toFloat(), overlay.height.toFloat(), r, g, b, 0.50f)
            }
        }

        for (fb in dropFeedbacks) {
            val age = nowMs - fb.createdMs
            val cx = fb.tx + 0.5f
            val cy = fb.ty + 0.5f
            if (fb.valid && age in 0..250L) {
                val frac = age / 250f
                val rad = 0.35f + frac * 0.55f
                val a = (1f - frac).coerceIn(0f, 1f)
                val p0x = camera.worldToScreenX(Camera2D.tileToWorldX(cx - rad, cy - rad))
                val p0y = camera.worldToScreenY(Camera2D.tileToWorldY(cx - rad, cy - rad))
                val p1x = camera.worldToScreenX(Camera2D.tileToWorldX(cx + rad, cy - rad))
                val p1y = camera.worldToScreenY(Camera2D.tileToWorldY(cx + rad, cy - rad))
                val p2x = camera.worldToScreenX(Camera2D.tileToWorldX(cx + rad, cy + rad))
                val p2y = camera.worldToScreenY(Camera2D.tileToWorldY(cx + rad, cy + rad))
                val p3x = camera.worldToScreenX(Camera2D.tileToWorldX(cx - rad, cy + rad))
                val p3y = camera.worldToScreenY(Camera2D.tileToWorldY(cx - rad, cy + rad))
                val lw = 2.5f * camera.zoom
                batch.drawLine(p0x, p0y, p1x, p1y, lw, 0.18f, 0.62f, 0.36f, a)
                batch.drawLine(p1x, p1y, p2x, p2y, lw, 0.18f, 0.62f, 0.36f, a)
                batch.drawLine(p2x, p2y, p3x, p3y, lw, 0.18f, 0.62f, 0.36f, a)
                batch.drawLine(p3x, p3y, p0x, p0y, lw, 0.18f, 0.62f, 0.36f, a)
            } else if (!fb.valid && age in 0..350L) {
                val a = (1f - age / 350f).coerceIn(0f, 1f)
                val sx = camera.worldToScreenX(Camera2D.tileToWorldX(cx, cy))
                val sy = camera.worldToScreenY(Camera2D.tileToWorldY(cx, cy))
                val arm = 10f * camera.zoom
                val lw = 3f * camera.zoom
                batch.drawLine(sx - arm, sy - arm, sx + arm, sy + arm, lw, 0.85f, 0.26f, 0.26f, a)
                batch.drawLine(sx + arm, sy - arm, sx - arm, sy + arm, lw, 0.85f, 0.26f, 0.26f, a)
            }
        }
    }

    private fun drawIsoOutlineHighlight(tx: Float, ty: Float, w: Float, h: Float, r: Float, g: Float, b: Float, a: Float) {
        val nX = camera.worldToScreenX(Camera2D.tileToWorldX(tx, ty))
        val nY = camera.worldToScreenY(Camera2D.tileToWorldY(tx, ty))
        val eX = camera.worldToScreenX(Camera2D.tileToWorldX(tx + w, ty))
        val eY = camera.worldToScreenY(Camera2D.tileToWorldY(tx + w, ty))
        val sX = camera.worldToScreenX(Camera2D.tileToWorldX(tx + w, ty + h))
        val sY = camera.worldToScreenY(Camera2D.tileToWorldY(tx + w, ty + h))
        val wX = camera.worldToScreenX(Camera2D.tileToWorldX(tx, ty + h))
        val wY = camera.worldToScreenY(Camera2D.tileToWorldY(tx, ty + h))
        batch.drawQuad(nX, nY, eX, eY, sX, sY, wX, wY, r, g, b, a)
    }

    private fun drawPass2Decals(entities: List<RenderEntity>, alpha: Float) {
        val inBattle = lastSessionMode != GameSessionMode.BASE
        val scale = camera.zoom
        for (e in entities) {
            if (e.kind == EntitySpriteMapper.KIND_BUILDING) {
                val isRuined = (e.flags and EntitySpriteMapper.FLAG_RUINED) != 0 || e.state == 3
                val isGoldMineUnrestored = e.typeId == EntitySpriteMapper.ANCIENT_GOLD_MINE_TYPE_ID &&
                    (e.level <= 0 || (isRuined && !inBattle))
                if ((e.hpBp <= 0 || isRuined) && !isGoldMineUnrestored) {
                    val key = EntitySpriteMapper.rubbleKey(e.wTiles, e.hTiles)
                    val resolved = atlasLoader.resolveWorld(key)
                    if (resolved != null) {
                        val cx = e.xMt / 1000f + e.wTiles * 0.5f
                        val cy = e.yMt / 1000f + e.hTiles * 0.5f
                        val sx = camera.worldToScreenX(Camera2D.tileToWorldX(cx, cy))
                        val sy = camera.worldToScreenY(Camera2D.tileToWorldY(cx, cy))
                        batch.drawRegion(resolved.first.textureId, resolved.second, sx, sy, scale)
                    }
                }
            } else if (e.kind == EntitySpriteMapper.KIND_FX && e.typeId == 4) {
                val resolved = atlasLoader.resolveWorld("projectiles_fx/fx_rally_aura")
                if (resolved != null) {
                    val x = interpolator.sampleXTile(e.id, e.xMt, alpha)
                    val y = interpolator.sampleYTile(e.id, e.yMt, alpha)
                    val sx = camera.worldToScreenX(Camera2D.tileToWorldX(x, y))
                    val sy = camera.worldToScreenY(Camera2D.tileToWorldY(x, y))
                    batch.drawRegion(resolved.first.textureId, resolved.second, sx, sy, scale * 1.4f, alpha = 0.72f)
                }
            }
        }
    }

    private fun drawPass3Entities(
        entities: List<RenderEntity>,
        alpha: Float,
        dtSec: Float,
        nowNs: Long,
        nowMs: Long,
        mode: GameSessionMode,
    ) {
        val inBattle = mode != GameSessionMode.BASE
        val isRaid = mode == GameSessionMode.RAID || mode == GameSessionMode.LAN_ATTACK
        val propFrame = ((nowMs / 450L) and 1L).toInt()

        wallLookup.clear()
        sortItems.clear()
        seenIdsScratch.clear()

        for (e in entities) {
            seenIdsScratch.add(e.id)
            if (e.kind == EntitySpriteMapper.KIND_BUILDING) {
                val isRuined = (e.flags and EntitySpriteMapper.FLAG_RUINED) != 0 || e.state == 3
                val isGoldMineUnrestored = e.typeId == EntitySpriteMapper.ANCIENT_GOLD_MINE_TYPE_ID &&
                    (e.level <= 0 || (isRuined && !inBattle))
                val destroyed = (e.hpBp <= 0 || isRuined) && !isGoldMineUnrestored
                if (!destroyed) {
                    if (e.typeId == EntitySpriteMapper.WALL_TYPE_ID) {
                        val gx = (e.xMt / 1000f).roundToInt()
                        val gy = (e.yMt / 1000f).roundToInt()
                        wallLookup[wallCoordKey(gx, gy)] = e
                    }
                    val depth = DepthSorter.buildingDepthKey(e.xMt / 1000f, e.yMt / 1000f, e.wTiles, e.hTiles)
                    sortItems.add(DepthSorter.Item(e.id, DepthSorter.RANK_BUILDING, depth, e))
                }
            } else if (e.kind == EntitySpriteMapper.KIND_UNIT || e.kind == EntitySpriteMapper.KIND_MONSTER) {
                if (e.hpBp > 0) {
                    val tx = interpolator.sampleXTile(e.id, e.xMt, alpha)
                    val ty = interpolator.sampleYTile(e.id, e.yMt, alpha)
                    val depth = DepthSorter.mobileDepthKey(tx, ty)
                    val rank = DepthSorter.categoryRankFor(e.kind, e.typeId)
                    sortItems.add(DepthSorter.Item(e.id, rank, depth, e))
                }
            }
        }
        animMachine.retainOnly(seenIdsScratch)
        DepthSorter.sortInPlace(sortItems)

        val ghosts = ghostCache.update(
            liveEntities = entities,
            xTileProvider = { interpolator.sampleXTile(it.id, it.xMt, alpha) },
            yTileProvider = { interpolator.sampleYTile(it.id, it.yMt, alpha) },
            flipXProvider = { false },
            nowNs = nowNs,
        )
        ghostSortItems.clear()
        for (g in ghosts) {
            ghostSortItems.add(
                DepthSorter.Item(
                    entityId = g.snapshot.id,
                    categoryRank = DepthSorter.RANK_MOBILE,
                    depthKey = DepthSorter.mobileDepthKey(g.snapshot.xTile, g.snapshot.yTile),
                    payload = g,
                ),
            )
        }
        DepthSorter.sortInPlace(ghostSortItems)

        // Draw dying ghosts first (behind live units cleanly)
        for (item in ghostSortItems) {
            drawGhostEntity(item.payload)
        }

        // Draw sorted buildings & live mobile entities
        for (item in sortItems) {
            val e = item.payload
            if (e.kind == EntitySpriteMapper.KIND_BUILDING) {
                drawBuildingEntity(e, entities, nowNs, nowMs, propFrame, inBattle)
            } else {
                drawMobileEntity(e, entities, alpha, dtSec, nowNs, isRaid)
            }
        }
    }

    private fun drawBuildingEntity(
        e: RenderEntity,
        allEntities: List<RenderEntity>,
        nowNs: Long,
        nowMs: Long,
        propFrame: Int,
        inBattle: Boolean,
    ) {
        val isTurret = e.typeId == EntitySpriteMapper.ARCHER_TOWER_TYPE_ID ||
            e.typeId == EntitySpriteMapper.CANNON_TYPE_ID ||
            e.typeId == EntitySpriteMapper.MORTAR_TYPE_ID
        val targetDir = if (isTurret && e.anim == 1) {
            findNearestTargetScreenDir(e, allEntities)
        } else {
            0f to 0f
        }
        val visual = animMachine.evaluate(
            entityId = e.id,
            kind = e.kind,
            typeId = e.typeId,
            hpBp = e.hpBp,
            anim = e.anim,
            nowNs = nowNs,
            walkSample = WalkBounce.STATIONARY,
            dxTile = 0f,
            dyTile = 0f,
            targetDirWorldX = targetDir.first,
            targetDirWorldY = targetDir.second,
        )

        val stage = scaffoldStageByEntity[e.id] ?: 2
        val spec = EntitySpriteMapper.buildingSprites(
            typeId = e.typeId,
            level = e.level,
            hpBp = e.hpBp,
            wTiles = e.wTiles,
            hTiles = e.hTiles,
            flags = e.flags,
            state = e.state,
            scaffoldStage = stage,
            propFrame = propFrame,
            turretDirIdx = visual.turretDirIndex,
            turretFiring = visual.turretFiring,
            inBattle = inBattle,
        ) ?: return

        val cx = e.xMt / 1000f + e.wTiles * 0.5f
        val cy = e.yMt / 1000f + e.hTiles * 0.5f
        // Snap stationary building origins to whole pixels to prevent shimmer (Prompt §4.0)
        val sx = camera.worldToScreenX(Camera2D.tileToWorldX(cx, cy)).roundToInt().toFloat()
        val sy = camera.worldToScreenY(Camera2D.tileToWorldY(cx, cy)).roundToInt().toFloat()
        val scale = camera.zoom

        val (addR, addG, addB) = when (visual.hitFlash) {
            HitFlashKind.CRIMSON -> Triple(0.65f, 0.08f, 0.08f)
            HitFlashKind.WHITE -> Triple(0.55f, 0.55f, 0.55f)
            HitFlashKind.NONE -> Triple(0f, 0f, 0f)
        }

        val resolvedBase = atlasLoader.resolveWorld(spec.baseKey)
        if (resolvedBase != null) {
            batch.drawRegion(
                resolvedBase.first.textureId,
                resolvedBase.second,
                sx,
                sy,
                scale,
                addR = addR,
                addG = addG,
                addB = addB,
            )
            spec.damageOverlayKey?.let { key ->
                atlasLoader.resolveWorld(key)?.let { (atlas, reg) ->
                    batch.drawRegion(atlas.textureId, reg, sx, sy, scale)
                }
            }
            spec.propOverlayKey?.let { key ->
                atlasLoader.resolveWorld(key)?.let { (atlas, reg) ->
                    batch.drawRegion(atlas.textureId, reg, sx, sy, scale)
                }
            }
            spec.turretKey?.let { key ->
                atlasLoader.resolveWorld(key)?.let { (atlas, reg) ->
                    val turretFlip = e.typeId == EntitySpriteMapper.ARCHER_TOWER_TYPE_ID && visual.flipX
                    batch.drawRegion(
                        atlas.textureId,
                        reg,
                        sx + visual.offsetXPx * scale,
                        sy + visual.offsetYPx * scale,
                        scale,
                        flipX = turretFlip,
                        addR = addR,
                        addG = addG,
                        addB = addB,
                    )
                }
            }
            spec.muzzleFlashKey?.let { key ->
                atlasLoader.resolveWorld(key)?.let { (atlas, reg) ->
                    batch.drawRegion(
                        atlas.textureId,
                        reg,
                        sx + visual.offsetXPx * scale,
                        sy + visual.offsetYPx * scale,
                        scale,
                    )
                }
            }

            // Wall neighbor connectors along +X and +Y grid directions
            if (e.typeId == EntitySpriteMapper.WALL_TYPE_ID && (e.flags and EntitySpriteMapper.FLAG_CONSTRUCTING) == 0) {
                val gx = (e.xMt / 1000f).roundToInt()
                val gy = (e.yMt / 1000f).roundToInt()
                if (wallLookup.containsKey(wallCoordKey(gx + 1, gy))) {
                    atlasLoader.resolveWorld(EntitySpriteMapper.wallConnectorKey(e.level, e.hpBp, axisX = true))
                        ?.let { (atlas, reg) -> batch.drawRegion(atlas.textureId, reg, sx, sy, scale) }
                }
                if (wallLookup.containsKey(wallCoordKey(gx, gy + 1))) {
                    atlasLoader.resolveWorld(EntitySpriteMapper.wallConnectorKey(e.level, e.hpBp, axisX = false))
                        ?.let { (atlas, reg) -> batch.drawRegion(atlas.textureId, reg, sx, sy, scale) }
                }
            }
        } else {
            placeholder.drawPass2Entity(batch, camera, e, nowMs)
        }
    }

    private fun drawMobileEntity(
        e: RenderEntity,
        allEntities: List<RenderEntity>,
        alpha: Float,
        dtSec: Float,
        nowNs: Long,
        isRaid: Boolean,
    ) {
        val xTile = interpolator.sampleXTile(e.id, e.xMt, alpha)
        val yTile = interpolator.sampleYTile(e.id, e.yMt, alpha)
        val track = interpolator.getTrack(e.id)
        val dxTile = if (track != null) (track.currXMt - track.prevXMt) / 1000f else 0f
        val dyTile = if (track != null) (track.currYMt - track.prevYMt) / 1000f else 0f
        val moving = interpolator.isMoving(e.id, nowNs)
        val walkSample = if (e.anim == 0) {
            walkBounce.update(e.id, moving, dtSec, track?.speedTilesPerSec ?: WalkBounce.DEFAULT_NOMINAL_SPEED)
        } else {
            WalkBounce.STATIONARY
        }

        val targetDir = if (e.anim == 1 && !EntitySpriteMapper.isCivilian(e.kind, e.typeId)) {
            findNearestTargetScreenDir(e, allEntities)
        } else {
            0f to 0f
        }
        val forceFlee = isRaid && EntitySpriteMapper.isCivilian(e.kind, e.typeId)
        val visual = animMachine.evaluate(
            entityId = e.id,
            kind = e.kind,
            typeId = e.typeId,
            hpBp = e.hpBp,
            anim = e.anim,
            nowNs = nowNs,
            walkSample = walkSample,
            dxTile = dxTile,
            dyTile = dyTile,
            targetDirWorldX = targetDir.first,
            targetDirWorldY = targetDir.second,
            forceFlee = forceFlee,
        )

        val key = if (e.kind == EntitySpriteMapper.KIND_UNIT) {
            EntitySpriteMapper.unitAnimationKey(e.typeId, e.level, visual.animName, visual.animFrame)
        } else {
            EntitySpriteMapper.monsterAnimationKey(e.typeId, visual.animName, visual.animFrame)
        }

        val scaleMult = when {
            e.kind == EntitySpriteMapper.KIND_UNIT && e.typeId == 1 -> 1.15f
            e.kind == EntitySpriteMapper.KIND_MONSTER && (e.flags and EntitySpriteMapper.FLAG_BOSS) != 0 -> 1.15f
            else -> 1f
        }
        val scale = camera.zoom * scaleMult

        val rawSx = camera.worldToScreenX(Camera2D.tileToWorldX(xTile, yTile)) + visual.offsetXPx * camera.zoom
        val rawSy = camera.worldToScreenY(Camera2D.tileToWorldY(xTile, yTile)) + visual.offsetYPx * camera.zoom
        val sx = if (moving || visual.offsetXPx != 0f || visual.offsetYPx != 0f) rawSx else rawSx.roundToInt().toFloat()
        val sy = if (moving || visual.offsetXPx != 0f || visual.offsetYPx != 0f) rawSy else rawSy.roundToInt().toFloat()

        val (addR, addG, addB) = when {
            visual.hitFlash == HitFlashKind.WHITE -> Triple(0.75f, 0.75f, 0.75f)
            visual.hitFlash == HitFlashKind.CRIMSON -> Triple(0.65f, 0.08f, 0.08f)
            e.kind == EntitySpriteMapper.KIND_MONSTER && (e.flags and EntitySpriteMapper.FLAG_ENRAGED) != 0 ->
                Triple(0.35f, 0.04f, 0.04f)
            else -> Triple(0f, 0f, 0f)
        }

        val resolved = key?.let { atlasLoader.resolveUnit(it) }
        if (resolved != null) {
            val tiltRad = Math.toRadians(walkSample.tiltDeg.toDouble()).toFloat()
            batch.drawRegion(
                resolved.first.textureId,
                resolved.second,
                sx,
                sy,
                scale,
                flipX = visual.flipX,
                rotationRad = tiltRad,
                addR = addR,
                addG = addG,
                addB = addB,
            )
            if (forceFlee) {
                atlasLoader.resolveWorld("projectiles_fx/fx_alert_bang")?.let { (atlas, reg) ->
                    batch.drawRegion(atlas.textureId, reg, sx, sy - 46f * scale, camera.zoom)
                }
            }
        } else {
            placeholder.drawPass2Entity(batch, camera, e, SystemClock.elapsedRealtime())
        }
    }

    private fun drawGhostEntity(ghost: GhostRenderState) {
        val snap = ghost.snapshot
        val key = if (snap.kind == EntitySpriteMapper.KIND_UNIT) {
            val anim = if (EntitySpriteMapper.isCivilian(snap.kind, snap.typeId)) "flee" else "knockback"
            EntitySpriteMapper.unitAnimationKey(snap.typeId, snap.level, anim, 1)
        } else {
            EntitySpriteMapper.monsterAnimationKey(snap.typeId, "knockback", 1)
        } ?: return
        val resolved = atlasLoader.resolveUnit(key) ?: return
        val sx = camera.worldToScreenX(Camera2D.tileToWorldX(snap.xTile, snap.yTile))
        val sy = camera.worldToScreenY(Camera2D.tileToWorldY(snap.xTile, snap.yTile))
        val rotRad = Math.toRadians(ghost.tiltDeg.toDouble()).toFloat()
        batch.drawRegion(
            resolved.first.textureId,
            resolved.second,
            sx,
            sy,
            camera.zoom,
            flipX = snap.flipX,
            rotationRad = rotRad,
            alpha = ghost.alpha,
        )
    }

    private fun drawPass4AirAndOverlays(
        entities: List<RenderEntity>,
        alpha: Float,
        nowNs: Long,
        nowMs: Long,
        selectedId: Int?,
    ) {
        val scale = camera.zoom
        val smokePhase = ((nowMs / 180L) % 3L).toInt()

        for (e in entities) {
            if (e.kind == EntitySpriteMapper.KIND_BUILDING) {
                val cx = e.xMt / 1000f + e.wTiles * 0.5f
                val cy = e.yMt / 1000f + e.hTiles * 0.5f
                val sx = camera.worldToScreenX(Camera2D.tileToWorldX(cx, cy))
                val sy = camera.worldToScreenY(Camera2D.tileToWorldY(cx, cy))
                if ((e.flags and EntitySpriteMapper.FLAG_RUINED) == 0 && e.hpBp in 1..5000) {
                    atlasLoader.resolveWorld("projectiles_fx/fx_smoke_$smokePhase")?.let { (atlas, reg) ->
                        batch.drawRegion(atlas.textureId, reg, sx, sy - (22f + smokePhase * 4f) * scale, scale, alpha = 0.72f)
                    }
                }
                if (nowNs < repairSparkleUntilNs) {
                    atlasLoader.resolveWorld("projectiles_fx/fx_repair_sparkle")?.let { (atlas, reg) ->
                        batch.drawRegion(atlas.textureId, reg, sx, sy - 20f * scale, scale)
                    }
                }
            } else if (e.kind == EntitySpriteMapper.KIND_PROJECTILE) {
                val x = interpolator.sampleXTile(e.id, e.xMt, alpha)
                val y = interpolator.sampleYTile(e.id, e.yMt, alpha)
                val track = interpolator.getTrack(e.id)
                val angleRad = if (track != null && (track.currXMt != track.prevXMt || track.currYMt != track.prevYMt)) {
                    val p0x = Camera2D.tileToWorldX(track.prevXMt / 1000f, track.prevYMt / 1000f)
                    val p0y = Camera2D.tileToWorldY(track.prevXMt / 1000f, track.prevYMt / 1000f)
                    val p1x = Camera2D.tileToWorldX(track.currXMt / 1000f, track.currYMt / 1000f)
                    val p1y = Camera2D.tileToWorldY(track.currXMt / 1000f, track.currYMt / 1000f)
                    atan2((p1y - p0y).toDouble(), (p1x - p0x).toDouble()).toFloat()
                } else {
                    0f
                }
                val isMortar = e.state == 1 || e.typeId == 5
                val liftPx = (if (isMortar) 18f else 6f) * scale
                val sx = camera.worldToScreenX(Camera2D.tileToWorldX(x, y))
                val sy = camera.worldToScreenY(Camera2D.tileToWorldY(x, y)) - liftPx
                val key = EntitySpriteMapper.projectileKey(e.typeId)
                val resolved = key?.let { atlasLoader.resolveWorld(it) }
                if (resolved != null) {
                    batch.drawRegion(resolved.first.textureId, resolved.second, sx, sy, scale, rotationRad = angleRad)
                }
            } else if (e.kind == EntitySpriteMapper.KIND_FX && e.typeId != 4) {
                val x = interpolator.sampleXTile(e.id, e.xMt, alpha)
                val y = interpolator.sampleYTile(e.id, e.yMt, alpha)
                val sx = camera.worldToScreenX(Camera2D.tileToWorldX(x, y))
                val sy = camera.worldToScreenY(Camera2D.tileToWorldY(x, y))
                val key = EntitySpriteMapper.fxKey(e.typeId, e.flags, smokePhase)
                val resolved = key?.let { atlasLoader.resolveWorld(it) }
                if (resolved != null) {
                    val yOff = if (e.typeId == 5) -26f * scale else -10f * scale
                    batch.drawRegion(resolved.first.textureId, resolved.second, sx, sy + yOff, scale)
                }
            }
        }

        placeholder.drawPass4Overlays(batch, camera, entities, selectedId, colorblindMode)
    }

    private fun findNearestTargetScreenDir(src: RenderEntity, entities: List<RenderEntity>): Pair<Float, Float> {
        val sx0 = src.xMt / 1000f + if (src.kind == EntitySpriteMapper.KIND_BUILDING) src.wTiles * 0.5f else 0f
        val sy0 = src.yMt / 1000f + if (src.kind == EntitySpriteMapper.KIND_BUILDING) src.hTiles * 0.5f else 0f
        var bestDistSq = Float.MAX_VALUE
        var bestDx = 1f
        var bestDy = 0f

        for (other in entities) {
            if (other.id == src.id || other.hpBp <= 0) continue
            val isOpponent = when (src.kind) {
                EntitySpriteMapper.KIND_BUILDING -> other.kind == EntitySpriteMapper.KIND_MONSTER ||
                    (other.kind == EntitySpriteMapper.KIND_UNIT && other.team != src.team)
                EntitySpriteMapper.KIND_UNIT -> other.kind == EntitySpriteMapper.KIND_MONSTER ||
                    (other.kind != EntitySpriteMapper.KIND_UNIT && other.team != src.team) ||
                    (other.kind == EntitySpriteMapper.KIND_UNIT && other.team != src.team)
                EntitySpriteMapper.KIND_MONSTER -> other.kind == EntitySpriteMapper.KIND_UNIT || other.kind == EntitySpriteMapper.KIND_BUILDING
                else -> false
            }
            if (!isOpponent) continue
            val ox = other.xMt / 1000f + if (other.kind == EntitySpriteMapper.KIND_BUILDING) other.wTiles * 0.5f else 0f
            val oy = other.yMt / 1000f + if (other.kind == EntitySpriteMapper.KIND_BUILDING) other.hTiles * 0.5f else 0f
            val dx = ox - sx0
            val dy = oy - sy0
            val dSq = dx * dx + dy * dy
            if (dSq < bestDistSq && dSq > 0.001f) {
                bestDistSq = dSq
                val wx = Camera2D.tileToWorldX(ox, oy) - Camera2D.tileToWorldX(sx0, sy0)
                val wy = Camera2D.tileToWorldY(ox, oy) - Camera2D.tileToWorldY(sx0, sy0)
                val len = sqrt(wx * wx + wy * wy).coerceAtLeast(0.001f)
                bestDx = wx / len
                bestDy = wy / len
            }
        }
        return bestDx to bestDy
    }

    private fun updateFloatingPopups(nowNs: Long) {
        pendingPopupDrain.clear()
        engineHost.drainWorldPopups(pendingPopupDrain)
        for (ev in pendingPopupDrain) {
            if (activePopups.size >= MAX_POPUPS) {
                activePopups.removeAt(0)
            }
            activePopups.add(ActiveWorldPopup(ev.id, ev.tileX, ev.tileY, ev.kind, ev.amount, nowNs))
        }

        if (activePopups.isEmpty()) {
            if (_floatingPopups.value.isNotEmpty()) {
                _floatingPopups.value = emptyList()
            }
            return
        }

        val projected = ArrayList<ScreenFloatingPopup>(activePopups.size)
        val it = activePopups.iterator()
        while (it.hasNext()) {
            val p = it.next()
            val age = nowNs - p.createdNs
            if (age >= POPUP_DURATION_NS) {
                it.remove()
                continue
            }
            val frac = (age.toFloat() / POPUP_DURATION_NS.toFloat()).coerceIn(0f, 1f)
            val liftPx = 42f * density * frac
            val sx = camera.worldToScreenX(Camera2D.tileToWorldX(p.tileX, p.tileY))
            val sy = camera.worldToScreenY(Camera2D.tileToWorldY(p.tileX, p.tileY)) - liftPx - 28f * density
            val a = if (frac < 0.7f) 1f else ((1f - frac) / 0.3f).coerceIn(0f, 1f)
            projected.add(ScreenFloatingPopup(p.id, p.kind, p.amount, sx, sy, a))
        }
        _floatingPopups.value = projected
    }

    private fun buildTerrainGrid(config: MapTerrainConfig) {
        terrainGrid.fill(TERRAIN_OPEN)
        fun paint(r: TerrainRect, code: Int, overrideShore: Boolean = false) {
            for (y in r.y0.coerceAtLeast(0)..r.y1.coerceAtMost(config.height - 1)) {
                for (x in r.x0.coerceAtLeast(0)..r.x1.coerceAtMost(config.width - 1)) {
                    val idx = y * 40 + x
                    if (terrainGrid[idx] == TERRAIN_OPEN || (overrideShore && terrainGrid[idx] == TERRAIN_SHORE)) {
                        terrainGrid[idx] = code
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

    private fun terrainKeyFor(code: Int, x: Int, y: Int, waterFrame: Int): String = when (code) {
        TERRAIN_FOREST -> "terrain/forest_tile"
        TERRAIN_ROCK -> "terrain/quarry_rock"
        TERRAIN_WATER -> "terrain/coastline_water_$waterFrame"
        TERRAIN_SHORE -> "terrain/coastline_shore"
        TERRAIN_GOLD_VEIN -> "terrain/gold_vein_tile"
        else -> {
            val v = (((x * 31 + y * 17) % 3) + 3) % 3 + 1
            "terrain/grass_0$v"
        }
    }

    private fun wallCoordKey(gx: Int, gy: Int): Long = (gx.toLong() shl 32) or (gy.toLong() and 0xFFFF_FFFFL)

    companion object {
        private const val PERF_TAG = "ClashDevPerf"
        private const val PERF_LOG_INTERVAL_NS = 2_000_000_000L
        private const val REPAIR_SPARKLE_NS = 400_000_000L
        private const val POPUP_DURATION_NS = 1_100_000_000L
        private const val MAX_POPUPS = 24

        private const val TERRAIN_OPEN = 0
        private const val TERRAIN_FOREST = 1
        private const val TERRAIN_ROCK = 2
        private const val TERRAIN_WATER = 3
        private const val TERRAIN_SHORE = 4
        private const val TERRAIN_GRASS = 5
        private const val TERRAIN_GOLD_VEIN = 6
    }
}

@android.annotation.SuppressLint("ViewConstructor")
class GameSurfaceView(
    context: Context,
    private val renderer: IsoRenderer,
    private val onTapTile: (Int, Int) -> Unit,
    private val onDragTile: (Int, Int) -> Unit,
    private val isDragPlacementActive: () -> Boolean,
    private val isDeploymentActive: () -> Boolean,
    private val onDeployTap: (Int, Int) -> Unit,
    private val onDoubleTapTownHall: () -> Unit,
) : GLSurfaceView(context) {
    private val scaleDetector: ScaleGestureDetector
    private val gestureDetector: GestureDetector
    private val dragSlopPx = 8f * context.resources.displayMetrics.density
    private var lastPanX = 0f
    private var lastPanY = 0f
    private var downX = 0f
    private var downY = 0f
    private var downTimeMs = 0L
    private var isPanning = false
    private var isPinching = false
    private var deployDragActive = false
    private var holdStreamStarted = false
    private var movedPastSlop = false
    private var holdTileX = -1
    private var holdTileY = -1
    private var lastDragDeployTile: Pair<Int, Int>? = null
    private var lastDragDeployMs = 0L

    private val holdDeployRunnable = object : Runnable {
        override fun run() {
            if (!isDeploymentActive() || isPinching || movedPastSlop || holdTileX < 0 || holdTileY < 0) return
            holdStreamStarted = true
            onDeployTap(holdTileX, holdTileY)
            postDelayed(this, 150L)
        }
    }

    init {
        setEGLContextClientVersion(3)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY

        scaleDetector = ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                    isPinching = true
                    return true
                }

                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    renderer.camera.zoomBy(detector.scaleFactor)
                    return true
                }

                override fun onScaleEnd(detector: ScaleGestureDetector) {
                    isPinching = false
                }
            },
        )

        gestureDetector = GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    val (tx, ty) = renderer.camera.screenToTile(e.x, e.y)
                    onTapTile(tx, ty)
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    val (tx, ty) = renderer.camera.screenToTile(e.x, e.y)
                    if (tx in 18..21 && ty in 18..21) {
                        renderer.camera.focusTile(20f, 20f)
                        onDoubleTapTownHall()
                        return true
                    }
                    return false
                }
            },
        )
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)

        if (isPinching || event.pointerCount > 1) {
            removeCallbacks(holdDeployRunnable)
            isPanning = false
            deployDragActive = false
            return true
        }

        val deployMode = isDeploymentActive()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastPanX = event.x
                lastPanY = event.y
                downX = event.x
                downY = event.y
                downTimeMs = event.eventTime
                movedPastSlop = false
                holdStreamStarted = false
                removeCallbacks(holdDeployRunnable)

                val (tx, ty) = renderer.camera.screenToTile(event.x, event.y)
                if (deployMode) {
                    val inPerimeterHint = tx in 0..39 && ty in 0..39 &&
                        minOf(tx, ty, 39 - tx, 39 - ty) <= 1
                    if (inPerimeterHint) {
                        isPanning = false
                        deployDragActive = true
                        holdTileX = tx
                        holdTileY = ty
                        lastDragDeployTile = tx to ty
                        lastDragDeployMs = event.eventTime
                        postDelayed(holdDeployRunnable, 200L)
                    } else {
                        isPanning = true
                        deployDragActive = false
                    }
                } else {
                    isPanning = true
                    deployDragActive = false
                    if (isDragPlacementActive()) {
                        onDragTile(tx, ty)
                    }
                }
            }

            MotionEvent.ACTION_MOVE -> {
                val distSq = (event.x - downX) * (event.x - downX) + (event.y - downY) * (event.y - downY)
                if (distSq > dragSlopPx * dragSlopPx) {
                    movedPastSlop = true
                    removeCallbacks(holdDeployRunnable)
                }
                if (deployMode && deployDragActive) {
                    val (tx, ty) = renderer.camera.screenToTile(event.x, event.y)
                    val tile = tx to ty
                    if (movedPastSlop && tile != lastDragDeployTile && event.eventTime - lastDragDeployMs >= 100L) {
                        lastDragDeployTile = tile
                        lastDragDeployMs = event.eventTime
                        onDeployTap(tx, ty)
                    }
                } else if (isDragPlacementActive()) {
                    val (tx, ty) = renderer.camera.screenToTile(event.x, event.y)
                    onDragTile(tx, ty)
                } else if (isPanning) {
                    val dx = event.x - lastPanX
                    val dy = event.y - lastPanY
                    renderer.camera.panByScreenDelta(dx, dy)
                    lastPanX = event.x
                    lastPanY = event.y
                }
            }

            MotionEvent.ACTION_UP -> {
                removeCallbacks(holdDeployRunnable)
                if (deployMode && !holdStreamStarted && !movedPastSlop && event.eventTime - downTimeMs < 200L) {
                    val (tx, ty) = renderer.camera.screenToTile(event.x, event.y)
                    onDeployTap(tx, ty)
                }
                isPanning = false
                deployDragActive = false
                holdTileX = -1
                holdTileY = -1
                performClick()
            }

            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(holdDeployRunnable)
                isPanning = false
                deployDragActive = false
                holdTileX = -1
                holdTileY = -1
            }
        }
        return true
    }
}
