package com.inkframe.engine.gl

import android.content.Context
import android.opengl.GLES30
import com.inkframe.core.model.Project
import java.io.InputStream
import com.inkframe.core.common.DirtyRegion
import com.inkframe.core.common.FloodFill
import com.inkframe.core.common.IntRect
import com.inkframe.core.common.UndoStack
import com.inkframe.core.model.Brush
import com.inkframe.core.model.BrushKind
import com.inkframe.core.model.ColorSampler
import com.inkframe.core.model.ProjectPackage
import com.inkframe.core.model.RgbaColor
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

/**
 * High-level GPU paint engine. Owns per-cel [GlSurface]s, the [BrushRenderer] and the
 * [Compositor]. All methods must be invoked on the GL thread (the renderer guarantees
 * this by routing UI events through a thread-safe queue).
 *
 * ## Stroke-buffer compositing
 * A stroke is never stamped directly onto its cel. Instead, dabs accumulate in a
 * reusable [strokeScratch] surface, and a [strokePreview] surface (cel + scratch) is
 * shown while the stroke is wet. Only when the stroke ends is the scratch composited
 * onto the real cel — exactly once, at the brush opacity. This removes the dab-overlap
 * darkening that direct stamping produces.
 */
class PaintEngine(
    private val context: Context,
    initialCanvasWidth: Int,
    initialCanvasHeight: Int,
    val telemetry: DrawingTelemetry = DrawingTelemetry(),
) {
    private val canvasSize = EngineCanvasSize(initialCanvasWidth, initialCanvasHeight)

    /**
     * Canvas pixel size this engine's surfaces are allocated at. Starts at the size of the
     * document that was open when the engine was created, and follows a loaded document's
     * canvas through [loadArchive] so drawing, save, and export always agree with it.
     */
    val canvasWidth: Int get() = canvasSize.width
    val canvasHeight: Int get() = canvasSize.height

    private var surfaces = ConcurrentHashMap<Long, GlSurface>()

    private val brushRenderer by lazy { BrushRenderer(context) }
    private var compositor: Compositor? = null

    /** Returns the compositor for the current canvas size, recreating it after a resize. */
    private fun compositor(): Compositor =
        compositor ?: Compositor(context, canvasWidth, canvasHeight).also { compositor = it }

    // Reusable scratch + preview surfaces, allocated on first stroke.
    private var transformPass: CelTransformPass? = null
    private var strokeScratch: GlSurface? = null
    private var strokePreview: GlSurface? = null

    // Active stroke state.
    private var activeStroke: StrokeProcessor? = null
    private var strokeCel: GlSurface? = null
    private var strokeCelId: Long = -1L
    private var strokeBrush: Brush? = null
    private var strokeColor: RgbaColor = RgbaColor.BLACK
    private var strokeOpacity: Float = 1f
    private var strokePointCount: Int = 0
    private val dirty = DirtyRegion()
    private val strokeDabs = ArrayList<Dab>()

    /** Undo/redo history for committed strokes (and future structural edits). */
    val undoStack = UndoStack()

    /** Notified after any change to the document so the host can request a redraw. */
    var onHistoryChanged: (() -> Unit)? = null

    /**
     * Returns the surface for [id], lazily creating a transparent one on first use.
     * Surface ids are minted by the document layer; the GPU surface is created here on
     * the GL thread the first time it is drawn or composited. Must run on the GL thread.
     */
    fun getOrCreateSurface(id: Long): GlSurface =
        surfaces.getOrPut(id) { GlSurface(canvasWidth, canvasHeight).apply { clear(0f, 0f, 0f, 0f) } }

    fun surface(id: Long): GlSurface? = surfaces[id]

    fun releaseSurface(id: Long) {
        surfaces.remove(id)?.release()
    }

    /**
     * Copies the pixels of surface [srcId] into a freshly-created surface [dstId] so the
     * two can be edited independently. Backs the timeline duplicate/paste operations,
     * which need their own pixels rather than a shared handle. No-op if [srcId] is
     * missing. GL thread only.
     */
    fun cloneSurface(srcId: Long, dstId: Long) {
        val src = surfaces[srcId] ?: return
        val dst = getOrCreateSurface(dstId)
        dst.clear(0f, 0f, 0f, 0f)
        brushRenderer.blit(dst, src)
    }

    private fun scratch(): GlSurface =
        strokeScratch ?: GlSurface(canvasWidth, canvasHeight).also { strokeScratch = it }

    private fun preview(): GlSurface =
        strokePreview ?: GlSurface(canvasWidth, canvasHeight).also { strokePreview = it }

    // ---- Stroke lifecycle ---------------------------------------------------

    fun beginStroke(surfaceId: Long, brush: Brush, color: RgbaColor, first: InputSample) {
        val cel = getOrCreateSurface(surfaceId)
        activeStroke = StrokeProcessor(brush)
        strokeCel = cel
        strokeCelId = surfaceId
        strokeBrush = brush
        strokeColor = color
        strokeOpacity = brush.opacity
        strokePointCount = 1
        dirty.reset()
        strokeDabs.clear()

        telemetry.recordStrokeBegin(surfaceId, "${brush.name} ${brush.sizePx.toInt()}px", color.toArgb())
        scratch().clear(0f, 0f, 0f, 0f)   // fresh wet layer
        addDabs(activeStroke!!.add(first))
    }

    fun extendStroke(sample: InputSample) {
        val proc = activeStroke ?: return
        strokePointCount += 1
        addDabs(proc.add(sample))
    }

    fun endStroke(): Boolean {
        val proc = activeStroke ?: return false
        var didCommit = false
        var dirtyLabel = "none"
        var nonZeroPx = 0
        val cel = strokeCel
        val brush = strokeBrush
        val celId = strokeCelId
        val points = strokePointCount
        if (cel != null && brush != null) {
            addDabs(proc.finish())

            // Convert the accumulated dirty bounds (top-left origin) to a clamped rect,
            // then to GL's bottom-left origin for pixel read/write.
            val topRect = dirty.toIntRect(canvasWidth, canvasHeight, padding = 2)
            if (topRect != null) {
                dirtyLabel = "${topRect.x},${topRect.y} ${topRect.w}x${topRect.h}"
                val glRect = topToGlRect(topRect)
                val before = cel.readPixels(glRect.x, glRect.y, glRect.w, glRect.h)

                // Keep the GPU preview path, then replace the committed dirty rectangle with
                // deterministic CPU-rasterized pixels. This prevents device-specific FBO/blend
                // failures from accepting input without leaving artwork.
                brushRenderer.compositeScratchToCel(
                    target = cel,
                    scratch = scratch(),
                    opacity = strokeOpacity,
                    erase = brush.kind == BrushKind.ERASER,
                )
                val committed = CpuStrokeRasterizer.commit(
                    baseBottomUpRgba = before,
                    topRect = topRect,
                    brush = brush,
                    color = strokeColor,
                    opacity = strokeOpacity,
                    erase = brush.kind == BrushKind.ERASER,
                    dabs = strokeDabs,
                )
                cel.writePixels(glRect.x, glRect.y, glRect.w, glRect.h, committed)

                val after = cel.readPixels(glRect.x, glRect.y, glRect.w, glRect.h)
                nonZeroPx = DrawingTelemetry.countNonZeroAlphaPixels(after)
                val snapshot = StrokeSnapshot(celId, glRect, before, after)
                // The stroke is already on the cel, so register without re-applying.
                undoStack.pushAlreadyApplied(
                    StrokeCommand(snapshot, restore = ::restorePixels),
                )
                onHistoryChanged?.invoke()
                didCommit = true
            }
        }
        val dabs = strokeDabs.size
        telemetry.recordStrokeCommit(
            committed = didCommit,
            points = points,
            dabs = dabs,
            dirtyRect = dirtyLabel,
            nonZeroPixels = nonZeroPx,
            canUndoNow = undoStack.canUndo,
            canRedoNow = undoStack.canRedo,
            undoSize = undoStack.undoCount,
            redoSize = undoStack.redoCount,
        )
        activeStroke = null
        strokeCel = null
        strokeCelId = -1L
        strokeBrush = null
        strokePointCount = 0
        strokeDabs.clear()
        return didCommit
    }

    /** Discards an in-progress wet stroke without committing pixels (e.g. when a 2nd finger lands for pinch-zoom or 2-finger undo). */
    fun cancelStroke() {
        if (activeStroke != null) {
            telemetry.recordStrokeCancel(strokePointCount, strokeDabs.size)
        }
        activeStroke = null
        strokeCel = null
        strokeCelId = -1L
        strokeBrush = null
        strokePointCount = 0
        strokeDabs.clear()
        dirty.reset()
        strokeScratch?.clear(0f, 0f, 0f, 0f)
    }

    /**
     * Flood-fills the connected region at canvas pixel ([x], [y]) on the cel
     * [surfaceId] with [color], matching the seed colour within [tolerance] (0..255 per
     * channel). The fill runs on the cel's OWN pixels (not the composite), reads them
     * back, fills via the pure [FloodFill], writes only the changed rows back, and
     * registers an undoable command. GL thread only. Returns true if anything changed.
     */
    fun floodFill(surfaceId: Long, x: Int, y: Int, color: RgbaColor, tolerance: Int = 24): Boolean {
        if (x < 0 || y < 0 || x >= canvasWidth || y >= canvasHeight) return false
        val cel = getOrCreateSurface(surfaceId)

        // Read the whole cel as top-down ARGB (fill needs global connectivity).
        val buffer = cel.readPixels(0, 0, canvasWidth, canvasHeight)
        val argb = IntArray(canvasWidth * canvasHeight)
        PixelConvert.rgbaBottomUpToArgbTopDown(buffer, canvasWidth, canvasHeight, argb)

        val result = FloodFill.fill(argb, canvasWidth, canvasHeight, x, y, color.toArgb(), tolerance)
        val rect = result.dirtyRect() ?: return false

        // Snapshot BEFORE within the dirty rect (GL coords) for undo.
        val glRect = topToGlRect(rect)
        val before = cel.readPixels(glRect.x, glRect.y, glRect.w, glRect.h)

        // Upload only the changed rectangle back to the cel.
        uploadArgbRegion(cel, argb, rect)

        val after = cel.readPixels(glRect.x, glRect.y, glRect.w, glRect.h)
        undoStack.pushAlreadyApplied(
            StrokeCommand(StrokeSnapshot(surfaceId, glRect, before, after), restore = ::restorePixels, label = "Fill"),
        )
        onHistoryChanged?.invoke()
        return true
    }

    /** Uploads the [rect] sub-region of a top-down ARGB array into [cel] (RGBA, bottom-up). */
    private fun uploadArgbRegion(cel: GlSurface, argb: IntArray, rect: IntRect) {
        val region = IntArray(rect.w * rect.h)
        for (row in 0 until rect.h) {
            val srcBase = (rect.y + row) * canvasWidth + rect.x
            System.arraycopy(argb, srcBase, region, row * rect.w, rect.w)
        }
        val buffer = PixelConvert.argbTopDownToRgbaBottomUp(region, rect.w, rect.h)
        // Place at GL bottom-left origin matching topToGlRect.
        cel.writePixels(rect.x, canvasHeight - rect.bottom, rect.w, rect.h, buffer)
    }

    /** Restores a snapshot block to a cel surface (used by undo/redo). GL thread only. */
    private fun restorePixels(surfaceId: Long, rect: IntRect, pixels: ByteBuffer) {        val surf = surfaces[surfaceId] ?: return
        surf.writePixels(rect.x, rect.y, rect.w, rect.h, pixels)
        onHistoryChanged?.invoke()
    }

    /** Converts a top-left-origin rect into GL's bottom-left-origin pixel space. */
    private fun topToGlRect(r: IntRect): IntRect =
        IntRect(r.x, canvasHeight - r.bottom, r.w, r.h)

    private fun addDabs(dabs: List<Dab>) {
        if (dabs.isEmpty()) return
        val brush = strokeBrush ?: return
        strokeDabs.addAll(dabs)
        for (d in dabs) dirty.addCircle(d.center.x, d.center.y, d.size)
        brushRenderer.stampToScratch(scratch(), brush, strokeColor, dabs, buildUp = brush.buildUp)
    }

    // ---- Undo / redo --------------------------------------------------------

    fun undo(): Boolean {
        val ok = undoStack.undo()
        if (ok) {
            telemetry.recordUndoState(undoStack.canUndo, undoStack.canRedo, undoStack.undoCount, undoStack.redoCount)
            onHistoryChanged?.invoke()
        }
        return ok
    }

    fun redo(): Boolean {
        val ok = undoStack.redo()
        if (ok) {
            telemetry.recordUndoState(undoStack.canUndo, undoStack.canRedo, undoStack.undoCount, undoStack.redoCount)
            onHistoryChanged?.invoke()
        }
        return ok
    }

    val canUndo: Boolean get() = undoStack.canUndo
    val canRedo: Boolean get() = undoStack.canRedo

    // ---- Persistence --------------------------------------------------------

    /** Live pixels for persistence. Archive loads have an isolated decoder and surface map. */
    fun celImageIO(): ProjectPackage.CelImageIO = GlCelImageIO(
        width = { canvasWidth },
        height = { canvasHeight },
        surfaceFor = { id -> surfaces[id] },
        ensureSurface = { id -> getOrCreateSurface(id) },
    )

    internal var archiveUploadX: (Long) -> Int = { 0 }

    private inner class Incoming(val project: Project) : AutoCloseable {
        val width = project.canvas.widthPx
        val height = project.canvas.heightPx
        val images = ConcurrentHashMap<Long, GlSurface>()
        val snapshots = SurfaceBackupStore()
        val normalized = mutableListOf<Long>()
        var prepared: Compositor? = null

        fun prepare(): GlCelImageIO {
            // StudioState requires a usable scene and layer during UI publication.
            require(!project.activeScene?.layers.isNullOrEmpty()) { "Missing active scene or layers" }
            val limit = IntArray(2)
            GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, limit, 0)
            val textureLimit = limit[0]
            GLES30.glGetIntegerv(GLES30.GL_MAX_VIEWPORT_DIMS, limit, 0)
            check(width in 1..minOf(textureLimit, limit[0]) && height in 1..minOf(textureLimit, limit[1])) {
                "Canvas ${width}x$height exceeds device limits"
            }
            val bytes = width.toLong() * height * 4
            val available = Runtime.getRuntime().run { maxMemory() - totalMemory() + freeMemory() }
            // Two compositor textures and two transient conversion buffers, plus a
            // CPU snapshot and a texture per referenced cel. Old heap data is still live.
            val count = ProjectPackage.referencedSurfaceIds(project).size.toLong()
            check(4 + 2 * count <= available / bytes) { "Insufficient memory to stage canvas" }
            if (width != canvasWidth || height != canvasHeight || compositor == null) {
                prepared = Compositor(context, width, height)
            }
            check(GLES30.glGetError() == GLES30.GL_NO_ERROR) { "GL preparation failed" }
            return GlCelImageIO({ width }, { height }, { images[it] }, snapshots, { normalized.add(it) }) { id ->
                GlSurface(width, height).also { images[id] = it }
            }.also { it.uploadX = archiveUploadX }
        }

        override fun close() {
            images.values.forEach { it.release() }
            prepared?.release()
        }
    }

    data class Loaded(val project: Project, val normalized: List<Long>)

    /** An isolated candidate. Commit or discard on its original GL context only. */
    class StagedArchive internal constructor(
        val loaded: Loaded,
        private val promote: (SurfaceBackupStore) -> Unit,
        private val discard: () -> Unit,
    ) {
        private var resolved = false

        fun commit(backup: SurfaceBackupStore) {
            check(!resolved)
            resolved = true
            promote(backup)
        }

        fun abort(contextStillCurrent: Boolean) {
            check(!resolved)
            resolved = true
            if (contextStillCurrent) discard()
            // After context loss these GPU names are invalid and may be reused.
        }
    }

    /** GL thread. No live surface, history, backup or viewport changes during decoding. */
    fun stageArchive(input: InputStream): StagedArchive {
        val next = readStage(input, { Incoming(it) }, { it.prepare() })
        val result = try {
            // Gallery saves use the project ID as their filename. A migrated document
            // must not overwrite its full-sized original on the next gallery save.
            val project = if (next.normalized.isEmpty()) next.project else
                next.project.copy(id = java.util.UUID.randomUUID().toString())
            Loaded(project, next.normalized)
        } catch (failure: Throwable) {
            next.close()
            throw failure
        }
        return StagedArchive(result, { backup -> installArchive(next, backup) }, next::close)
    }

    fun loadArchive(input: InputStream, backup: SurfaceBackupStore): Loaded =
        stageArchive(input).also { it.commit(backup) }.loaded

    private fun installArchive(next: Incoming, backup: SurfaceBackupStore) {
        val previous = surfaces
        val oldCompositor = compositor
        surfaces = next.images
        compositor = next.prepared ?: oldCompositor
        backup.replaceWith(next.snapshots)
        canvasSize.adopt(next.width, next.height)
        activeStroke = null
        strokeCel = null
        strokeCelId = -1L
        strokeBrush = null
        strokeDabs.clear()
        dirty.reset()
        undoStack.clear()
        // The swap has committed. Cleanup failures must not report a rollback.
        previous.values.forEach { runCatching { it.release() } }
        strokeScratch?.let { runCatching { it.release() } }
        strokeScratch = null
        strokePreview?.let { runCatching { it.release() } }
        strokePreview = null
        if (next.prepared != null) oldCompositor?.let { runCatching { it.release() } }
    }

    /** True while a stroke is in progress (used to decide whether to build a preview). */
    val isStroking: Boolean get() = activeStroke != null

    // ---- Compositing --------------------------------------------------------

    /**
     * UI-thread-friendly description of one layer to composite: only surface ids and
     * blend params (no GL handles). Resolved to real surfaces on the GL thread.
     */
    data class LayerDrawSpec(
        val surfaceId: Long,
        val opacity: Float,
        val blendOrdinal: Int,
        /** Onion-skin tint RGB (0..1 each); ignored when [tintStrength] is 0. */
        val tintR: Float = 0f,
        val tintG: Float = 0f,
        val tintB: Float = 0f,
        /** 0 = normal layer, >0 = onion-skin ghost tinted toward (tintR,tintG,tintB). */
        val tintStrength: Float = 0f,
    )

    /** One readback at selection time. Never touch the live surface while dragging. */
    fun inkBounds(surfaceId: Long, region: IntRect = IntRect(0, 0, canvasWidth, canvasHeight)): IntRect? {
        require(region.x >= 0 && region.y >= 0 && region.w > 0 && region.h > 0 &&
            region.right <= canvasWidth && region.bottom <= canvasHeight)
        val cel = surfaces[surfaceId] ?: return null
        var left = region.right
        var top = region.bottom
        var right = -1
        var bottom = -1
        // Cap temporary readbacks on large documents.
        val rows = (1024 * 1024 / region.w).coerceAtLeast(1)
        for (y in region.y until region.bottom step rows) {
            val height = minOf(rows, region.bottom - y)
            val bytes = cel.readPixels(region.x, canvasHeight - y - height, region.w, height)
            checkGlError("read selection")
            for (row in 0 until height) {
                val start = (height - row - 1) * region.w * 4 + 3
                var first = 0
                while (first < region.w && bytes.get(start + first * 4).toInt() == 0) first++
                if (first == region.w) continue
                var last = region.w - 1
                while (last > first && bytes.get(start + last * 4).toInt() == 0) last--
                left = minOf(left, region.x + first)
                right = maxOf(right, region.x + last)
                top = minOf(top, y + row)
                bottom = y + row
            }
        }
        return if (right < left) null else IntRect(left, top, right - left + 1, bottom - top + 1)
    }

    internal fun transformed(move: CelPlacement): GlSurface {
        check(activeStroke == null)
        require(move.source.x >= 0 && move.source.y >= 0 &&
            move.source.right <= canvasWidth && move.source.bottom <= canvasHeight)
        val source = checkNotNull(surfaces[move.surfaceId])
        val pass = transformPass ?: CelTransformPass().also { transformPass = it }
        return preview().also { pass.draw(source, it, move) }
    }

    /** Prepare the undo record before the atomic reference swap. GL thread only. */
    fun applyPlacement(move: CelPlacement): Boolean {
        if (!move.changed) return false
        val id = move.surfaceId
        val source = checkNotNull(surfaces[id])
        require(!move.clips(canvasWidth, canvasHeight)) { "Keep the selection inside the canvas" }
        val rect = topToGlRect(move.dirtyRect(canvasWidth, canvasHeight))
        val available = Runtime.getRuntime().run { maxMemory() - totalMemory() + freeMemory() }
        check(rect.area.toLong() * 8 < available) { "Insufficient memory for undo" }
        val output = transformed(move)
        val before = source.readPixels(rect.x, rect.y, rect.w, rect.h)
        val after = output.readPixels(rect.x, rect.y, rect.w, rect.h)
        checkGlError("capture move history")
        if (before == after) return false
        val snapshot = StrokeSnapshot(id, rect, before, after)
        undoStack.pushAlreadyApplied(StrokeCommand(snapshot, restore = ::restorePixels, label = "Move artwork"))
        surfaces[id] = output
        strokePreview = source
        runCatching { onHistoryChanged?.invoke() }
        return true
    }

    /**
     * Flattens the given spec list (resolving/creating surfaces) and presents it under
     * the viewport transform described by [invCoeffs] (packed inverse view→canvas affine
     * from `ViewportTransform.inverseCoeffs()`).
     */
    fun composeAndPresent(
        specs: List<LayerDrawSpec>,
        screenW: Int,
        screenH: Int,
        showChecker: Boolean,
        backgroundColor: RgbaColor,
        invCoeffs: FloatArray,
        isCircular: Boolean = false,
        placement: CelPlacement? = null,
        onPreviewError: (Throwable) -> Unit = {},
    ) {
        // If a stroke is wet, build a preview (cel + scratch) and substitute it for the
        // cel being drawn so the artist sees the in-progress stroke without modifying
        // the real cel yet.
        var previewSurface: GlSurface? = null
        val cel = strokeCel
        val brush = strokeBrush
        if (cel != null && brush != null) {
            val pv = preview()
            brushRenderer.blit(pv, cel)                       // preview := cel
            brushRenderer.compositeScratchToCel(              // preview += wet stroke
                target = pv, scratch = scratch(),
                opacity = strokeOpacity, erase = brush.kind == BrushKind.ERASER,
            )
            previewSurface = pv
        }

        val moving = if (placement != null && placement.changed && previewSurface == null) {
            runCatching { transformed(placement) }.onFailure(onPreviewError).getOrNull()
        } else null
        val draws = specs.map { spec ->
            val surf = if (moving != null && spec.surfaceId == placement?.surfaceId) {
                moving
            } else if (spec.surfaceId == strokeCelId && previewSurface != null) {
                previewSurface
            } else {
                getOrCreateSurface(spec.surfaceId)
            }
            Compositor.LayerDraw(
                surf, spec.opacity, spec.blendOrdinal,
                spec.tintR, spec.tintG, spec.tintB, spec.tintStrength,
            )
        }
        val c = compositor()
        val flat = c.flatten(draws)
        c.present(flat, screenW, screenH, showChecker, backgroundColor, invCoeffs, isCircular)
    }

    /**
     * Flattens [specs] off-screen (no viewport transform, no checkerboard) and reads the
     * result back as a top-down ARGB int array — the pixel source for exporting a single
     * timeline frame to PNG / GIF / video. GL thread only.
     */
    fun renderFrameToArgb(specs: List<LayerDrawSpec>): IntArray {
        val draws = specs.map { spec ->
            Compositor.LayerDraw(
                getOrCreateSurface(spec.surfaceId), spec.opacity, spec.blendOrdinal,
                spec.tintR, spec.tintG, spec.tintB, spec.tintStrength,
            )
        }
        val flat = compositor().flatten(draws)
        val buffer = flat.readPixels(0, 0, canvasWidth, canvasHeight)
        val out = IntArray(canvasWidth * canvasHeight)
        PixelConvert.rgbaBottomUpToArgbTopDown(buffer, canvasWidth, canvasHeight, out)
        return out
    }

    /**
     * Eyedropper: flattens [specs] and samples the composited colour at canvas pixel
     * ([x], [y]), averaging an odd `2*radius+1` neighbourhood for a steady reading.
     * Returns `null` if the point is off-canvas or only transparent pixels were found.
     * GL thread only.
     *
     * Only the small region around the point is read back (not the whole canvas), so this
     * is cheap even on large documents.
     */
    fun sampleColorAt(
        specs: List<LayerDrawSpec>,
        x: Int,
        y: Int,
        radius: Int = 2,
    ): RgbaColor? {
        if (x < 0 || y < 0 || x >= canvasWidth || y >= canvasHeight) return null
        val draws = specs.map { spec ->
            Compositor.LayerDraw(
                getOrCreateSurface(spec.surfaceId), spec.opacity, spec.blendOrdinal,
                spec.tintR, spec.tintG, spec.tintB, spec.tintStrength,
            )
        }
        val flat = compositor().flatten(draws)

        // Read a clamped region around the point. GL is bottom-up, so flip y.
        val r = radius.coerceIn(0, 16)
        val x0 = (x - r).coerceIn(0, canvasWidth - 1)
        val y0 = (y - r).coerceIn(0, canvasHeight - 1)
        val x1 = (x + r).coerceIn(0, canvasWidth - 1)
        val y1 = (y + r).coerceIn(0, canvasHeight - 1)
        val rw = x1 - x0 + 1
        val rh = y1 - y0 + 1
        val glY = canvasHeight - (y1 + 1) // bottom-left origin of the region
        val buffer = flat.readPixels(x0, glY, rw, rh)
        val region = IntArray(rw * rh)
        PixelConvert.rgbaBottomUpToArgbTopDown(buffer, rw, rh, region)

        // Sample at the point's position within the region.
        return ColorSampler.sampleAverage(region, rw, rh, x - x0, y - y0, radius = r)
    }

    // ---- GL context-loss recovery ------------------------------------------

    /**
     * Reads every live surface's pixels into [store] (top-down ARGB). Call before the GL
     * context may be lost (e.g. on pause) so artwork can be restored if it is destroyed.
     * GL thread only. Returns the number of surfaces backed up.
     */
    fun backupSurfaces(store: SurfaceBackupStore): Int {
        var count = 0
        for ((id, surf) in surfaces) {
            val buffer = surf.readPixels(0, 0, canvasWidth, canvasHeight)
            val argb = IntArray(canvasWidth * canvasHeight)
            PixelConvert.rgbaBottomUpToArgbTopDown(buffer, canvasWidth, canvasHeight, argb)
            store.put(id, canvasWidth, canvasHeight, argb)
            count++
        }
        return count
    }

    /**
     * Re-uploads all snapshots from [store] into freshly-created GL surfaces. Called on a
     * brand-new engine after the EGL context is recreated, restoring artwork that the
     * destroyed context lost. Snapshots whose dimensions differ from this canvas are
     * uploaded into the overlapping top-left region. GL thread only. Returns the count.
     */
    fun restoreSurfaces(store: SurfaceBackupStore): Int {
        var count = 0
        for (id in store.surfaceIds) {
            val snap = store.get(id) ?: continue
            val surf = getOrCreateSurface(id)
            surf.clear(0f, 0f, 0f, 0f)
            val w = snap.width.coerceAtMost(canvasWidth)
            val h = snap.height.coerceAtMost(canvasHeight)
            if (w <= 0 || h <= 0) continue
            // If the snapshot matches the canvas, upload directly; otherwise crop rows.
            val argb = if (snap.width == canvasWidth && snap.height == canvasHeight) {
                snap.argb
            } else {
                IntArray(w * h).also { cropped ->
                    for (y in 0 until h) System.arraycopy(snap.argb, y * snap.width, cropped, y * w, w)
                }
            }
            val buffer = PixelConvert.argbTopDownToRgbaBottomUp(argb, w, h)
            // Bottom-up upload: place at GL y-origin so the (cropped) image sits top-left.
            surf.writePixels(0, canvasHeight - h, w, h, buffer)
            count++
        }
        return count
    }

    /** True if no GL surfaces exist yet (e.g. a freshly recreated engine). */
    val hasNoSurfaces: Boolean get() = surfaces.isEmpty()

    fun release() {
        transformPass?.release(); transformPass = null
        surfaces.values.forEach { it.release() }
        surfaces.clear()
        strokeScratch?.release(); strokeScratch = null
        strokePreview?.release(); strokePreview = null
        brushRenderer.release()
        compositor?.release(); compositor = null
    }
}
