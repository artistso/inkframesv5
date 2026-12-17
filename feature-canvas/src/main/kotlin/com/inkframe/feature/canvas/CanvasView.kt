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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import com.inkframe.engine.gl.EngineCanvasGuard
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
    model: () -> Project,
    private val activation: () -> Any,
    private val publishArchive: (Project, List<String>?) -> (Boolean) -> Unit,
) : TextureView(context), TextureView.SurfaceTextureListener {

    /** What to draw with right now and where (the active cel's surface). */
    data class StrokeConfig(val targetSurfaceId: Long, val brush: Brush, val color: RgbaColor)

    internal var normalizedLoad = false
        private set
    private val documents = DocumentSwitch(model, activation)
    private val mainThread = android.os.Handler(android.os.Looper.getMainLooper())
    private val telemetry = DrawingTelemetry()
    private val renderer: CanvasRenderer
    private val backupStore = SurfaceBackupStore()
    // shutdown's bounded UI join can expire during decoding or backup.
    // Keep exclusive ownership through EGL teardown, including rapid replacements.
    private val renderOwner = java.util.concurrent.locks.ReentrantLock()
    @Volatile internal var beforeEglCleanupForTest: (() -> Unit)? = null
    private var glThread: GlRenderThread? = null
    private var abortArchiveOnDetach: (() -> Unit)? = null

    internal var moveEditor by mutableStateOf<MoveEditor?>(null)
        private set
    internal var handTool by mutableStateOf(false)
    private var handStart = Vec2(0f, 0f)
    private var handOrigin = ViewportTransform.IDENTITY

    internal fun startMove(state: StudioState) {
        if (moveEditor != null || mode != Mode.IDLE || multiContact || documents.pending || state.isBusy ||
            state.archivePublishing || !documents.ownsActivation() || !isAvailable) return
        state.stop()
        val layer = state.activeLayer
        val frame = state.currentFrame
        val id = layer.cels[frame]?.surfaceId
        val error = when {
            layer.locked -> "Unlock this layer to move artwork"
            !layer.visible -> "Show this layer to move artwork"
            id == null -> "Select a frame with its own drawing"
            state.project.scenes.sumOf { sc -> sc.layers.sumOf { l ->
                l.cels.values.count { it.surfaceId == id }
            } } > 1 -> "Duplicate the shared drawing before moving it"
            else -> null
        }
        if (error != null || id == null) {
            state.statusMessage = error
            return
        }
        handTool = false
        state.fillActive = false
        state.eyedropperActive = false
        val session = MoveEditor(id, canvasWidthPx, canvasHeightPx, activation(), renderer.contextEpoch,
            valid = {
                state.currentFrame == frame && state.activeLayerId == layer.id &&
                    !state.activeLayer.locked && state.activeLayer.visible &&
                    state.activeLayer.cels[frame]?.surfaceId == id && !state.isBusy && !state.isPlaying
            },
            preview = { renderer.placement = it; requestRender() },
        )
        moveEditor = session
        renderer.onPreviewError = {
            mainThread.post {
                if (moveEditor === session && !session.saving) {
                    cancelMove()
                    state.statusMessage = "Move preview unavailable. Drawing unchanged."
                }
            }
        }
        renderer.postControl { engine ->
            val bounds = runCatching { engine.inkBounds(id) }
            mainThread.post {
                if (moveEditor === session) {
                    val rect = bounds.getOrNull()
                    if (rect != null && owns(session)) session.loaded(rect) else {
                        cancelMove()
                        state.statusMessage = if (bounds.isFailure) "Could not read this drawing" else "No ink on this frame"
                    }
                }
            }
        }
        requestRender()
    }

    private fun owns(edit: MoveEditor) = !documents.pending && edit.activation === activation() &&
        renderer.contextEpoch == edit.epoch && edit.valid()

    private fun closeMove() {
        renderer.placement = null
        renderer.onPreviewError = {}
        moveEditor = null
        requestRender()
    }

    internal fun cancelMove() {
        if (moveEditor?.saving == false) closeMove()
    }

    internal fun applyMove() {
        val edit = moveEditor ?: return
        val value = edit.value ?: return
        if (!edit.ready || edit.selecting || !value.changed || value.clips(edit.width, edit.height)) return
        if (!owns(edit)) return cancelMove()
        edit.saving = true
        renderer.postControl { engine ->
            val result = runCatching {
                check(edit.activation === activation() && renderer.contextEpoch == edit.epoch && !documents.pending)
                engine.applyPlacement(value)
            }
            // Never composite the same move a second time after the surface swap.
            renderer.placement = null
            mainThread.post {
                if (moveEditor === edit) {
                    if (result.isSuccess && result.getOrNull() == true) {
                        closeMove()
                        if (edit.activation === activation()) onArtworkChanged?.invoke()
                    } else if (!owns(edit)) {
                        closeMove()
                    } else {
                        edit.saving = false
                        edit.message = if (result.isFailure) "Could not apply. Drawing unchanged." else "No pixels changed"
                        renderer.placement = value
                        requestRender()
                    }
                }
            }
        }
        requestRender()
    }

    override fun onDetachedFromWindow() {
        cancelMove()
        abortArchiveOnDetach?.invoke()
        super.onDetachedFromWindow()
    }

    /**
     * Current document canvas size in pixels. Starts at the size of the project that was
     * open when this view was created and follows a loaded document (see
     * [rebindEngineToDocument]) so view→canvas mapping, fit, save, and export always use
     * the loaded document's dimensions.
     */
    @Volatile private var canvasWidthPx: Int = canvasWidth
    @Volatile private var canvasHeightPx: Int = canvasHeight

    init {
        isOpaque = false // RGBA8888 window. Outside the sheet, reveal the workspace.
        // Compose sibling touch overlay owns MotionEvent dispatch directly so AndroidViewHolder
        // never competes with Compose hit-testing or synthesizes spurious ACTION_CANCEL events.
        isClickable = false
        isFocusable = false
        renderer = CanvasRenderer(
            context = context,
            initialCanvasWidth = canvasWidth,
            initialCanvasHeight = canvasHeight,
            sceneProvider = sceneProvider,
            backgroundColorProvider = backgroundColorProvider,
            onEngineReady = onEngineReady,
            backupStore = backupStore,
            onContextRestored = { post { onContextRestored?.invoke() } },
            telemetry = telemetry,
            switching = { documents.pending },
        )
        surfaceTextureListener = this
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
        cancelMove()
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
        updatePaperSize(w, h)
        glThread?.shutdown()
        glThread = GlRenderThread(surface, w, h).also {
            it.start()
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        updatePaperSize(w, h)
        glThread?.onSizeChanged(w, h)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        cancelMove()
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

    private var circlePaper: CirclePaper? = null

    private var workspace: PaperArea? = null
    internal var layerLocked = false
    internal var onLockedTap: (() -> Unit)? = null
    private var lockedTap = false
    private var multiContact = false
    internal fun setWorkspace(area: PaperArea) {
        val before = workspace
        if (before == area) return
        workspace = area
        viewport = if (before != null && userModifiedViewport) {
            viewport.reframe(before, area, canvasW, canvasH, circlePaper != null)
        } else fittedViewport()
        requestRender()
    }

    private fun fittedViewport() = workspace?.fit(canvasW, canvasH, circlePaper != null)
        ?: circlePaper?.fit(viewW, viewH)
        ?: ViewportTransform.fit(canvasW, canvasH, viewW, viewH)

    private fun onPaper(pos: Vec2) = circlePaper?.contains(pos)
        ?: (pos.x >= 0f && pos.y >= 0f && pos.x < canvasW && pos.y < canvasH)

    internal val canSwitchPaper: Boolean
        get() = mode == Mode.IDLE && !multiContact && moveEditor == null && !documents.pending

    fun setCircularMask(circular: Boolean) {
        if (renderer.isCircular != circular) {
            circlePaper = if (circular) CirclePaper(canvasW, canvasH) else null
            renderer.isCircular = circular
            if (viewportInitialized) fitToScreen() else requestRender()
        }
    }

    fun runOnEngine(block: (PaintEngine) -> Unit) {
        renderer.post(CanvasRenderer.EngineEvent.Run(block))
        requestRender()
    }

    fun undo() {
        if (moveEditor != null) return
        renderer.post(CanvasRenderer.EngineEvent.Undo)
        onArtworkChanged?.invoke()
        requestRender()
    }

    fun redo() {
        if (moveEditor != null) return
        renderer.post(CanvasRenderer.EngineEvent.Redo)
        onArtworkChanged?.invoke()
        requestRender()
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
        checkedIo(documents.capture(project), onResult) { engine ->
            requireCanvasMatches(engine, "SAVE", project)
            file.parentFile?.mkdirs()
            BufferedOutputStream(FileOutputStream(file)).use { out ->
                ProjectPackage.write(project, engine.celImageIO(), out)
            }
        }
    }

    fun saveProjectAtomically(
        project: Project,
        file: File,
        writeLock: Any? = null,
        beforeWrite: () -> Unit = {},
        onResult: (Result<Unit>) -> Unit,
    ) {
        checkedIo(documents.capture(project), onResult) { engine ->
            val persist = {
                requireCanvasMatches(engine, "SAVE", project)
                file.parentFile?.mkdirs()
                beforeWrite()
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
            if (writeLock == null) persist() else synchronized(writeLock) { persist() }
        }
    }

    /** Main and GL never wait for each other. Pending gates normal engine events and I/O. */
    private fun rebindEngineToDocument(
        input: () -> InputStream,
        frameLayers: List<String>? = null,
        onResult: (Result<Project>) -> Unit,
    ) {
        renderer.postControl { engine ->
            val epoch = renderer.contextEpoch
            val prepared = runCatching { engine.stageArchive(input()) }
            mainThread.post {
                val staged = prepared.getOrElse { failure ->
                    documents.finish(false)
                    requestRender()
                    onResult(Result.failure(failure))
                    return@post
                }
                val loaded = staged.loaded
                val publication = runCatching {
                    check(isAttachedToWindow && documents.ownsActivation() && renderer.contextEpoch == epoch) {
                        "Canvas was replaced before archive publication"
                    }
                    publishArchive(loaded.project, frameLayers)
                }
                val resolve = publication.getOrNull()
                val publishedActivation = activation()
                val commitGate = ArchiveCommitGate(epoch)
                abortArchiveOnDetach = {
                    if (commitGate.detach()) {
                        resolve?.invoke(false)
                        documents.finish(false)
                        mainThread.post { onResult(Result.failure(IllegalStateException("Canvas detached during archive load"))) }
                    }
                }
                if (!isAttachedToWindow) abortArchiveOnDetach?.invoke()
                renderer.postControl finalize@{ current ->
                    val epochStillCurrent = current === engine && renderer.contextEpoch == epoch
                    val ownsPublication = resolve != null && activation() === publishedActivation
                    val claim = commitGate.claimOnGl(renderer.contextEpoch, epochStillCurrent && ownsPublication)
                    if (claim == ArchiveCommitGate.Claim.ALREADY_RESOLVED) {
                        staged.abort(epochStillCurrent)
                        return@finalize
                    }
                    val failure = publication.exceptionOrNull() ?: when {
                        claim == ArchiveCommitGate.Claim.COMMIT -> null
                        !epochStillCurrent -> IllegalStateException("GL context changed during archive load")
                        else -> IllegalStateException("Canvas was replaced")
                    }
                    if (failure == null) {
                        staged.commit(backupStore)
                        val canvas = loaded.project.canvas
                        renderer.updateCanvasSize(canvas.widthPx, canvas.heightPx)
                        telemetry.recordEngineCanvas(canvas.widthPx, canvas.heightPx)
                    } else {
                        staged.abort(epochStillCurrent)
                    }
                    mainThread.post {
                        abortArchiveOnDetach = null
                        resolve?.invoke(failure == null)
                        if (failure == null) {
                            normalizedLoad = loaded.normalized.isNotEmpty()
                            val canvas = loaded.project.canvas
                            adoptLoadedCanvasSize(canvas.widthPx, canvas.heightPx)
                        }
                        documents.finish(failure == null)
                        requestRender()
                        if (failure == null) {
                            onResult(Result.success(loaded.project))
                            if (normalizedLoad) {
                                android.widget.Toast.makeText(
                                    context, "Legacy cel sizes adjusted at top left. Keep the original and save a copy.",
                                    android.widget.Toast.LENGTH_LONG,
                                ).show()
                            }
                        } else onResult(Result.failure(failure))
                    }
                }
                requestRender()
            }
        }
        requestRender()
    }

    private fun <T> checkedIo(
        ticket: Any?,
        onResult: (Result<T>) -> Unit,
        write: (PaintEngine) -> T,
    ) {
        renderer.postControl { engine ->
            onResult(runCatching {
                documents.execute(ticket) { write(engine) }
            })
        }
        requestRender()
    }

    /** Main-thread part of [rebindEngineToDocument]: refits the viewport to the new paper. */
    private fun adoptLoadedCanvasSize(width: Int, height: Int) {
        if (canvasWidthPx == width && canvasHeightPx == height) return
        canvasWidthPx = width
        canvasHeightPx = height
        if (circlePaper != null) circlePaper = CirclePaper(canvasW, canvasH)
        viewportInitialized = true
        userModifiedViewport = false
        viewport = fittedViewport()
        requestRender()
    }

    /** Fails closed if the engine is still sized for a different document than [project]. */
    private fun requireCanvasMatches(engine: PaintEngine, operation: String, project: Project) {
        EngineCanvasGuard.requireMatch(
            operation = operation,
            documentWidth = project.canvas.widthPx,
            documentHeight = project.canvas.heightPx,
            engineWidth = engine.canvasWidth,
            engineHeight = engine.canvasHeight,
        )
    }

    fun loadProject(file: File, onResult: (Result<Project>) -> Unit) {
        cancelMove()
        if (!documents.begin()) return onResult(Result.failure(IllegalStateException("Document switch in progress")))
        rebindEngineToDocument({ BufferedInputStream(FileInputStream(file)) }, onResult = onResult)
    }

    fun exportAnimation(
        plan: ExportPlanner.ExportPlan,
        format: ExportManager.ExportFormat,
        file: File,
        drawListFor: (Int) -> List<PaintEngine.LayerDrawSpec>,
        onProgress: ((Int, Int) -> Unit)? = null,
        onResult: (Result<File>) -> Unit,
    ) {
        checkedIo(documents.capture(), onResult) { engine ->
            EngineCanvasGuard.requireMatch(
                operation = "EXPORT",
                documentWidth = plan.widthPx,
                documentHeight = plan.heightPx,
                engineWidth = engine.canvasWidth,
                engineHeight = engine.canvasHeight,
            )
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
    }

    fun saveProjectTo(project: Project, open: () -> OutputStream?, onResult: (Result<Unit>) -> Unit) {
        checkedIo(documents.capture(project), onResult) { engine ->
            requireCanvasMatches(engine, "SAVE", project)
            BufferedOutputStream(checkNotNull(open()) { "Cannot open destination" }).use { ProjectPackage.write(project, engine.celImageIO(), it) }
        }
    }

    fun loadProjectFrom(input: InputStream, frameLayers: List<String>? = null, onResult: (Result<Project>) -> Unit) {
        cancelMove()
        if (!documents.begin()) {
            input.close()
            return onResult(Result.failure(IllegalStateException("Document switch in progress")))
        }
        rebindEngineToDocument({ BufferedInputStream(input) }, frameLayers, onResult)
    }

    fun exportAnimationTo(
        plan: ExportPlanner.ExportPlan,
        format: ExportManager.ExportFormat,
        openStream: (() -> OutputStream?)? = null,
        openDescriptor: (() -> android.os.ParcelFileDescriptor?)? = null,
        drawListFor: (Int) -> List<PaintEngine.LayerDrawSpec>,
        onProgress: ((Int, Int) -> Unit)? = null,
        onResult: (Result<Unit>) -> Unit,
    ) {
        checkedIo(documents.capture(), onResult) { engine ->
            EngineCanvasGuard.requireMatch(
                operation = "EXPORT",
                documentWidth = plan.widthPx,
                documentHeight = plan.heightPx,
                engineWidth = engine.canvasWidth,
                engineHeight = engine.canvasHeight,
            )
            val frameFn: (Int) -> IntArray = { frameIndex ->
                engine.renderFrameToArgb(drawListFor(frameIndex))
            }
            val progress = onProgress?.let { cb -> ExportManager.Progress { d, t -> cb(d, t) } }
            when (format) {
                ExportManager.ExportFormat.MP4 -> {
                    checkNotNull(openDescriptor?.invoke()) { "Cannot open video destination" }.use {
                        ExportManager.exportMp4(plan, it.fileDescriptor, frameFn, progress)
                    }
                }
                ExportManager.ExportFormat.GIF -> {
                    val stream = checkNotNull(openStream?.invoke()) { "Cannot open destination" }
                    ExportManager.exportGif(plan, stream, frameFn, progress)
                }
                ExportManager.ExportFormat.PNG_SEQUENCE -> {
                    val stream = checkNotNull(openStream?.invoke()) { "Cannot open destination" }
                    ExportManager.exportPngSequence(plan, stream, frameRenderer = frameFn, progress = progress)
                }
            }
        }
    }

    // --- Viewport (pan / pinch-zoom) ----------------------------------------

    private var viewW = 1f
    private var viewH = 1f
    private val canvasW: Float get() = canvasWidthPx.toFloat()
    private val canvasH: Float get() = canvasHeightPx.toFloat()
    private var viewportInitialized = false
    private var userModifiedViewport = false

    private var projection by mutableStateOf(ViewportTransform.IDENTITY)
    private var viewport: ViewportTransform
        get() = projection
        set(value) {
            val metricsChanged = projection.ax != value.ax || projection.ay != value.ay
            projection = value
            renderer.viewport = value
            if (metricsChanged) onViewportChanged?.invoke(value.scale, value.rotation)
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
        val bx = (workspace?.cx ?: viewW / 2f) - canvasW / 2f
        val by = (workspace?.cy ?: viewH / 2f) - canvasH / 2f
        viewport = ViewportTransform(1f, 0f, bx, by)
        requestRender()
    }

    /** Rotates the canvas around its own center by [deltaDeg] degrees. */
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
        if (w > 0 && h > 0) {
            updatePaperSize(w, h)
            requestRender()
        }
    }

    private fun updatePaperSize(width: Int, height: Int) {
        val oldW = viewW
        val oldH = viewH
        viewW = width.toFloat()
        viewH = height.toFloat()
        if (!viewportInitialized || !userModifiedViewport) {
            viewportInitialized = true
            viewport = fittedViewport()
        } else if (workspace == null && (viewW != oldW || viewH != oldH)) {
            viewport = viewport.resizedPaper(oldW, oldH, viewW, viewH)
        }
    }

    // --- Input arbitration: 1 pointer draws, 2+ pointers pan/zoom/rotate/tap -

    private enum class Mode { IDLE, PENDING, DRAW, NAVIGATE, HAND }
    private var pendingDown: InputSample? = null
    private var navigationOrigin: ViewportTransform? = null
    private var originallyModified = false
    private var mode = Mode.IDLE
    private var physicalEraserStroke = false
    private var activeStrokeCfg: StrokeConfig? = null
    private val multiFingerTap = MultiFingerTapDetector(
        maxDriftPx = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat(),
    )
    private var lastContact: InputSample? = null
    internal val gestureViewport: ViewportTransform get() = viewport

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
     * overlay across the entire workspace. Receives raw Android MotionEvents (including
     * S Pen pressure, tilt, orientation, hardware eraser, and historical samples).
     */
    fun handleCanvasMotionEvent(event: MotionEvent): Boolean {
        if (documents.pending) return true
        moveEditor?.let { edit ->
            if (!owns(edit)) {
                cancelMove()
                return true
            }
            // The second contact cancels only the in-progress object drag. Route the
            // remaining gesture to the camera, without interpreting it as an Undo tap.
            // Keep the camera in charge through the final UP or CANCEL, including
            // the interval after one finger lifts and navigation becomes idle.
            if (!multiContact || event.actionMasked == MotionEvent.ACTION_DOWN) {
                multiContact = false
                edit.handle(event, viewport, resources.displayMetrics.density)
                if (event.actionMasked != MotionEvent.ACTION_POINTER_DOWN) return true
                multiFingerTap.reset()
                multiFingerTap.onPointerDown(event.getPointerId(0), event.getX(0), event.getY(0), 1, event.eventTime)
                navigationOrigin = viewport
                originallyModified = userModifiedViewport
            }
        }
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
            val pressure = if (p <= 0f) 0.5f else p
            val time = if (hist >= 0) event.getHistoricalEventTime(hist) else event.eventTime
            return InputSample(toCanvas(x, y), pressure, time, tilt, orient)
        }

        // A fast pan can arrive entirely in batched samples or the lift itself.
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            navigationOrigin = viewport
            originallyModified = userModifiedViewport
            multiContact = false
            lockedTap = false
            pendingDown = null
            multiFingerTap.reset()
        } else if (event.actionMasked != MotionEvent.ACTION_CANCEL) {
            for (i in 0 until event.pointerCount) {
                val id = event.getPointerId(i)
                for (h in 0 until event.historySize) {
                    multiFingerTap.onPointerMove(id, event.getHistoricalX(i, h), event.getHistoricalY(i, h))
                }
                multiFingerTap.onPointerMove(id, event.getX(i), event.getY(i))
            }
            if (mode == Mode.NAVIGATE && multiFingerTap.movedBeyondTap) {
                updateNavigation(event)
                requestRender()
            }
        }
        if (mode == Mode.HAND && (event.actionMasked == MotionEvent.ACTION_MOVE ||
                event.actionMasked == MotionEvent.ACTION_UP)) {
            val delta = Vec2(event.x, event.y) - handStart
            viewport = handOrigin.copy(bx = handOrigin.bx + delta.x, by = handOrigin.by + delta.y)
            userModifiedViewport = true
            requestRender()
        }
        if (mode == Mode.PENDING && (event.actionMasked == MotionEvent.ACTION_UP ||
                (event.actionMasked == MotionEvent.ACTION_MOVE && multiFingerTap.movedBeyondTap &&
                    !eyedropperActive && !fillActive))) {
            val down = checkNotNull(pendingDown)
            pendingDown = null
            mode = Mode.IDLE
            if (onPaper(down.pos) && (!layerLocked || eyedropperActive)) {
                startContact(down, MotionEvent.TOOL_TYPE_FINGER)
            }
        }
        if (mode == Mode.DRAW && (event.actionMasked == MotionEvent.ACTION_MOVE ||
                event.actionMasked == MotionEvent.ACTION_UP)) {
            for (h in 0 until event.historySize) {
                val point = sample(0, h)
                extendStroke(point)
                if (lastContact == null) break
            }
            val point = sample(0)
            val last = lastContact
            if (last != null && (event.actionMasked == MotionEvent.ACTION_MOVE || last.pos != point.pos)) {
                val end = if (event.getPressure(0) <= 0f) {
                    point.copy(pressure = last.pressure)
                } else point
                extendStroke(end)
            }
        }

        when (event.actionMasked) {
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
                when {
                    handTool -> {
                        mode = Mode.HAND
                        handStart = Vec2(vx, vy)
                        handOrigin = viewport
                    }
                    !onPaper(cPos) || (layerLocked && !eyedropperActive) -> {
                        // A gesture may begin on the background or over locked ink.
                        lockedTap = layerLocked && onPaper(cPos)
                        mode = Mode.IDLE
                        lastContact = null
                    }
                    workspace != null && toolType == MotionEvent.TOOL_TYPE_FINGER -> {
                        // Do not allocate a blank cel, fill or sample while a second finger lands.
                        pendingDown = sample(0)
                        mode = Mode.PENDING
                    }
                    else -> startContact(sample(0), toolType)
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                pendingDown = null
                multiContact = true
                lockedTap = false
                telemetry.recordTouchPointerDown()
                val idx = event.actionIndex
                multiFingerTap.onPointerDown(
                    event.getPointerId(idx),
                    event.getX(idx),
                    event.getY(idx),
                    event.pointerCount,
                    event.eventTime,
                )
                if (mode == Mode.DRAW) {
                    // Abandon wet single-finger tap/stroke cleanly when a second finger arrives for nav/tap.
                    renderer.post(CanvasRenderer.EngineEvent.Run { e -> e.cancelStroke() })
                    physicalEraserStroke = false
                    activeStrokeCfg = null
                }
                if (event.pointerCount >= 2) beginNavigation(event)
                requestRender()
            }

            MotionEvent.ACTION_MOVE -> {
                if (mode == Mode.DRAW) {
                    val vx = event.getX(0); val vy = event.getY(0)
                    val cPos = toCanvas(vx, vy)
                    telemetry.recordTouchMove(vx, vy, cPos.x, cPos.y)
                    requestRender()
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
                if (lockedTap && !multiFingerTap.movedBeyondTap) onLockedTap?.invoke()
                if (mode == Mode.DRAW) {
                    renderer.post(
                        CanvasRenderer.EngineEvent.End { committed ->
                            if (committed) post { onArtworkChanged?.invoke() }
                        },
                    )
                } else {
                    when (multiFingerTap.onAllPointersUp(event.eventTime)) {
                        MultiFingerTapDetector.TapAction.UNDO -> undo()
                        MultiFingerTapDetector.TapAction.REDO -> redo()
                        MultiFingerTapDetector.TapAction.NONE -> Unit
                    }
                }
                multiFingerTap.reset()
                navigationOrigin = null
                pendingDown = null
                lockedTap = false
                multiContact = false
                lastContact = null
                parent?.requestDisallowInterceptTouchEvent(false)
                physicalEraserStroke = false
                activeStrokeCfg = null
                mode = Mode.IDLE
                navIdA = -1; navIdB = -1
                requestRender()
            }

            MotionEvent.ACTION_CANCEL -> {
                if (mode == Mode.HAND || multiContact) {
                    navigationOrigin?.let { viewport = it }
                    userModifiedViewport = originallyModified
                }
                telemetry.recordTouchCancel()
                if (mode == Mode.DRAW) {
                    renderer.post(CanvasRenderer.EngineEvent.Run { e -> e.cancelStroke() })
                }
                multiFingerTap.reset()
                navigationOrigin = null
                pendingDown = null
                lockedTap = false
                multiContact = false
                lastContact = null
                parent?.requestDisallowInterceptTouchEvent(false)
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

    private fun startContact(first: InputSample, toolType: Int) {
        val point = viewport.canvasToView(first.pos)
        when {
            eyedropperActive -> sampleColorAtView(point.x, point.y)
            fillActive -> floodFillAtView(point.x, point.y, strokeConfig())
            else -> {
                val cfg = strokeConfig()
                activeStrokeCfg = cfg
                mode = Mode.DRAW
                physicalEraserStroke = isPhysicalEraserTool(toolType)
                lastContact = first
                renderer.post(CanvasRenderer.EngineEvent.Begin(cfg.targetSurfaceId,
                    brushForStylusTool(cfg.brush, toolType), cfg.color, first))
                requestRender()
            }
        }
    }

    private fun extendStroke(point: InputSample) {
        val last = lastContact ?: return
        val circle = circlePaper
        if (circle != null && !circle.contains(point.pos)) {
            val edge = circle.exit(last.pos, point.pos)
            if (edge != last.pos) renderer.post(CanvasRenderer.EngineEvent.Extend(point.copy(pos = edge)))
            // Ignore re-entry until a new down. Keep the stroke wet so CANCEL or a second
            // pointer still discards it, and UP commits exactly one undoable edit.
            lastContact = null
        } else {
            renderer.post(CanvasRenderer.EngineEvent.Extend(point))
            lastContact = point
        }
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

        // Coincident contacts would otherwise divide by zero during scale clamping.
        if (curA.distanceTo(curB) < 1f) return
        var next = viewport.applyGesture(prevA, prevB, curA, curB)
        val fit = fittedViewport().scale
        next = next.withScaleClamped(minOf(minScale, fit / 4f), maxOf(maxScale, fit * 8f), curMidX, curMidY)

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
            // Obsolete waiters must exit even when the old driver never returns.
            try {
                while (!renderOwner.tryLock(100, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    if (synchronized(lock) { stopped }) return
                }
            } catch (_: InterruptedException) {
                return
            }
            try {
                if (synchronized(lock) { stopped }) return
                renderSurface()
            } finally {
                renderOwner.unlock()
            }
        }

        private fun renderSurface() {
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
                    beforeEglCleanupForTest?.let { runCatching(it) }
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
