package com.inkframe.feature.canvas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.util.AtomicFile
import android.view.MotionEvent
import android.view.TextureView
import com.inkframe.core.common.Vec2
import com.inkframe.core.common.ViewportTransform
import com.inkframe.core.model.Brush
import com.inkframe.core.model.ExportPlanner
import com.inkframe.core.model.Project
import com.inkframe.core.model.ProjectPackage
import com.inkframe.core.model.RgbaColor
import com.inkframe.engine.gl.CanvasRenderer
import com.inkframe.engine.gl.DrawingReportSnapshot
import com.inkframe.engine.gl.DrawingTelemetry
import com.inkframe.engine.gl.InputSample
import com.inkframe.engine.gl.PaintEngine
import com.inkframe.engine.gl.SurfaceBackupStore
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.cos
import kotlin.math.sin

/**
 * Hardware-accelerated OpenGL ES 3.0 drawing surface backed by [TextureView] + [EGL14].
 *
 * Unlike `GLSurfaceView` (`SurfaceView`), `TextureView` participates directly in Android's
 * normal View/Compose hardware layer tree:
 *  - Rounded and circular paper masks clip cleanly on GPU.
 *  - Draggable glass orbs, connector wires, resize handles, radial menus, and frosted panels
 *    composite above the canvas without punched-out Z-order holes.
 *  - Touch, S Pen (historical samples, pressure, tilt, orientation, hardware eraser),
 *    two-finger pinch-zoom/pan, and 2/3-finger tap Undo/Redo work reliably inside Compose.
 */
@SuppressLint("ViewConstructor")
class CanvasView(
    context: Context,
    canvasWidth: Int,
    canvasHeight: Int,
    private val sceneProvider: () -> List<PaintEngine.LayerDrawSpec>,
    private val backgroundColorProvider: () -> RgbaColor = { RgbaColor.WHITE },
    private val strokeConfig: () -> StrokeConfig,
    private val onEngineReady: (PaintEngine) -> Unit,
) : TextureView(context), TextureView.SurfaceTextureListener {

    /** What to draw with right now and where (the active cel's surface). */
    data class StrokeConfig(
        val targetSurfaceId: Long,
        val brush: Brush,
        val color: RgbaColor,
        val isLayerLocked: Boolean = false,
        val onPixelsCommitted: () -> Unit = {},
        val finish: (changed: Boolean) -> Boolean = { it },
    )

    private val telemetry = DrawingTelemetry()
    private val renderer: CanvasRenderer
    private val backupStore = SurfaceBackupStore()
    private var glThread: GlRenderThread? = null

    init {
        isOpaque = true
        // Compose sibling touch overlay owns MotionEvent dispatch directly so AndroidViewHolder
        // never competes with Compose hit-testing or synthesizes spurious ACTION_CANCEL events.
        isClickable = false
        isFocusable = false
        renderer = CanvasRenderer(
            context = context,
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight,
            sceneProvider = sceneProvider,
            backgroundColorProvider = backgroundColorProvider,
            onEngineReady = onEngineReady,
            backupStore = backupStore,
            onContextRestored = { post { onContextRestored?.invoke() } },
            telemetry = telemetry,
        )
        surfaceTextureListener = this
    }

    var onContextRestored: (() -> Unit)? = null
    var onRequestDisallowIntercept: ((Boolean) -> Unit)? = null
    var onCanvasTouchBegan: (() -> Unit)? = null
    var onLockedLayerTouch: (() -> Unit)? = null
    @Volatile var eyedropperActive: Boolean = false
    @Volatile var fillActive: Boolean = false
    var onFilled: ((Boolean) -> Unit)? = null
    var onStrokeInput: ((String) -> Unit)? = null
    var onArtworkChanged: (() -> Unit)? = null
    internal var prepareSave: (Project) -> () -> Project = { project -> { project } }
    var onColorSampled: ((RgbaColor?) -> Unit)? = null

    fun drawingReport(): DrawingReportSnapshot = telemetry.snapshot()

    fun requestRender() {
        glThread?.requestRender()
    }

    fun onPause() {
        cancelContact()
        renderer.backupSurfaces()
        glThread?.flushAndPause()
    }

    fun onResume() {
        glThread?.resumeRendering()
        requestRender()
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        viewW = w.toFloat()
        viewH = h.toFloat()
        if (!viewportInitialized || !userModifiedViewport) {
            viewportInitialized = true
            viewport = ViewportTransform.fit(canvasW, canvasH, viewW, viewH)
        }
        glThread?.shutdown()
        glThread = GlRenderThread(surface, w, h).also {
            it.start()
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        viewW = w.toFloat()
        viewH = h.toFloat()
        if (!viewportInitialized || !userModifiedViewport) {
            viewportInitialized = true
            viewport = ViewportTransform.fit(canvasW, canvasH, viewW, viewH)
        }
        glThread?.onSizeChanged(w, h)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        cancelContact()
        renderer.backupSurfaces()
        glThread?.shutdown(flushBackup = true)
        glThread = null
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    fun setShowChecker(show: Boolean) {
        if (renderer.showChecker != show) {
            renderer.showChecker = show
            requestRender()
        }
    }

    fun setCircularMask(circular: Boolean) {
        if (renderer.isCircular != circular) {
            renderer.isCircular = circular
            requestRender()
        }
    }

    fun runOnEngine(block: (PaintEngine) -> Unit) {
        renderer.post(CanvasRenderer.EngineEvent.Run(block))
        requestRender()
    }

    fun undo() {
        renderer.post(CanvasRenderer.EngineEvent.Undo)
        onArtworkChanged?.invoke()
        requestRender()
    }

    fun redo() {
        renderer.post(CanvasRenderer.EngineEvent.Redo)
        onArtworkChanged?.invoke()
        requestRender()
    }

    /**
     * Applies an undoable 2D pixel transform (translate, scale, rotate, flipH, flipV)
     * to [surfaceId] in canvas pixel coordinates around the canvas center.
     */
    fun applyCelTransform(
        surfaceId: Long,
        dxCanvasPx: Float = 0f,
        dyCanvasPx: Float = 0f,
        scaleX: Float = 1f,
        scaleY: Float = scaleX,
        rotationRad: Float = 0f,
        flipH: Boolean = false,
        flipV: Boolean = false,
    ) {
        renderer.post(
            CanvasRenderer.EngineEvent.Run { engine ->
                val changed = engine.transformSurface(
                    surfaceId = surfaceId,
                    dxPx = dxCanvasPx,
                    dyPx = dyCanvasPx,
                    scaleX = scaleX,
                    scaleY = scaleY,
                    rotationRad = rotationRad,
                    flipH = flipH,
                    flipV = flipV,
                )
                if (changed) post { onArtworkChanged?.invoke() }
            },
        )
        requestRender()
    }

    /**
     * Drag-and-drop ColorDrop: tests whether [rootX],[rootY] (in Compose root coordinates)
     * lands inside this canvas view and within the document paper bounds; if so, flood-fills
     * the active cel at that drop position with [dropColor].
     */
    fun colorDropAtRootPoint(rootX: Float, rootY: Float, dropColor: RgbaColor): Boolean {
        val loc = IntArray(2)
        getLocationInWindow(loc)
        val rootLoc = IntArray(2)
        rootView.getLocationInWindow(rootLoc)
        val localX = rootX - (loc[0] - rootLoc[0])
        val localY = rootY - (loc[1] - rootLoc[1])
        if (localX < 0f || localY < 0f || localX > viewW || localY > viewH) return false
        val canvasPt = toCanvas(localX, localY)
        if (canvasPt.x < 0f || canvasPt.y < 0f) return false
        val px = canvasPt.x.toInt()
        val py = canvasPt.y.toInt()
        if (px < 0 || py < 0 || px >= canvasW.toInt() || py >= canvasH.toInt()) return false
        val cfg = strokeConfig()
        if (cfg.isLayerLocked) {
            onLockedLayerTouch?.invoke()
            return false
        }
        renderer.post(
            CanvasRenderer.EngineEvent.Run { engine ->
                val changed = engine.floodFill(cfg.targetSurfaceId, px, py, dropColor)
                if (changed) cfg.onPixelsCommitted()
                post { if (cfg.finish(changed)) onArtworkChanged?.invoke() }
            },
        )
        requestRender()
        return true
    }

    private fun floodFillAtView(vx: Float, vy: Float, cfg: StrokeConfig) {
        val canvas = toCanvas(vx, vy)
        val px = canvas.x.toInt()
        val py = canvas.y.toInt()
        renderer.post(
            CanvasRenderer.EngineEvent.Run { engine ->
                val changed = engine.floodFill(cfg.targetSurfaceId, px, py, cfg.color)
                if (changed) cfg.onPixelsCommitted()
                post {
                    val accepted = cfg.finish(changed)
                    onFilled?.invoke(accepted)
                    if (accepted) onArtworkChanged?.invoke()
                }
            },
        )
        requestRender()
    }

    private fun sampleColorAtView(vx: Float, vy: Float) {
        val canvas = toCanvas(vx, vy)
        val px = canvas.x.toInt()
        val py = canvas.y.toInt()
        val specs = sceneProvider()
        renderer.post(
            CanvasRenderer.EngineEvent.Run { engine ->
                val sampled = engine.sampleColorAt(specs, px, py)
                post { onColorSampled?.invoke(sampled) }
            },
        )
        requestRender()
    }

    /**
     * Rebinds the GL engine, renderer, backup store, and viewport dimensions to a newly
     * loaded or created document before cel PNGs are decoded onto GPU surfaces.
     * Clears [backupStore] so a subsequent EGL context loss cannot restore stale pixels
     * from a previous project. Must run on the GL thread.
     */
    private fun rebindEngineToDocument(engine: PaintEngine, widthPx: Int, heightPx: Int) {
        val w = widthPx.coerceAtLeast(1)
        val h = heightPx.coerceAtLeast(1)
        engine.resetForLoad(w, h)
        backupStore.clear()
        renderer.updateCanvasSize(w, h)
        canvasW = w.toFloat()
        canvasH = h.toFloat()
        post { fitToScreen() }
    }

    fun resetForBlankProject(widthPx: Int, heightPx: Int) {
        backupStore.clear()
        runOnEngine { engine ->
            rebindEngineToDocument(engine, widthPx, heightPx)
        }
    }

    fun saveProject(project: Project, file: File, onResult: (Result<Unit>) -> Unit) {
        val snapshot = prepareSave(project)
        runOnEngine { engine ->
            val result = runCatching {
                file.parentFile?.mkdirs()
                BufferedOutputStream(FileOutputStream(file)).use { out ->
                    ProjectPackage.write(snapshot(), engine.celImageIO(), out)
                }
            }
            onResult(result)
        }
    }

    fun saveProjectAtomically(project: Project, file: File, onResult: (Result<Unit>) -> Unit) {
        val snapshot = prepareSave(project)
        runOnEngine { engine ->
            val result = runCatching {
                file.parentFile?.mkdirs()
                val atomicFile = AtomicFile(file)
                var stream: FileOutputStream? = null
                try {
                    stream = atomicFile.startWrite()
                    val buffered = BufferedOutputStream(stream)
                    ProjectPackage.write(snapshot(), engine.celImageIO(), buffered)
                    buffered.flush()
                    atomicFile.finishWrite(checkNotNull(stream))
                } catch (error: Throwable) {
                    stream?.let { output -> runCatching { atomicFile.failWrite(output) } }
                    throw error
                }
            }
            onResult(result)
        }
    }

    fun loadProject(file: File, onResult: (Result<Project>) -> Unit) {
        runOnEngine { engine ->
            val result = runCatching {
                val delegatingIo = object : ProjectPackage.CelImageIO {
                    override fun encode(surfaceId: Long): ByteArray? = engine.celImageIO().encode(surfaceId)
                    override fun decode(surfaceId: Long, bytes: ByteArray) = engine.celImageIO().decode(surfaceId, bytes)
                }
                BufferedInputStream(FileInputStream(file)).use { input ->
                    ProjectPackage.read(
                        io = delegatingIo,
                        input = input,
                        onDocumentLoaded = { doc ->
                            rebindEngineToDocument(engine, doc.canvas.widthPx, doc.canvas.heightPx)
                        },
                    )
                }
            }
            onResult(result)
            requestRender()
        }
    }

    fun exportAnimation(
        plan: ExportPlanner.ExportPlan,
        format: ExportManager.ExportFormat,
        file: File,
        drawListFor: (Int) -> List<PaintEngine.LayerDrawSpec>,
        onProgress: ((Int, Int) -> Unit)? = null,
        onResult: (Result<File>) -> Unit,
    ) {
        runOnEngine { engine ->
            val result = runCatching {
                file.parentFile?.mkdirs()
                val frameFn: (Int) -> IntArray = { frameIndex ->
                    engine.renderFrameToArgb(drawListFor(frameIndex))
                }
                val progress = onProgress?.let { cb -> ExportManager.Progress { d, t -> cb(d, t) } }
                when (format) {
                    ExportManager.ExportFormat.MP4 ->
                        ExportManager.exportMp4(plan, file, frameFn, progress)
                    ExportManager.ExportFormat.GIF ->
                        FileOutputStream(file).use { out -> ExportManager.exportGif(plan, out, frameFn, progress) }
                    ExportManager.ExportFormat.PNG_SEQUENCE ->
                        FileOutputStream(file).use { out ->
                            ExportManager.exportPngSequence(plan, out, frameRenderer = frameFn, progress = progress)
                        }
                }
                file
            }
            onResult(result)
        }
    }

    fun saveProjectTo(project: Project, out: OutputStream, onResult: (Result<Unit>) -> Unit) {
        val snapshot = prepareSave(project)
        runOnEngine { engine ->
            val result = runCatching {
                BufferedOutputStream(out).use { ProjectPackage.write(snapshot(), engine.celImageIO(), it) }
            }
            onResult(result)
        }
    }

    fun loadProjectFrom(input: InputStream, onResult: (Result<Project>) -> Unit) {
        runOnEngine { engine ->
            val result = runCatching {
                val delegatingIo = object : ProjectPackage.CelImageIO {
                    override fun encode(surfaceId: Long): ByteArray? = engine.celImageIO().encode(surfaceId)
                    override fun decode(surfaceId: Long, bytes: ByteArray) = engine.celImageIO().decode(surfaceId, bytes)
                }
                BufferedInputStream(input).use { buffered ->
                    ProjectPackage.read(
                        io = delegatingIo,
                        input = buffered,
                        onDocumentLoaded = { doc ->
                            rebindEngineToDocument(engine, doc.canvas.widthPx, doc.canvas.heightPx)
                        },
                    )
                }
            }
            onResult(result)
            requestRender()
        }
    }

    fun exportAnimationTo(
        plan: ExportPlanner.ExportPlan,
        format: ExportManager.ExportFormat,
        out: OutputStream?,
        fd: java.io.FileDescriptor?,
        drawListFor: (Int) -> List<PaintEngine.LayerDrawSpec>,
        onProgress: ((Int, Int) -> Unit)? = null,
        onResult: (Result<Unit>) -> Unit,
    ) {
        runOnEngine { engine ->
            val result = runCatching {
                val frameFn: (Int) -> IntArray = { frameIndex ->
                    engine.renderFrameToArgb(drawListFor(frameIndex))
                }
                val progress = onProgress?.let { cb -> ExportManager.Progress { d, t -> cb(d, t) } }
                when (format) {
                    ExportManager.ExportFormat.MP4 -> {
                        val descriptor = requireNotNull(fd) { "MP4 export needs a FileDescriptor" }
                        ExportManager.exportMp4(plan, descriptor, frameFn, progress)
                    }
                    ExportManager.ExportFormat.GIF -> {
                        val stream = requireNotNull(out) { "GIF export needs an OutputStream" }
                        ExportManager.exportGif(plan, stream, frameFn, progress)
                    }
                    ExportManager.ExportFormat.PNG_SEQUENCE -> {
                        val stream = requireNotNull(out) { "PNG export needs an OutputStream" }
                        ExportManager.exportPngSequence(plan, stream, frameRenderer = frameFn, progress = progress)
                    }
                }
            }
            onResult(result)
        }
    }

    // --- Viewport (pan / pinch-zoom / 360° rotation) ------------------------

    private var viewW = 1f
    private var viewH = 1f
    @Volatile private var canvasW = canvasWidth.toFloat().coerceAtLeast(1f)
    @Volatile private var canvasH = canvasHeight.toFloat().coerceAtLeast(1f)
    private var viewportInitialized = false
    private var userModifiedViewport = false

    var currentViewport: ViewportTransform
        get() = viewport
        private set(value) {
            viewport = value
        }

    private var viewport: ViewportTransform = ViewportTransform.IDENTITY
        set(value) {
            field = value
            renderer.viewport = value
            onViewportChanged?.invoke(value.scale, value.rotation)
        }

    var onViewportChanged: ((scale: Float, rotationRad: Float) -> Unit)? = null

    private val minScale = 0.08f
    private val maxScale = 24f

    fun fitToScreen() {
        userModifiedViewport = false
        viewport = ViewportTransform.fit(canvasW, canvasH, viewW, viewH)
        requestRender()
    }

    fun resetZoom() {
        userModifiedViewport = true
        val bx = (viewW - canvasW) * 0.5f
        val by = (viewH - canvasH) * 0.5f
        viewport = ViewportTransform(1f, 0f, bx, by)
        requestRender()
    }

    /** Rotates the canvas around the center of the view by [deltaDeg] degrees. */
    fun rotateByDegrees(deltaDeg: Float) {
        val rad = Math.toRadians(deltaDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val cx = viewW * 0.5f
        val cy = viewH * 0.5f
        val mBx = cx - (c * cx - s * cy)
        val mBy = cy - (s * cx + c * cy)
        userModifiedViewport = true
        viewport = viewport.preCompose(c, s, mBx, mBy)
        requestRender()
    }

    /** Resets canvas rotation to 0 degrees while keeping the current zoom and center. */
    fun snapRotationZero() {
        val currentRot = viewport.rotation
        if (kotlin.math.abs(currentRot) < 1e-4f) return
        rotateByDegrees((-Math.toDegrees(currentRot.toDouble())).toFloat())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        viewW = w.toFloat().coerceAtLeast(1f)
        viewH = h.toFloat().coerceAtLeast(1f)
        if (!viewportInitialized || !userModifiedViewport) {
            viewportInitialized = true
            viewport = ViewportTransform.fit(canvasW, canvasH, viewW, viewH)
            requestRender()
        }
    }

    // --- Input arbitration: 1 pointer draws, 2+ pointers pan/zoom/rotate/tap -

    private enum class Mode { IDLE, DRAW, NAVIGATE }
    private var mode = Mode.IDLE
    private var physicalEraserStroke = false
    private var activeStrokeCfg: StrokeConfig? = null
    private var pendingFill: Vec2? = null

    private fun cancelContact() {
        pendingFill = null
        val cfg = activeStrokeCfg ?: return
        activeStrokeCfg = null
        mode = Mode.IDLE
        physicalEraserStroke = false
        renderer.post(CanvasRenderer.EngineEvent.Run { it.cancelStroke() })
        cfg.finish(false)
        requestRender()
    }
    private val multiFingerTap = MultiFingerTapDetector()

    private var navIdA = -1
    private var navIdB = -1
    private var prevAx = 0f; private var prevAy = 0f
    private var prevBx = 0f; private var prevBy = 0f

    fun viewDeltaToCanvasDelta(dvx: Float, dvy: Float): Vec2 {
        val c0 = toCanvas(0f, 0f)
        val c1 = toCanvas(dvx, dvy)
        return Vec2(c1.x - c0.x, c1.y - c0.y)
    }

    private fun toCanvas(vx: Float, vy: Float): Vec2 = viewport.viewToCanvas(Vec2(vx, vy))

    private fun toolLabel(toolType: Int): String = when (toolType) {
        MotionEvent.TOOL_TYPE_STYLUS -> "STYLUS"
        MotionEvent.TOOL_TYPE_ERASER -> "ERASER"
        MotionEvent.TOOL_TYPE_FINGER -> "FINGER"
        MotionEvent.TOOL_TYPE_MOUSE -> "MOUSE"
        else -> "UNKNOWN($toolType)"
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = false

    /**
     * Single uncontested touch entry point driven by the sibling Compose touch-capture
     * overlay directly over the paper frame. Receives raw Android MotionEvents (including
     * S Pen pressure, tilt, orientation, hardware eraser, and historical samples).
     */
    fun handleCanvasMotionEvent(event: MotionEvent): Boolean {
        fun sample(idx: Int, hist: Int = -1): InputSample {
            val x: Float; val y: Float; val p: Float; val tilt: Float; val orient: Float; val tMs: Long
            if (hist >= 0) {
                x = event.getHistoricalX(idx, hist)
                y = event.getHistoricalY(idx, hist)
                p = event.getHistoricalPressure(idx, hist).coerceIn(0f, 1f)
                tilt = event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, idx, hist)
                orient = event.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, idx, hist)
                tMs = event.getHistoricalEventTime(hist)
            } else {
                x = event.getX(idx); y = event.getY(idx)
                p = event.getPressure(idx).coerceIn(0f, 1f)
                tilt = event.getAxisValue(MotionEvent.AXIS_TILT, idx)
                orient = event.getAxisValue(MotionEvent.AXIS_ORIENTATION, idx)
                tMs = event.eventTime
            }
            val pressure = if (p <= 0f) 0.5f else p
            return InputSample(toCanvas(x, y), pressure, tMs, tilt, orient)
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelContact()
                parent?.requestDisallowInterceptTouchEvent(true)
                onRequestDisallowIntercept?.invoke(true)
                onCanvasTouchBegan?.invoke()
                val vx = event.getX(0)
                val vy = event.getY(0)
                val cPos = toCanvas(vx, vy)
                val toolType = event.getToolType(0)
                telemetry.recordTouchDown(vx, vy, cPos.x, cPos.y, toolLabel(toolType))
                multiFingerTap.onPointerDown(
                    event.getPointerId(0),
                    vx,
                    vy,
                    event.pointerCount,
                    event.eventTime,
                )
                when {
                    eyedropperActive -> {
                        mode = Mode.IDLE
                        physicalEraserStroke = false
                        activeStrokeCfg = null
                        sampleColorAtView(vx, vy)
                    }
                    fillActive -> {
                        mode = Mode.IDLE
                        physicalEraserStroke = false
                        // A second contact can still turn this into a navigation gesture.
                        if (cPos.x >= 0f && cPos.y >= 0f && cPos.x < canvasW && cPos.y < canvasH) {
                            pendingFill = Vec2(vx, vy)
                        }
                    }
                    else -> {
                        val cfg = strokeConfig()
                        if (cfg.isLayerLocked) {
                            mode = Mode.IDLE
                            physicalEraserStroke = false
                            activeStrokeCfg = null
                            onLockedLayerTouch?.invoke()
                        } else {
                            activeStrokeCfg = cfg
                            mode = Mode.DRAW
                            physicalEraserStroke = isPhysicalEraserTool(toolType)
                            val contactBrush = brushForStylusTool(cfg.brush, toolType)
                            renderer.post(
                                CanvasRenderer.EngineEvent.Begin(
                                    cfg.targetSurfaceId, contactBrush, cfg.color, sample(0),
                                ),
                            )
                            requestRender()
                        }
                    }
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                telemetry.recordTouchPointerDown()
                val idx = event.actionIndex
                multiFingerTap.onPointerDown(
                    event.getPointerId(idx),
                    event.getX(idx),
                    event.getY(idx),
                    event.pointerCount,
                    event.eventTime,
                )
                cancelContact()
                if (event.pointerCount >= 2) beginNavigation(event)
                requestRender()
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    multiFingerTap.onPointerMove(event.getPointerId(i), event.getX(i), event.getY(i))
                }
                when (mode) {
                    Mode.DRAW -> {
                        val vx = event.getX(0); val vy = event.getY(0)
                        val cPos = toCanvas(vx, vy)
                        telemetry.recordTouchMove(vx, vy, cPos.x, cPos.y)
                        val histCount = event.historySize
                        if (histCount == 0) {
                            renderer.post(CanvasRenderer.EngineEvent.Extend(sample(0)))
                        } else {
                            val batch = ArrayList<InputSample>(histCount + 1)
                            for (h in 0 until histCount) {
                                batch.add(sample(0, h))
                            }
                            batch.add(sample(0))
                            renderer.post(CanvasRenderer.EngineEvent.ExtendBatch(batch))
                        }
                        requestRender()
                    }
                    Mode.NAVIGATE -> {
                        updateNavigation(event)
                        requestRender()
                    }
                    Mode.IDLE -> Unit
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount - 1 >= 2) {
                    val upIdx = event.actionIndex
                    val remaining = (0 until event.pointerCount).filter { it != upIdx }
                    navIdA = event.getPointerId(remaining[0])
                    navIdB = event.getPointerId(remaining[1])
                    prevAx = event.getX(remaining[0]); prevAy = event.getY(remaining[0])
                    prevBx = event.getX(remaining[1]); prevBy = event.getY(remaining[1])
                } else {
                    mode = Mode.IDLE
                    navIdA = -1; navIdB = -1
                }
            }

            MotionEvent.ACTION_UP -> {
                telemetry.recordTouchUp()
                onRequestDisallowIntercept?.invoke(false)
                val fill = pendingFill
                pendingFill = null
                if (event.flags and MotionEvent.FLAG_CANCELED != 0) {
                    cancelContact()
                } else if (mode == Mode.DRAW) {
                    val cfg = checkNotNull(activeStrokeCfg)
                    renderer.post(CanvasRenderer.EngineEvent.End { committed ->
                        if (committed) cfg.onPixelsCommitted()
                        post { if (cfg.finish(committed)) onArtworkChanged?.invoke() }
                    })
                } else if (fill != null) {
                    val cfg = strokeConfig()
                    if (cfg.isLayerLocked) onLockedLayerTouch?.invoke()
                    else floodFillAtView(fill.x, fill.y, cfg)
                } else {
                    when (multiFingerTap.onAllPointersUp(event.eventTime)) {
                        MultiFingerTapDetector.TapAction.UNDO -> undo()
                        MultiFingerTapDetector.TapAction.REDO -> redo()
                        MultiFingerTapDetector.TapAction.NONE -> Unit
                    }
                }
                multiFingerTap.reset()
                physicalEraserStroke = false
                activeStrokeCfg = null
                mode = Mode.IDLE
                navIdA = -1; navIdB = -1
                requestRender()
            }

            MotionEvent.ACTION_CANCEL -> {
                telemetry.recordTouchCancel()
                onRequestDisallowIntercept?.invoke(false)
                cancelContact()
                multiFingerTap.reset()
                physicalEraserStroke = false
                activeStrokeCfg = null
                mode = Mode.IDLE
                navIdA = -1; navIdB = -1
                requestRender()
            }

            else -> return false
        }
        return true
    }

    private fun beginNavigation(event: MotionEvent) {
        mode = Mode.NAVIGATE
        navIdA = event.getPointerId(0)
        navIdB = event.getPointerId(1)
        prevAx = event.getX(0); prevAy = event.getY(0)
        prevBx = event.getX(1); prevBy = event.getY(1)
    }

    /**
     * Simultaneous two-finger pan, pinch-zoom, and free 360-degree rotation.
     */
    private fun updateNavigation(event: MotionEvent) {
        val ia = event.findPointerIndex(navIdA)
        val ib = event.findPointerIndex(navIdB)
        if (ia < 0 || ib < 0) return
        val curA = Vec2(event.getX(ia), event.getY(ia))
        val curB = Vec2(event.getX(ib), event.getY(ib))
        val prevA = Vec2(prevAx, prevAy)
        val prevB = Vec2(prevBx, prevBy)

        val curMidX = (curA.x + curB.x) * 0.5f
        val curMidY = (curA.y + curB.y) * 0.5f

        var next = viewport.applyGesture(prevA, prevB, curA, curB)
        next = next.withScaleClamped(minScale, maxScale, curMidX, curMidY)

        userModifiedViewport = true
        viewport = next

        prevAx = curA.x; prevAy = curA.y
        prevBx = curB.x; prevBy = curB.y
    }

    // --- Dedicated EGL14 OpenGL ES 3.0 render thread ------------------------

    private inner class GlRenderThread(
        private val surfaceTexture: SurfaceTexture,
        initialWidth: Int,
        initialHeight: Int,
    ) : Thread("InkFrame-GLThread") {
        private val lock = Object()
        private var width = initialWidth
        private var height = initialHeight
        private var sizeChanged = true
        private var dirty = true
        private var paused = false
        private var stopped = false
        private var flushRequested = false

        fun requestRender() {
            synchronized(lock) {
                dirty = true
                lock.notifyAll()
            }
        }

        fun onSizeChanged(w: Int, h: Int) {
            synchronized(lock) {
                width = w
                height = h
                sizeChanged = true
                dirty = true
                lock.notifyAll()
            }
        }

        fun flushAndPause() {
            synchronized(lock) {
                flushRequested = true
                dirty = true
                paused = true
                lock.notifyAll()
            }
        }

        fun resumeRendering() {
            synchronized(lock) {
                paused = false
                dirty = true
                lock.notifyAll()
            }
        }

        fun shutdown(flushBackup: Boolean = false) {
            synchronized(lock) {
                if (flushBackup) flushRequested = true
                stopped = true
                lock.notifyAll()
            }
            runCatching { join(1500L) }
        }

        override fun run() {
            var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
            var context: EGLContext = EGL14.EGL_NO_CONTEXT
            var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
            try {
                display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                val version = IntArray(2)
                check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed" }

                val config = chooseEglConfig(display)
                val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
                context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
                if (context == EGL14.EGL_NO_CONTEXT) {
                    val es2Attribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
                    context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, es2Attribs, 0)
                }
                check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed" }

                val surfAttribs = intArrayOf(EGL14.EGL_NONE)
                eglSurface = EGL14.eglCreateWindowSurface(display, config, surfaceTexture, surfAttribs, 0)
                check(eglSurface != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface failed" }
                check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) { "eglMakeCurrent failed" }

                renderer.onSurfaceCreated(null, null)

                while (true) {
                    var w = 1
                    var h = 1
                    var doResize = false
                    var doFlushOnly = false

                    var shouldExit = false

                    synchronized(lock) {
                        while (!stopped && ((paused && !flushRequested) || (!dirty && !sizeChanged && !flushRequested))) {
                            lock.wait()
                        }
                        if (stopped && !flushRequested) {
                            shouldExit = true
                        } else {
                            w = width
                            h = height
                            doResize = sizeChanged
                            doFlushOnly = flushRequested
                            sizeChanged = false
                            dirty = false
                            flushRequested = false
                        }
                    }
                    if (shouldExit) break

                    if (doResize) {
                        renderer.onSurfaceChanged(null, w, h)
                    }
                    renderer.onDrawFrame(null)
                    EGL14.eglSwapBuffers(display, eglSurface)

                    if (doFlushOnly && stopped) break
                }
            } catch (_: InterruptedException) {
                // Normal shutdown
            } catch (t: Throwable) {
                telemetry.recordEngineError(t)
            } finally {
                if (display != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
                    if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                    EGL14.eglTerminate(display)
                }
            }
        }

        private fun chooseEglConfig(display: EGLDisplay): EGLConfig {
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfig = IntArray(1)
            val es3Attribs = intArrayOf(
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT or EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                EGL14.EGL_NONE,
            )
            if (EGL14.eglChooseConfig(display, es3Attribs, 0, configs, 0, 1, numConfig, 0) && numConfig[0] > 0) {
                return requireNotNull(configs[0])
            }
            val es2Attribs = intArrayOf(
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE,
            )
            check(EGL14.eglChooseConfig(display, es2Attribs, 0, configs, 0, 1, numConfig, 0) && numConfig[0] > 0) {
                "No suitable RGBA8888 EGLConfig found"
            }
            return requireNotNull(configs[0])
        }
    }
}
