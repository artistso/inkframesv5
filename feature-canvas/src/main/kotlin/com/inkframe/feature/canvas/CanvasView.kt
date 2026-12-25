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
import androidx.compose.runtime.mutableStateOf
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
import com.inkframe.engine.gl.StrokeCancellation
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
    private val strokeConfig: (fingerDrawing: Boolean) -> StrokeConfig?,
    private val onEngineReady: (PaintEngine) -> Unit,
) : TextureView(context), TextureView.SurfaceTextureListener {

    /** What to draw with right now and where (the active cel's surface). */
    data class StrokeConfig(
        val targetSurfaceId: Long,
        val brush: Brush,
        val color: RgbaColor,
        val finishPreview: ((keep: Boolean) -> Boolean)? = null,
    )

    private val telemetry = DrawingTelemetry()
    private val renderer: CanvasRenderer
    private val backupStore = SurfaceBackupStore()
    private var glThread: GlRenderThread? = null

    init {
        isOpaque = false // Premultiplied RGBA outside the paper reveals the glass workspace.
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

    internal var archiveOwner: () -> Any? = { null }
    internal var publishArchive: (Project, List<String>?) -> Unit = { _, _ -> error("Missing project owner") }
    @Volatile private var opening: ArchiveHandoff? = null
    @Volatile private var documentVersion = 0L

    internal fun beginOpen(): ArchiveHandoff {
        lasso?.cancel()
        cancelOpen()
        return ArchiveHandoff(archiveOwner()).also { opening = it }
    }

    internal fun ownsOpen(ticket: ArchiveHandoff): Boolean =
        opening === ticket && archiveOwner() === ticket.owner

    internal fun cancelOpen() {
        opening?.cancel()
        opening = null
    }

    var onContextRestored: (() -> Unit)? = null
    @Volatile var eyedropperActive: Boolean = false
    @Volatile var fillActive: Boolean = false
    var onFilled: ((Boolean) -> Unit)? = null
    var onStrokeInput: ((String) -> Unit)? = null
    var onArtworkChanged: (() -> Unit)? = null
    var onColorSampled: ((RgbaColor?) -> Unit)? = null

    fun drawingReport(): DrawingReportSnapshot = telemetry.snapshot()

    fun requestRender() {
        glThread?.requestRender()
    }

    fun onPause() {
        lasso?.cancel()
        cancelOpen()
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
        updateViewSize(w, h)
        if (glThread != null) cancelOpen()
        glThread?.shutdown()
        glThread = GlRenderThread(surface, w, h).also {
            it.start()
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        updateViewSize(w, h)
        glThread?.onSizeChanged(w, h)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        lasso?.cancel()
        cancelOpen()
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

    /** The texture spans the window. Fit, pen and timeline share one physical-pixel transform. */
    private var workspace: PaperArea? = null
    private var circle: CirclePaper? = null

    internal fun setWorkspace(area: PaperArea, circular: Boolean) {
        val previous = workspace
        val wasCircular = circle != null
        if (previous == area && wasCircular == circular) return
        workspace = area
        if (wasCircular != circular) {
            circle = if (circular) CirclePaper(canvasW, canvasH) else null
            renderer.isCircular = circular
        }
        viewport = if (previous != null && userModifiedViewport) {
            viewport.reframe(previous, area, canvasW, canvasH, wasCircular, circular)
        } else fittedViewport()
        requestRender()
    }

    private fun fittedViewport() = workspace?.fit(canvasW, canvasH, circle != null)
        ?: ViewportTransform.fit(canvasW, canvasH, viewW, viewH)

    /** The hover lens and pen-down test use the same moving paper, even on a full-window texture. */
    fun isOverPaper(viewX: Float, viewY: Float): Boolean = onPaper(toCanvas(viewX, viewY))

    private fun onPaper(point: Vec2) = circle?.contains(point)
        ?: (point.x >= 0f && point.x < canvasW && point.y >= 0f && point.y < canvasH)

    fun runOnEngine(block: (PaintEngine) -> Unit) {
        renderer.post(CanvasRenderer.EngineEvent.Run(block))
        requestRender()
    }

    fun undo() {
        cancelOpen()
        // Only report a change after a real pixel undo, not a disabled/empty action.
        renderer.post(CanvasRenderer.EngineEvent.Run { engine ->
            if (engine.undo()) post { onArtworkChanged?.invoke() }
        })
        requestRender()
    }

    fun redo() {
        cancelOpen()
        renderer.post(CanvasRenderer.EngineEvent.Run { engine ->
            if (engine.redo()) post { onArtworkChanged?.invoke() }
        })
        requestRender()
    }

    private val selection = mutableStateOf<LassoTool?>(null)
    internal val lasso get() = selection.value

    internal fun beginLasso(state: StudioState, radius: Float) {
        if (lasso != null || state.isBusy || mode != Mode.IDLE || pendingFinger != null) {
            state.statusMessage = "Finish the current edit first"
            return
        }
        val target = LassoTarget.capture(state) ?: return
        cancelOpen()
        val project = target.project
        val epoch = renderer.contextEpoch
        val version = documentVersion
        state.statusMessage = null
        selection.value = LassoTool(this, target.surface, project.canvas.widthPx, project.canvas.heightPx,
            project.canvas.isCircular, radius, ownsCel = {
                version == documentVersion && epoch == renderer.contextEpoch && target.current(state)
            }, status = { state.statusMessage = it })
    }

    internal fun closeLasso(tool: LassoTool) {
        if (selection.value === tool) {
            selection.value = null
            contact.reset()
            multiFingerTap.reset()
            mode = Mode.IDLE
            navStart = null
            navIdA = -1
            navIdB = -1
        }
    }

    internal fun flipCel(id: Long, horizontal: Boolean, onStatus: (String) -> Unit) {
        cancelOpen()
        val version = documentVersion
        val epoch = renderer.contextEpoch
        runOnEngine { engine ->
            val result = runCatching {
                check(version == documentVersion && epoch == renderer.contextEpoch) { "Canvas changed" }
                engine.flipCel(id, horizontal)
            }
            post {
                if (version == documentVersion) onStatus(result.fold(
                    onSuccess = { changed ->
                        if (changed) {
                            onArtworkChanged?.invoke()
                            if (horizontal) "Flipped left to right" else "Flipped top to bottom"
                        } else "No visible change"
                    },
                    onFailure = { it.message ?: "Could not flip cel" },
                ))
            }
        }
    }

    private fun floodFillAtView(vx: Float, vy: Float, cfg: StrokeConfig) {
        val canvas = toCanvas(vx, vy)
        val px = canvas.x.toInt()
        val py = canvas.y.toInt()
        renderer.post(
            CanvasRenderer.EngineEvent.Run { engine ->
                val changed = engine.floodFill(cfg.targetSurfaceId, px, py, cfg.color)
                post {
                    onFilled?.invoke(changed)
                    if (changed) onArtworkChanged?.invoke()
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

    fun saveProject(project: Project, file: File, onResult: (Result<Unit>) -> Unit) {
        val version = documentVersion
        runOnEngine { engine ->
            val result = runCatching {
                check(version == documentVersion) { "Project changed before output" }
                file.parentFile?.mkdirs()
                BufferedOutputStream(FileOutputStream(file)).use { out ->
                    ProjectPackage.write(project, engine.celImageIO(), out)
                }
            }
            onResult(result)
        }
    }

    internal fun saveRecovery(project: Project, files: RecoveryGenerations, onResult: (Result<Unit>) -> Unit) {
        val version = documentVersion
        runOnEngine { engine ->
            onResult(runCatching {
                check(version == documentVersion) { "Project changed before autosave" }
                files.write { ProjectPackage.write(project, engine.celImageIO(), it) }
            })
        }
    }

    fun saveProjectAtomically(project: Project, file: File, onResult: (Result<Unit>) -> Unit) {
        val version = documentVersion
        runOnEngine { engine ->
            val result = runCatching {
                check(version == documentVersion) { "Project changed before output" }
                file.parentFile?.mkdirs()
                val atomicFile = AtomicFile(file)
                var stream: FileOutputStream? = null
                try {
                    stream = atomicFile.startWrite()
                    val buffered = BufferedOutputStream(stream)
                    ProjectPackage.write(project, engine.celImageIO(), buffered)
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
        openArchive(beginOpen(), { FileInputStream(file) }, null, onResult)
    }

    fun exportAnimation(
        plan: ExportPlanner.ExportPlan,
        format: ExportManager.ExportFormat,
        file: File,
        drawListFor: (Int) -> List<PaintEngine.LayerDrawSpec>,
        onProgress: ((Int, Int) -> Unit)? = null,
        onResult: (Result<File>) -> Unit,
    ) {
        // Snapshot Compose-owned layer choices now. The serialized GL task reads pixels
        // before later drawing events and rejects a replacement document by version.
        val version = documentVersion
        val epoch = renderer.contextEpoch
        val frozen = plan.copy(frames = plan.frames.toList())
        val draws = frozen.frames.associate { it.frameIndex to drawListFor(it.frameIndex).toList() }
        runOnEngine { engine ->
            val result = runCatching {
                check(version == documentVersion) { "Project changed before output" }
                check(epoch == renderer.contextEpoch &&
                    engine.canvasWidth == frozen.widthPx && engine.canvasHeight == frozen.heightPx
                ) { "Canvas changed before export. Please try again." }
                file.parentFile?.mkdirs()
                val frameFn: (Int) -> IntArray = { frameIndex ->
                    engine.renderFrameToArgb(draws.getValue(frameIndex))
                }
                val progress = onProgress?.let { cb -> ExportManager.Progress { d, t -> cb(d, t) } }
                when (format) {
                    ExportManager.ExportFormat.MP4 ->
                        ExportManager.exportMp4(frozen, file, frameFn, progress)
                    ExportManager.ExportFormat.GIF ->
                        FileOutputStream(file).use { out -> ExportManager.exportGif(frozen, out, frameFn, progress) }
                    ExportManager.ExportFormat.PNG_STILL ->
                        FileOutputStream(file).use { ExportManager.exportStill(frozen, it, frameFn) }
                    ExportManager.ExportFormat.PNG_SEQUENCE ->
                        FileOutputStream(file).use { out ->
                            ExportManager.exportPngSequence(frozen, out, frameRenderer = frameFn, progress = progress)
                        }
                }
                file
            }
            onResult(result)
        }
    }

    fun saveProjectTo(project: Project, out: OutputStream, onResult: (Result<Unit>) -> Unit) {
        val version = documentVersion
        runOnEngine { engine ->
            val result = runCatching {
                BufferedOutputStream(out).use {
                    check(version == documentVersion) { "Project changed before output" }
                    ProjectPackage.write(project, engine.celImageIO(), it)
                }
            }
            onResult(result)
        }
    }

    fun loadProjectFrom(input: InputStream, onResult: (Result<Project>) -> Unit) {
        openArchive(beginOpen(), { input }, null, onResult)
    }

    internal fun openArchive(
        ticket: ArchiveHandoff,
        input: () -> InputStream,
        layers: List<String>?,
        onResult: (Result<Project>) -> Unit,
    ) {
        runOnEngine { engine ->
            val result = runCatching {
                val epoch = renderer.contextEpoch
                val stream = input()
                if (opening !== ticket) stream.use { error("Open superseded") }
                engine.replaceFromArchive(BufferedInputStream(stream), backupStore) { project ->
                    ticket.publish({ task -> post { task() } }) {
                        check(epoch == renderer.contextEpoch && ownsOpen(ticket) &&
                            mode == Mode.IDLE && pendingFinger == null) {
                            "Project or canvas changed while opening"
                        }
                        val w = project.canvas.widthPx.toFloat()
                        val h = project.canvas.heightPx.toFloat()
                        val mask = if (project.canvas.isCircular) CirclePaper(w, h) else null
                        publishArchive(project, layers)
                        documentVersion++
                        canvasW = w
                        canvasH = h
                        circle = mask
                        renderer.isCircular = mask != null
                        // Projection notifications are presentation work, outside document commit.
                        runCatching { fitToScreen() }
                    }
                }
            }
            post {
                if (opening === ticket) opening = null
                onResult(result)
                requestRender()
            }
        }
    }

    /** Stage into a fresh surface and publish only to the initiating project and frame. */
    internal fun openImageLayer(
        ticket: ArchiveHandoff, id: Long, pixels: IntArray,
        install: () -> Unit, onResult: (Result<Unit>) -> Unit,
    ) {
        runOnEngine { engine ->
            val epoch = renderer.contextEpoch
            val result = runCatching {
                check(opening === ticket && !engine.isStroking && engine.surface(id) == null) { "Image import interrupted" }
                val w = engine.canvasWidth
                val h = engine.canvasHeight
                check(pixels.size == w * h) { "Canvas changed during import" }
                val upload = com.inkframe.engine.gl.PixelConvert.argbTopDownToRgbaBottomUp(pixels, w, h)
                try {
                    engine.getOrCreateSurface(id).writePixels(0, 0, w, h, upload)
                    check(android.opengl.GLES30.glGetError() == android.opengl.GLES30.GL_NO_ERROR) { "Image upload failed" }
                    ticket.publish({ task -> post { task() } }) {
                        check(epoch == renderer.contextEpoch && ownsOpen(ticket) &&
                            mode == Mode.IDLE && pendingFinger == null) { "Project changed during import" }
                        install()
                    }
                } catch (error: Throwable) {
                    engine.releaseSurface(id)
                    throw error
                }
            }
            post {
                if (opening === ticket) opening = null
                onResult(result)
                requestRender()
            }
        }
    }

    internal fun exportAnimationTo(
        plan: ExportPlanner.ExportPlan,
        format: ExportManager.ExportFormat,
        cacheDir: File,
        openDestination: () -> OutputStream,
        drawListFor: (Int) -> List<PaintEngine.LayerDrawSpec>,
        onProgress: ((Int, Int) -> Unit)? = null,
        onResult: (Result<Unit>) -> Unit,
    ) {
        stageExport(cacheDir, openDestination, onResult) { file, encoded ->
            exportAnimation(plan, format, file, drawListFor, onProgress, encoded)
        }
    }

    // --- Viewport (pan / pinch-zoom) ----------------------------------------

    private var viewW = 1f
    private var viewH = 1f
    private var canvasW = canvasWidth.toFloat()
    private var canvasH = canvasHeight.toFloat()
    private var viewportInitialized = false
    private var userModifiedViewport = false

    private val projection = mutableStateOf(ViewportTransform.IDENTITY)
    internal val gestureViewport get() = projection.value

    private var viewport: ViewportTransform = ViewportTransform.IDENTITY
        set(value) {
            val linearPartChanged = value.ax != field.ax || value.ay != field.ay
            field = value
            renderer.viewport = value
            projection.value = value
            if (linearPartChanged) onViewportChanged?.invoke(value.scale, value.rotation)
        }

    var onViewportChanged: ((scale: Float, rotationRad: Float) -> Unit)? = null

    private val minScale = 0.08f
    private val maxScale = 24f

    fun fitToScreen() {
        userModifiedViewport = false
        viewport = fittedViewport()
        requestRender()
    }

    fun resetZoom() {
        userModifiedViewport = true
        val bx = (workspace?.cx ?: viewW * .5f) - canvasW * .5f
        val by = (workspace?.cy ?: viewH * .5f) - canvasH * .5f
        viewport = ViewportTransform(1f, 0f, bx, by)
        requestRender()
    }

    /** Rotates the paper about its own center by [deltaDeg] degrees. */
    fun rotateByDegrees(deltaDeg: Float) {
        val rad = Math.toRadians(deltaDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val center = viewport.canvasToView(Vec2(canvasW / 2f, canvasH / 2f))
        val cx = center.x
        val cy = center.y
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
        if (w > 0 && h > 0) updateViewSize(w, h)
    }

    // TextureView and its SurfaceTexture may both announce the same resize.
    private fun updateViewSize(w: Int, h: Int) {
        val width = w.toFloat()
        val height = h.toFloat()
        if (viewportInitialized && width == viewW && height == viewH) return
        // setWorkspace owns reframing. A later texture callback must not apply it twice.
        val next = if (workspace != null) viewport else if (viewportInitialized && userModifiedViewport) {
            viewport.resized(viewW, viewH, width, height)
        } else {
            ViewportTransform.fit(canvasW, canvasH, width, height)
        }
        viewW = width
        viewH = height
        viewportInitialized = true
        viewport = next
        // The texture callback wakes GL with the matching dimensions. Requesting a
        // draw from layout here could present the new transform on the old surface.
    }

    // --- Input arbitration: 1 pointer draws, 2+ pointers pan/zoom/rotate/tap -

    private enum class Mode { IDLE, DRAW, NAVIGATE, CONTINUE_PAN }
    private var mode = Mode.IDLE
    private val contact = StrokeContact()
    private var lastDrawSample: InputSample? = null
    private val multiFingerTap = MultiFingerTapDetector(
        maxDriftPx = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat(),
    )

    private var pendingFinger: InputSample? = null
    private var provisional: StrokeConfig? = null
    private var navStart: ViewportTransform? = null
    private var wasModified = false

    private var navIdA = -1
    private var navIdB = -1
    private var prevAx = 0f; private var prevAy = 0f
    private var prevBx = 0f; private var prevBy = 0f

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
     * overlay across the whole workspace. Receives raw Android MotionEvents (including
     * S Pen pressure, tilt, orientation, hardware eraser, and historical samples).
     */
    fun handleCanvasMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) cancelOpen()
        fun sample(idx: Int, hist: Int = -1): InputSample {
            val x: Float; val y: Float; val p: Float; val tilt: Float; val orient: Float
            if (hist >= 0) {
                x = event.getHistoricalX(idx, hist)
                y = event.getHistoricalY(idx, hist)
                p = event.getHistoricalPressure(idx, hist).coerceIn(0f, 1f)
                tilt = event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, idx, hist)
                orient = event.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, idx, hist)
            } else {
                x = event.getX(idx); y = event.getY(idx)
                p = event.getPressure(idx).coerceIn(0f, 1f)
                tilt = event.getAxisValue(MotionEvent.AXIS_TILT, idx)
                orient = event.getAxisValue(MotionEvent.AXIS_ORIENTATION, idx)
            }
            // Zero is a valid light contact pressure for a pen. Only non-pen devices
            // with no pressure information need the conventional half-pressure fallback.
            val tool = event.getToolType(idx)
            val isPen = isStylusTool(tool)
            val pressure = if (!isPen && p <= 0f) 0.5f else p
            val time = if (hist < 0) event.eventTime else event.getHistoricalEventTime(hist)
            return InputSample(toCanvas(x, y), pressure, time, tilt, orient)
        }

        fun extend(index: Int, history: Int = -1, lift: Boolean = false) {
            val point = sample(index, history)
            val previous = lastDrawSample ?: return
            val mask = circle
            if (mask != null && !mask.contains(point.pos)) {
                // Finish at the first crossing. Re-entering must not bridge the hidden arc.
                val edge = mask.exit(previous.pos, point.pos)
                if (edge != previous.pos) renderer.post(CanvasRenderer.EngineEvent.Extend(
                    point.copy(pos = edge, pressure = previous.pressure),
                ))
                lastDrawSample = null
                return
            }
            // A lift may be the only event carrying the end of a fast line.
            if (lift && previous.pos == point.pos) return
            val next = if (lift && event.getPressure(index) <= 0f) {
                point.copy(pressure = previous.pressure)
            } else point
            lastDrawSample = next
            renderer.post(CanvasRenderer.EngineEvent.Extend(next))
        }

        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            lasso?.abortDrag()
            // A new stream can follow an interrupted one with no delivered CANCEL.
            if (mode == Mode.DRAW) cancelActiveStroke(StrokeCancellation.SYSTEM)
            contact.reset()
            multiFingerTap.reset()
            pendingFinger = null
            navStart = null
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            pendingFinger = null
            telemetry.recordTouchPointerDown()
        }
        if (action == MotionEvent.ACTION_CANCEL) pendingFinger = null
        // A first finger may be the start of a pinch. Defer cel creation, Fill and
        // sampling until a single-finger gesture is established. Pens start immediately.
        val pending = pendingFinger
        if (pending != null && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) {
            for (h in 0 until event.historySize) {
                multiFingerTap.onPointerMove(event.getPointerId(0), event.getHistoricalX(0, h), event.getHistoricalY(0, h))
            }
            multiFingerTap.onPointerMove(event.getPointerId(0), event.x, event.y)
            if (action == MotionEvent.ACTION_UP || (multiFingerTap.movedBeyondTap && !fillActive && !eyedropperActive)) {
                pendingFinger = null
                if (event.flags and MotionEvent.FLAG_CANCELED == 0) {
                    startContact(pending, event.getPointerId(0), MotionEvent.TOOL_TYPE_FINGER)
                }
            }
        }
        if (action == MotionEvent.ACTION_UP) telemetry.recordTouchUp()
        if (action == MotionEvent.ACTION_CANCEL) telemetry.recordTouchCancel()
        val owner = if (contact.pointerId < 0) -1 else event.findPointerIndex(contact.pointerId)
        when (val decision = contact.route(action, owner, event.actionIndex, event.flags)) {
            StrokeContact.Action.IGNORE -> return true
            StrokeContact.Action.CANCEL -> {
                lasso?.abortDrag()
                cancelActiveStroke(StrokeCancellation.SYSTEM)
                multiFingerTap.reset()
                requestRender()
                return true
            }
            StrokeContact.Action.SAMPLE, StrokeContact.Action.COMMIT -> {
                val lift = decision == StrokeContact.Action.COMMIT
                lasso?.let { tool ->
                    for (i in 0 until event.historySize) {
                        tool.sample(toCanvas(event.getHistoricalX(owner, i), event.getHistoricalY(owner, i)), false)
                    }
                    tool.sample(toCanvas(event.getX(owner), event.getY(owner)), lift)
                    return true
                }
                val x = event.getX(owner)
                val y = event.getY(owner)
                val pos = toCanvas(x, y)
                if (!lift) telemetry.recordTouchMove(x, y, pos.x, pos.y)
                for (i in 0 until event.historySize) extend(owner, i)
                extend(owner, lift = lift)
                if (lift) {
                    commitActiveStroke()
                    multiFingerTap.reset()
                } else {
                    multiFingerTap.onPointerMove(contact.pointerId, x, y)
                }
                requestRender()
                return true
            }
            StrokeContact.Action.YIELD_TO_TOUCH -> {
                lasso?.abortDrag() ?: cancelActiveStroke(StrokeCancellation.NAVIGATION)
            }
            StrokeContact.Action.TOUCH -> Unit
        }

        // Include lift-only motion and batched movement when disambiguating a tap.
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_POINTER_UP ||
            action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_DOWN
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
                mode = Mode.IDLE
                val selecting = lasso
                if (selecting != null) {
                    contact.begin(event.getPointerId(0), toolType)
                    selecting.down(cPos, onPaper(cPos))
                } else if (onPaper(cPos)) {
                    if (workspace != null && toolType == MotionEvent.TOOL_TYPE_FINGER) {
                        pendingFinger = sample(0)
                    } else startContact(sample(0), event.getPointerId(0), toolType)
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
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
                if (mode == Mode.NAVIGATE || mode == Mode.CONTINUE_PAN) updateNavigation(event)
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
                } else if (mode == Mode.NAVIGATE && multiFingerTap.canContinuePan) {
                    val remaining = if (event.actionIndex == 0) 1 else 0
                    navIdA = event.getPointerId(remaining)
                    navIdB = -1
                    prevAx = event.getX(remaining)
                    prevAy = event.getY(remaining)
                    mode = Mode.CONTINUE_PAN
                } else {
                    mode = Mode.IDLE
                    navIdA = -1; navIdB = -1
                }
            }

            MotionEvent.ACTION_UP -> {
                if (mode == Mode.CONTINUE_PAN) updateNavigation(event)
                navStart = null
                if (lasso != null) multiFingerTap.reset()
                else when (multiFingerTap.onAllPointersUp(event.eventTime)) {
                    MultiFingerTapDetector.TapAction.UNDO -> undo()
                    MultiFingerTapDetector.TapAction.REDO -> redo()
                    MultiFingerTapDetector.TapAction.NONE -> Unit
                }
                mode = Mode.IDLE
                navIdA = -1; navIdB = -1
                requestRender()
            }

            MotionEvent.ACTION_CANCEL -> {
                navStart?.let {
                    viewport = it
                    userModifiedViewport = wasModified
                }
                navStart = null
                multiFingerTap.reset()
                mode = Mode.IDLE
                navIdA = -1; navIdB = -1
                requestRender()
            }

            else -> return false
        }
        return true
    }

    private fun startContact(first: InputSample, id: Int, tool: Int) {
        when {
            eyedropperActive -> {
                val p = viewport.canvasToView(first.pos)
                sampleColorAtView(p.x, p.y)
            }
            fillActive -> {
                val p = viewport.canvasToView(first.pos)
                val cfg = strokeConfig(false)
                if (cfg != null) floodFillAtView(p.x, p.y, cfg) else onFilled?.invoke(false)
            }
            else -> {
                // A hidden or locked layer may still be navigated.
                val cfg = strokeConfig(tool == MotionEvent.TOOL_TYPE_FINGER) ?: return
                provisional = cfg.takeIf { it.finishPreview != null }
                mode = Mode.DRAW
                contact.begin(id, tool)
                lastDrawSample = first
                renderer.post(CanvasRenderer.EngineEvent.Begin(
                    cfg.targetSurfaceId, brushForStylusTool(cfg.brush, tool), cfg.color, first,
                ))
                requestRender()
            }
        }
    }

    private fun cancelActiveStroke(reason: StrokeCancellation) {
        val preview = provisional
        provisional = null
        preview?.finishPreview?.invoke(false)
        renderer.post(CanvasRenderer.EngineEvent.Run { e ->
            // A project replacement resets GL and may have reused the surface id.
            val discard = preview != null && e.isStroking
            e.cancelStroke(reason)
            if (discard && preview != null) e.releaseSurface(preview.targetSurfaceId)
        })
        lastDrawSample = null
        mode = Mode.IDLE
    }

    private fun commitActiveStroke() {
        if (provisional?.finishPreview?.invoke(true) == false) {
            cancelActiveStroke(StrokeCancellation.SYSTEM)
            requestRender()
            return
        }
        provisional = null
        renderer.post(CanvasRenderer.EngineEvent.End { committed ->
            if (committed) post { onArtworkChanged?.invoke() }
        })
        lastDrawSample = null
        mode = Mode.IDLE
    }

    private fun beginNavigation(event: MotionEvent) {
        if (navStart == null) {
            navStart = viewport
            wasModified = userModifiedViewport
        }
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
        if (ia < 0) return
        if (mode == Mode.CONTINUE_PAN) {
            val x = event.getX(ia)
            val y = event.getY(ia)
            viewport = viewport.pan(x - prevAx, y - prevAy)
            prevAx = x
            prevAy = y
            requestRender()
            return
        }
        val ib = event.findPointerIndex(navIdB)
        if (ib < 0) return
        if (!multiFingerTap.canContinuePan) {
            // prev stays at the gesture origin until the first accepted movement.
            val dx = prevBx - prevAx
            val dy = prevBy - prevAy
            for (h in 0 until event.historySize) {
                multiFingerTap.onSpanChange(
                    event.getHistoricalX(ib, h) - event.getHistoricalX(ia, h) - dx,
                    event.getHistoricalY(ib, h) - event.getHistoricalY(ia, h) - dy,
                )
            }
            multiFingerTap.onSpanChange(
                event.getX(ib) - event.getX(ia) - dx, event.getY(ib) - event.getY(ia) - dy,
            )
            if (!multiFingerTap.canContinuePan) return
        }
        val curA = Vec2(event.getX(ia), event.getY(ia))
        val curB = Vec2(event.getX(ib), event.getY(ib))
        val prevA = Vec2(prevAx, prevAy)
        val prevB = Vec2(prevBx, prevBy)

        val curMidX = (curA.x + curB.x) * 0.5f
        val curMidY = (curA.y + curB.y) * 0.5f

        var next = viewport.applyGesture(prevA, prevB, curA, curB)
        val fit = fittedViewport().scale
        next = next.withScaleClamped(minOf(minScale, fit / 4f), maxOf(maxScale, fit * 8f), curMidX, curMidY)

        userModifiedViewport = true
        viewport = next
        requestRender()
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
