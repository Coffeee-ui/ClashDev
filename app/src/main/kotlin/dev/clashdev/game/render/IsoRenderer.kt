package dev.clashdev.game.render

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import dev.clashdev.game.data.MapTerrainConfig
import dev.clashdev.game.engine.EngineHost
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * OpenGL ES 3.0 4-pass Painter's algorithm renderer (SPEC §29.2, §30.7, DESIGN §7).
 */
class IsoRenderer(
    private val engineHost: EngineHost,
    private val density: Float = 1f,
) : GLSurfaceView.Renderer {
    val camera = Camera2D()
    private val batch = SpriteBatch()
    private val sprites = PlaceholderSprites()
    private val renderBuffer = RenderBuffer()
    private val sortedEntities: MutableList<RenderEntity> = ArrayList(128)

    private var terrainInitialized = false
    private val overlayRef = AtomicReference(PlacementOverlay())
    private val dropFeedbacks = ConcurrentLinkedQueue<DropFeedbackMarker>()
    @Volatile
    var selectedEntityNumericId: Int? = null
    @Volatile
    var colorblindMode: Boolean = false
    @Volatile
    var campaignOpenGrassMode: Boolean = false
    @Volatile
    var showDeployBand: Boolean = false

    fun setPlacementOverlay(overlay: PlacementOverlay) {
        overlayRef.set(overlay)
    }

    fun pushDeployFeedback(tx: Int, ty: Int, valid: Boolean) {
        dropFeedbacks.add(DropFeedbackMarker(tx, ty, valid, SystemClock.elapsedRealtime()))
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.059f, 0.078f, 0.110f, 1.0f) // #0F141C surfaceCanvas
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        batch.init()
        camera.focusTile(20f, 20f)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        camera.setViewport(width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        val terrain: MapTerrainConfig? = engineHost.terrain.value
        if (!terrainInitialized && terrain != null) {
            sprites.buildTerrain(terrain)
            terrainInitialized = true
        }

        val snap = engineHost.getLatestRenderSnapshot()
        sortedEntities.clear()
        var selectedEntity: RenderEntity? = null
        if (snap != null && renderBuffer.parse(snap.bytes, snap.byteLength)) {
            sortedEntities.addAll(renderBuffer.entities)
            sortedEntities.sortWith(
                compareBy<RenderEntity> {
                    (it.xMt + it.wTiles * 500) + (it.yMt + it.hTiles * 500)
                }.thenBy { it.id },
            )
            val selId = selectedEntityNumericId
            if (selId != null) {
                selectedEntity = sortedEntities.firstOrNull { it.id == selId }
            }
        }

        val nowMs = SystemClock.elapsedRealtime()
        while (true) {
            val head = dropFeedbacks.peek() ?: break
            if (nowMs - head.createdMs > 400L) {
                dropFeedbacks.poll()
            } else {
                break
            }
        }
        val fbList = if (dropFeedbacks.isEmpty()) emptyList() else dropFeedbacks.toList()
        batch.begin(camera.viewportWidth, camera.viewportHeight)
        sprites.drawPass1Terrain(
            batch = batch,
            cam = camera,
            overlay = overlayRef.get(),
            selectedEntity = selectedEntity,
            entities = sortedEntities,
            openGrassOnly = campaignOpenGrassMode,
            showDeployBand = showDeployBand,
            dropFeedbacks = fbList,
            nowMs = nowMs,
            colorblind = colorblindMode,
            density = density,
        )
        for (entity in sortedEntities) {
            sprites.drawPass2Entity(batch, camera, entity, nowMs)
        }
        sprites.drawPass3Fx(batch, camera, sortedEntities, nowMs)
        sprites.drawPass4Overlays(batch, camera, sortedEntities, selectedEntityNumericId, colorblindMode)
        batch.flush()
    }
}

@SuppressLint("ViewConstructor")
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
