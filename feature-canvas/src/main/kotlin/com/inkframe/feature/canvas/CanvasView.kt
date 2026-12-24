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
import com.inkframe.core.common.CircularCanvasMask
import com.inkframe.core.common.SelectionMask
import com.inkframe.core.common.SymmetryMode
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
        // Assisted drawing (snapshotted per stroke from StudioState).
        val symmetryMode: SymmetryMode = SymmetryMode.NONE,
        val symmetryCenter: Vec2 = Vec2(0f, 0f),
        val radialCopies: Int = 8,
        val selectionMask: SelectionMask? = null,
        val alphaLock: Boolean = false,
        val quickShape: Boolean = false,
        // Flood-fill parameters.
        val fillTolerance: Int = 24,
        val fillGapClosing: Int = 0,
        val fillReferenceSurfaceId: Long = -1L,
        // MUST stay last: StudioState passes this as a trailing lambda.
        val finish: (Boolean) -> Boolean = { it },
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
    var prepareSave: (Project) -> () -> Project = { project -> { project } }
    @Volatile var eyedropperActive: Boolean = false
    @Volatile var fillActive: Boolean = false

    /** Selection tool: while true, drags build a [SelectionMask] instead of stroking. */
    @Volatile var selectionActive: Boolean = false

    /** Which marquee shape the selection tool builds: RECT, ELLIPSE, LASSO, or WAND. */
    @Volatile var selectionShape: String = "RECT"

    /** Colour-range tolerance (0..255 per channel) for the WAND shape. */
    @Volatile var wandTolerance: Int = 32
    var onSelectionChanged: ((SelectionMask?) -> Unit)? = null
    var onFilled: ((Boolean) -> Unit)? = null
    var onStrokeInput: ((String) -> Unit)? = null
    var onArtworkChanged: (() -> Unit)? = null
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
        val oldW = viewW
        val oldH = viewH
        viewW = w.toFloat()
        viewH = h.toFloat()
        if (!viewportInitialized || !userModifiedViewport) {
            viewportInitialized = true
            viewport = ViewportTransform.fit(canvasW, canvasH, viewW, viewH)
        } else if (oldW > 1f && oldH > 1f) {
            viewport = viewport.resized(oldW, oldH, viewW, viewH)
        }
        glThread?.shutdown()
        glThread = GlRenderThread(surface, w, h).also {
            it.start()
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val oldW = viewW
        val oldH = viewH
        viewW = w.toFloat()
        viewH = h.toFloat()
        if (!viewportInitialized || !userModifiedViewport) {
            viewportInitialized = true
            viewport = ViewportTransform.fit(canvasW, canvasH, viewW, viewH)
        } else if (oldW > 1f && oldH > 1f) {
            viewport = viewport.resized(oldW, oldH, viewW, viewH)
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

    @Volatile private var circularMask = false

    fun setCircularMask(circular: Boolean) {
        circularMask = circular
        if (renderer.isCircular != circular) {
            renderer.isCircular = circular
            requestRender()
        }
    }

    /** Circular documents ignore strokes, fills, and samples outside the inscribed ellipse. */
    private fun canvasPointAllowed(vx: Float, vy: Float): Boolean {
        val canvas = toCanvas(vx, vy)
        return CircularCanvasMask.acceptsInput(canvas.x, canvas.y, canvasW, canvasH, circularMask)
    }

    fun runOnEngine(block: (PaintEngine) -> Unit) {
        renderer.post(CanvasRenderer.EngineEvent.Run(block))
        requestRender()
    }

    fun undo() {
        renderer.post(CanvasRenderer.EngineEvent.Undo(::notifyHistoryStep))
        requestRender()
    }

    fun redo() {
        renderer.post(CanvasRenderer.EngineEvent.Redo(::notifyHistoryStep))
        requestRender()
    }

    /** GL thread: an empty history changes nothing, so it must not schedule an autosave. */
    private fun notifyHistoryStep(applied: Boolean) {
        if (applied) post { onArtworkChanged?.invoke() }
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
        if (!canvasPointAllowed(localX, localY)) return false
        val canvasPt = toCanvas(localX, localY)
        val px = canvasPt.x.toInt()
        val py = canvasPt.y.toInt()
        val cfg = strokeConfig()
        if (cfg.isLayerLocked) {
            onLockedLayerTouch?.invoke()
            return false
        }
        renderer.post(
            CanvasRenderer.EngineEvent.Run { engine ->
                val changed = engine.floodFill(
                    surfaceId = cfg.targetSurfaceId, x = px, y = py, color = dropColor,
                    tolerance = cfg.fillTolerance,
                    gapClosing = cfg.fillGapClosing,
                    referenceSurfaceId = cfg.fillReferenceSurfaceId,
                    selectionMask = cfg.selectionMask,
                    alphaLock = cfg.alphaLock,
                )
                if (changed) cfg.onPixelsCommitted()
                post { if (cfg.finish(changed)) onArtworkChanged?.invoke() }
            },
        )
        requestRender()
        return true
    }

    private fun floodFillAtView(vx: Float, vy: Float, cfg: StrokeConfig) {
        if (!canvasPointAllowed(vx, vy)) return
        val canvas = toCanvas(vx, vy)
        val px = canvas.x.toInt()
        val py = canvas.y.toInt()
        renderer.post(
            CanvasRenderer.EngineEvent.Run { engine ->
                val changed = engine.floodFill(
                    surfaceId = cfg.targetSurfaceId, x = px, y = py, color = cfg.color,
                    tolerance = cfg.fillTolerance,
                    gapClosing = cfg.fillGapClosing,
                    referenceSurfaceId = cfg.fillReferenceSurfaceId,
                    selectionMask = cfg.selectionMask,
                    alphaLock = cfg.alphaLock,
                )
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

    /**
     * Builds the selection mask from the finished drag: RECT/ELLIPSE span first→last
     * point, LASSO fills the traced polygon, WAND flood-picks the composited frame
     * around the tapped pixel on the GL thread. Delivered via [onSelectionChanged].
     */
    private fun finalizeSelection() {
        val pts = selectionPoints.toList()
        selectionPoints.clear()
        if (pts.isEmpty()) return
        val w = canvasW.toInt().coerceAtLeast(1)
        val h = canvasH.toInt().coerceAtLeast(1)
        when (selectionShape) {
            "WAND" -> {
                val p = pts.first()
                val px = p.x.toInt().coerceIn(0, w - 1)
                val py = p.y.toInt().coerceIn(0, h - 1)
                val tol = wandTolerance.coerceIn(0, 255)
                renderer.post(
                    CanvasRenderer.EngineEvent.Run { engine ->
                        val argb = engine.renderFrameToArgb(sceneProvider())
                        val mask = SelectionMask.fromColorRegion(argb, w, h, px, py, tol)
                        post { onSelectionChanged?.invoke(mask) }
                    },
                )
                requestRender()
            }
            "ELLIPSE" -> {
                val a = pts.first(); val b = pts.last()
                val mask = SelectionMask(w, h)
                mask.fillEllipse(
                    (a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f,
                    kotlin.math.abs(b.x - a.x) * 0.5f, kotlin.math.abs(b.y - a.y) * 0.5f,
                )
                onSelectionChanged?.invoke(mask)
            }
            "LASSO" -> {
                if (pts.size < 3) return
                val mask = SelectionMask(w, h)
                mask.fillPolygon(pts)
                onSelectionChanged?.invoke(mask)
            }
            else -> {
                val a = pts.first(); val b = pts.last()
                val mask = SelectionMask(w, h)
                val x0 = minOf(a.x, b.x).toInt()
                val y0 = minOf(a.y, b.y).toInt()
                mask.fillRect(
                    x0, y0,
                    kotlin.math.abs(b.x - a.x).toInt().coerceAtLeast(1),
                    kotlin.math.abs(b.y - a.y).toInt().coerceAtLeast(1),
                )
                onSelectionChanged?.invoke(mask)
            }
        }
    }

    private fun sampleColorAtView(vx: Float, vy: Float) {
        if (!canvasPointAllowed(vx, vy)) return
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
                    stream.fd.sync()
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
        val drawLists = resolveDrawLists(plan, drawListFor)
        runOnEngine { engine ->
            val result = runCatching {
                file.parentFile?.mkdirs()
                val frameFn: (Int) -> IntArray = { frameIndex ->
                    engine.renderFrameToArgb(drawLists.getValue(frameIndex))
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

    /**
     * Resolves every frame's layers on the calling (UI) thread, so an export shows the document
     * as it was when it started and the GL thread never reads Compose state.
     */
    private fun resolveDrawLists(
        plan: ExportPlanner.ExportPlan,
        drawListFor: (Int) -> List<PaintEngine.LayerDrawSpec>,
    ): Map<Int, List<PaintEngine.LayerDrawSpec>> =
        plan.frames.associate { it.frameIndex to drawListFor(it.frameIndex) }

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
        val drawLists = resolveDrawLists(plan, drawListFor)
        runOnEngine { engine ->
            val result = runCatching {
                val frameFn: (Int) -> IntArray = { frameIndex ->
                    engine.renderFrameToArgb(drawLists.getValue(frameIndex))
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
            onViewportChanged?.invoke(value.scale, value.rotation, value.ax, value.ay, value.bx, value.by)
        }

    /** (scale, rotationRad, ax, ay, bx, by): the full canvas→view affine for overlays. */
    var onViewportChanged: ((scale: Float, rotationRad: Float, ax: Float, ay: Float, bx: Float, by: Float) -> Unit)? = null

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
        val oldW = viewW
        val oldH = viewH
        viewW = w.toFloat().coerceAtLeast(1f)
        viewH = h.toFloat().coerceAtLeast(1f)
        if (!viewportInitialized || !userModifiedViewport) {
            viewportInitialized = true
            viewport = ViewportTransform.fit(canvasW, canvasH, viewW, viewH)
            requestRender()
        } else if (oldW > 1f && oldH > 1f && (oldW != viewW || oldH != viewH)) {
            viewport = viewport.resized(oldW, oldH, viewW, viewH)
            requestRender()
        }
    }

    // --- Input arbitration: pointer-ID S Pen ownership + 2-finger nav/tap ----

    private enum class Mode { IDLE, DRAW, NAVIGATE, SELECT }
    private var mode = Mode.IDLE
    private val contact = StrokeContact()
    private var lastDrawSample: InputSample? = null
    private var activeStrokeCfg: StrokeConfig? = null
    private var pendingFill: Vec2? = null

    // In-progress selection drag (canvas-space points; RECT/ELLIPSE use first+last).
    private val selectionPoints = ArrayList<Vec2>()
    private val multiFingerTap = MultiFingerTapDetector(
        maxDriftPx = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat().coerceAtLeast(8f),
    )

    private var navIdA = -1
    private var navIdB = -1
    private var prevAx = 0f; private var prevAy = 0f
    private var prevBx = 0f; private var prevBy = 0f

    private fun clearDrawTracking() {
        lastDrawSample = null
        activeStrokeCfg = null
    }

    private fun cancelContact() {
        pendingFill = null
        selectionPoints.clear()
        contact.reset()
        val cfg = activeStrokeCfg ?: return
        clearDrawTracking()
        mode = Mode.IDLE
        renderer.post(CanvasRenderer.EngineEvent.Run { it.cancelStroke() })
        cfg.finish(false)
        requestRender()
    }

    private fun commitActiveStroke() {
        val cfg = activeStrokeCfg
        clearDrawTracking()
        mode = Mode.IDLE
        if (cfg != null) {
            renderer.post(
                CanvasRenderer.EngineEvent.End { committed ->
                    if (committed) cfg.onPixelsCommitted()
                    post { if (cfg.finish(committed)) onArtworkChanged?.invoke() }
                },
            )
        } else {
            renderer.post(
                CanvasRenderer.EngineEvent.End { committed ->
                    if (committed) post { onArtworkChanged?.invoke() }
                },
            )
        }
    }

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
            // Zero is a valid feather-light contact pressure for an S Pen. Only non-pen devices
            // lacking pressure sensors need the conventional 0.5 fallback.
            val isPen = isStylusTool(event.getToolType(idx))
            val pressure = if (!isPen && p <= 0f) 0.5f else p
            return InputSample(toCanvas(x, y), pressure, tMs, tilt, orient)
        }

        fun collectSamplesForOwner(ownerIdx: Int, lift: Boolean): List<InputSample> {
            val histCount = event.historySize
            val list = ArrayList<InputSample>(histCount + 1)
            for (h in 0 until histCount) {
                val pt = sample(ownerIdx, h)
                lastDrawSample = pt
                list.add(pt)
            }
            val current = sample(ownerIdx)
            val prev = lastDrawSample
            if (!(lift && prev?.pos == current.pos)) {
                val next = if (lift && prev != null && event.getPressure(ownerIdx) <= 0f) {
                    current.copy(pressure = prev.pressure)
                } else {
                    current
                }
                lastDrawSample = next
                list.add(next)
            }
            return list
        }

        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            // A new stream can follow an interrupted one with no delivered CANCEL.
            cancelContact()
            multiFingerTap.reset()
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN) telemetry.recordTouchPointerDown()
        if (action == MotionEvent.ACTION_UP) {
            telemetry.recordTouchUp()
            onRequestDisallowIntercept?.invoke(false)
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            telemetry.recordTouchCancel()
            onRequestDisallowIntercept?.invoke(false)
        }

        val owner = if (contact.pointerId < 0) -1 else event.findPointerIndex(contact.pointerId)
        when (val decision = contact.route(action, owner, event.actionIndex, event.flags)) {
            StrokeContact.Action.IGNORE -> {
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    multiFingerTap.reset()
                    mode = Mode.IDLE
                    navIdA = -1; navIdB = -1
                }
                return true
            }
            StrokeContact.Action.CANCEL -> {
                cancelContact()
                multiFingerTap.reset()
                navIdA = -1; navIdB = -1
                requestRender()
                return true
            }
            StrokeContact.Action.SAMPLE, StrokeContact.Action.COMMIT -> {
                val lift = decision == StrokeContact.Action.COMMIT
                val vx = event.getX(owner)
                val vy = event.getY(owner)
                val cPos = toCanvas(vx, vy)
                if (!lift) telemetry.recordTouchMove(vx, vy, cPos.x, cPos.y)
                val samples = collectSamplesForOwner(owner, lift).filter { sample ->
                    CircularCanvasMask.acceptsInput(
                        sample.pos.x, sample.pos.y, canvasW, canvasH, circularMask,
                    )
                }
                if (samples.size == 1) {
                    renderer.post(CanvasRenderer.EngineEvent.Extend(samples[0]))
                } else if (samples.size > 1) {
                    renderer.post(CanvasRenderer.EngineEvent.ExtendBatch(samples))
                }
                if (lift) {
                    commitActiveStroke()
                    multiFingerTap.reset()
                } else {
                    multiFingerTap.onPointerMove(contact.pointerId, vx, vy)
                }
                requestRender()
                return true
            }
            StrokeContact.Action.YIELD_TO_TOUCH -> cancelContact()
            StrokeContact.Action.TOUCH -> Unit
        }

        // Include lift-only motion and batched historical movement when disambiguating a tap.
        if (action == MotionEvent.ACTION_MOVE ||
            action == MotionEvent.ACTION_POINTER_UP ||
            action == MotionEvent.ACTION_UP ||
            action == MotionEvent.ACTION_POINTER_DOWN
        ) {
            for (i in 0 until event.pointerCount) {
                val id = event.getPointerId(i)
                for (h in 0 until event.historySize) {
                    multiFingerTap.onPointerMove(id, event.getHistoricalX(i, h), event.getHistoricalY(i, h))
                }
                multiFingerTap.onPointerMove(id, event.getX(i), event.getY(i))
            }
        }

        when (action) {
            MotionEvent.ACTION_DOWN -> {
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
                    selectionActive -> {
                        mode = Mode.SELECT
                        clearDrawTracking()
                        selectionPoints.clear()
                        if (canvasPointAllowed(vx, vy)) {
                            selectionPoints.add(toCanvas(vx, vy))
                        }
                    }
                    eyedropperActive -> {
                        mode = Mode.IDLE
                        clearDrawTracking()
                        sampleColorAtView(vx, vy)
                    }
                    fillActive -> {
                        mode = Mode.IDLE
                        clearDrawTracking()
                        // Defer flood-fill until ACTION_UP so a second finger landing can still pan/undo cleanly.
                        if (canvasPointAllowed(vx, vy)) {
                            pendingFill = Vec2(vx, vy)
                        }
                    }
                    circularMask && !canvasPointAllowed(vx, vy) -> {
                        mode = Mode.IDLE
                        clearDrawTracking()
                    }
                    else -> {
                        val cfg = strokeConfig()
                        if (cfg.isLayerLocked) {
                            mode = Mode.IDLE
                            clearDrawTracking()
                            onLockedLayerTouch?.invoke()
                        } else {
                            activeStrokeCfg = cfg
                            mode = Mode.DRAW
                            contact.begin(event.getPointerId(0), toolType)
                            val contactBrush = brushForStylusTool(cfg.brush, toolType)
                            val firstSample = sample(0).also { lastDrawSample = it }
                            renderer.post(
                                CanvasRenderer.EngineEvent.Begin(
                                    surfaceId = cfg.targetSurfaceId,
                                    brush = contactBrush,
                                    color = cfg.color,
                                    sample = firstSample,
                                    symmetryMode = cfg.symmetryMode,
                                    symmetryCenter = cfg.symmetryCenter,
                                    radialCopies = cfg.radialCopies,
                                    selectionMask = cfg.selectionMask,
                                    alphaLock = cfg.alphaLock,
                                    quickShape = cfg.quickShape,
                                ),
                            )
                            requestRender()
                        }
                    }
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                pendingFill = null
                if (mode == Mode.SELECT) {
                    mode = Mode.IDLE
                    selectionPoints.clear()
                }
                val idx = event.actionIndex
                multiFingerTap.onPointerDown(
                    event.getPointerId(idx),
                    event.getX(idx),
                    event.getY(idx),
                    event.pointerCount,
                    event.eventTime,
                )
                if (event.pointerCount >= 2) beginNavigation(event)
                requestRender()
            }

            MotionEvent.ACTION_MOVE -> {
                if (mode == Mode.NAVIGATE) {
                    updateNavigation(event)
                } else if (mode == Mode.SELECT) {
                    for (h in 0 until event.historySize) {
                        selectionPoints.add(
                            toCanvas(event.getHistoricalX(0, h), event.getHistoricalY(0, h)),
                        )
                    }
                    selectionPoints.add(toCanvas(event.getX(0), event.getY(0)))
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (mode == Mode.NAVIGATE) updateNavigation(event)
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
                val fill = pendingFill
                pendingFill = null
                if (event.flags and MotionEvent.FLAG_CANCELED != 0) {
                    cancelContact()
                } else if (mode == Mode.SELECT) {
                    finalizeSelection()
                } else if (fill != null && !multiFingerTap.canContinuePan) {
                    val cfg = strokeConfig()
                    if (cfg.isLayerLocked) {
                        onLockedLayerTouch?.invoke()
                    } else {
                        floodFillAtView(fill.x, fill.y, cfg)
                    }
                } else {
                    when (multiFingerTap.onAllPointersUp(event.eventTime)) {
                        MultiFingerTapDetector.TapAction.UNDO -> undo()
                        MultiFingerTapDetector.TapAction.REDO -> redo()
                        MultiFingerTapDetector.TapAction.NONE -> Unit
                    }
                }
                multiFingerTap.reset()
                clearDrawTracking()
                mode = Mode.IDLE
                navIdA = -1; navIdB = -1
                requestRender()
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelContact()
                multiFingerTap.reset()
                clearDrawTracking()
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
        if (!multiFingerTap.canContinuePan) return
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
        requestRender()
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
                // Every shader is GLSL ES 3.00, so an ES 2 context could never draw anything.
                check(context != EGL14.EGL_NO_CONTEXT) { "OpenGL ES 3.0 is not available" }

                val surfAttribs = intArrayOf(EGL14.EGL_NONE)
                eglSurface = EGL14.eglCreateWindowSurface(display, config, surfaceTexture, surfAttribs, 0)
                check(eglSurface != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface failed" }
                check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) { "eglMakeCurrent failed" }

                renderer.onSurfaceCreated(null, null)

                var failedFrames = 0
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
                    try {
                        renderer.onDrawFrame(null)
                        failedFrames = 0
                    } catch (e: Exception) {
                        // One failed edit must not end rendering for the session. Its event has
                        // already left the queue, so the next frame continues with the rest.
                        telemetry.recordEngineError(e)
                        if (++failedFrames >= MAX_FAILED_FRAMES) throw e
                        requestRender()
                    }
                    if (!EGL14.eglSwapBuffers(display, eglSurface) && !stopped) {
                        telemetry.recordGlError("eglSwapBuffers", EGL14.eglGetError())
                    }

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
                EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                EGL14.EGL_NONE,
            )
            check(EGL14.eglChooseConfig(display, es3Attribs, 0, configs, 0, 1, numConfig, 0) && numConfig[0] > 0) {
                "No suitable RGBA8888 OpenGL ES 3 EGLConfig found"
            }
            return requireNotNull(configs[0])
        }
    }

    private companion object {
        /** Consecutive frames that may throw before the render thread gives up. */
        const val MAX_FAILED_FRAMES = 3
    }
}
