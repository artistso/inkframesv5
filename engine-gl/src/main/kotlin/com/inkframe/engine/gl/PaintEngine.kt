package com.inkframe.engine.gl

import com.inkframe.core.model.MotionUv

import android.content.Context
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
 *
 * ## Skipping work that did not change
 * Every [GlSurface] carries a content stamp. Presentation reuses the last flattened result
 * when no stamp changed, saves reuse the PNG of unchanged cels, and context backups skip
 * them, so idle layers and frames cost almost nothing.
 */
class PaintEngine(
    private val context: Context,
    canvasWidth: Int,
    canvasHeight: Int,
    val telemetry: DrawingTelemetry = DrawingTelemetry(),
) {
    var canvasWidth: Int = canvasWidth.coerceAtLeast(1)
        private set
    var canvasHeight: Int = canvasHeight.coerceAtLeast(1)
        private set

    @Volatile var documentGeneration: Long = 0L
        private set

    private val surfaces = ConcurrentHashMap<Long, GlSurface>()

    private val brushRenderer by lazy { BrushRenderer(context) }
    private val compositor by lazy { Compositor(context, this.canvasWidth, this.canvasHeight) }

    // Reusable scratch + preview surfaces, allocated on first stroke.
    private var strokeScratch: GlSurface? = null
    private var strokePreview: GlSurface? = null

    init {
        telemetry.recordEngineCanvas(this.canvasWidth, this.canvasHeight)
    }

    // Active stroke state.
    private var activeStroke: StrokeProcessor? = null
    private var strokeCel: GlSurface? = null
    private var strokeCelId: Long = -1L
    private var strokeBrush: Brush? = null
    private var strokeColor: RgbaColor = RgbaColor.BLACK
    private var strokeOpacity: Float = 1f
    private var strokePointCount: Int = 0
    private val dirty = DirtyRegion()
    private val incrementalPreviewDirty = DirtyRegion()
    private val strokeDabs = ArrayList<Dab>()
    private val batchDabs = ArrayList<Dab>(64)
    private val encodedCels = EncodedCelCache()
    private val frameDraws = ArrayList<Compositor.LayerDraw>(16)
    private var strokeDirtyVersion: Int = 0
    private var previewDirtyVersion: Int = -1
    private var previewSeededCelId: Long = -1L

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

    /**
     * Compiles the brush shaders and allocates the wet-stroke targets now, so the first
     * stroke of a session does not pay for them while the pen is already moving.
     */
    fun prewarm() {
        brushRenderer
        scratch()
        preview()
    }

    fun releaseSurface(id: Long) {
        encodedCels.remove(id)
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

    /**
     * Synthesizes an in-between ("tween") cel into [dstId] from [fromId] and [toId] at
     * blend fraction [t] (`0..1`, default `0.5`) by sliding both drawings along their
     * centroid delta and cross-fading them. If only one source exists, fades it smoothly.
     * GL thread only.
     */
    fun synthesizeTweenSurface(fromId: Long?, toId: Long?, dstId: Long, t: Float = 0.5f) {
        val srcA = fromId?.let { surfaces[it] }
        val srcB = toId?.let { surfaces[it] }
        val dst = getOrCreateSurface(dstId)
        dst.clear(0f, 0f, 0f, 0f)
        if (srcA == null && srcB == null) return
        val empty by lazy {
            java.nio.ByteBuffer.allocateDirect(canvasWidth * canvasHeight * 4)
                .order(java.nio.ByteOrder.nativeOrder())
        }
        val bufA = srcA?.readPixels(0, 0, canvasWidth, canvasHeight) ?: empty
        val bufB = srcB?.readPixels(0, 0, canvasWidth, canvasHeight) ?: empty
        val blended = CelPixelTransform.tweenSlideAndFadeBottomUpRgba(
            fromBottomUp = bufA,
            toBottomUp = bufB,
            width = canvasWidth,
            height = canvasHeight,
            t = t,
        )
        dst.writePixels(0, 0, canvasWidth, canvasHeight, blended)
    }

    /**
     * Undoable 2D cel transformation (translate, scale, 360-degree rotate, horizontal/vertical flip)
     * applied around the canvas center. Registers a [StrokeCommand] on [undoStack]. GL thread only.
     */
    fun transformSurface(
        surfaceId: Long,
        dxPx: Float = 0f,
        dyPx: Float = 0f,
        scaleX: Float = 1f,
        scaleY: Float = scaleX,
        rotationRad: Float = 0f,
        flipH: Boolean = false,
        flipV: Boolean = false,
    ): Boolean {
        if (surfaceId < 0L) return false
        val cel = surfaces[surfaceId] ?: return false
        val fullGlRect = IntRect(0, 0, canvasWidth, canvasHeight)
        val before = cel.readPixels(0, 0, canvasWidth, canvasHeight)
        val transformed = CelPixelTransform.transformBottomUpRgba(
            srcBottomUp = before,
            width = canvasWidth,
            height = canvasHeight,
            dxPx = dxPx,
            dyPx = dyPx,
            scaleX = scaleX,
            scaleY = scaleY,
            rotationRad = rotationRad,
            flipH = flipH,
            flipV = flipV,
        )
        cel.writePixels(0, 0, canvasWidth, canvasHeight, transformed)
        // Reuse the exact buffer written above instead of stalling the GPU with a second readPixels.
        transformed.rewind()
        pushUndoCommand(
            StrokeCommand(
                StrokeSnapshot(surfaceId, fullGlRect, before, transformed),
                restore = ::restorePixels,
                label = "Transform",
            ),
            isTransform = true,
        )
        onHistoryChanged?.invoke()
        return true
    }

    /**
     * Pushes an already-applied structural or composite [com.inkframe.core.common.Command] onto
     * the unified [undoStack] so structural edits (add/delete/merge/duplicate layer) share
     * one chronological Undo/Redo timeline with pixel strokes. GL thread only.
     */
    fun pushAppliedCommand(command: com.inkframe.core.common.Command) {
        pushUndoCommand(command)
        onHistoryChanged?.invoke()
    }

    /**
     * Joins [companion] to the edit that was just recorded, so one Undo reverts both. Used when
     * a stroke also had to place a new cel on the timeline. GL thread only.
     */
    fun extendLastCommand(companion: com.inkframe.core.common.Command) {
        undoStack.amendLast { CompositeCommand(listOf(it, companion), it.label) }
    }

    /**
     * Composites [upperSurfaceId] onto [lowerSurfaceId] and returns the undoable [StrokeCommand]
     * without pushing it yet (allowing callers to bundle multi-frame merges + UI layer restoration
     * into one [CompositeCommand]). Returns `null` if inputs are invalid or [upperSurfaceId] is absent.
     */
    fun mergeSurfaceCommand(
        lowerSurfaceId: Long,
        upperSurfaceId: Long,
        lowerOpacity: Float = 1f,
        lowerBlendOrdinal: Int = 0,
        upperOpacity: Float = 1f,
        upperBlendOrdinal: Int = 0,
    ): StrokeCommand? {
        if (lowerSurfaceId < 0L || upperSurfaceId < 0L) return null
        val lower = getOrCreateSurface(lowerSurfaceId)
        val upper = surfaces[upperSurfaceId] ?: return null
        val fullGlRect = IntRect(0, 0, canvasWidth, canvasHeight)
        val before = lower.readPixels(0, 0, canvasWidth, canvasHeight)
        val merged = compositor.flatten(
            listOf(
                Compositor.LayerDraw(lower, lowerOpacity, lowerBlendOrdinal),
                Compositor.LayerDraw(upper, upperOpacity, upperBlendOrdinal),
            ),
        )
        val after = merged.readPixels(0, 0, canvasWidth, canvasHeight)
        lower.writePixels(0, 0, canvasWidth, canvasHeight, after)
        return StrokeCommand(
            StrokeSnapshot(lowerSurfaceId, fullGlRect, before, after),
            restore = ::restorePixels,
            label = "Merge Layer",
        )
    }

    /**
     * Composites [upperSurfaceId] onto [lowerSurfaceId] with [upperOpacity] and [blendOrdinal],
     * writing the merged pixels into [lowerSurfaceId] and recording an undo snapshot. GL thread only.
     */
    fun mergeSurfaceOnto(
        lowerSurfaceId: Long,
        upperSurfaceId: Long,
        lowerOpacity: Float = 1f,
        lowerBlendOrdinal: Int = 0,
        upperOpacity: Float = 1f,
        upperBlendOrdinal: Int = 0,
    ) {
        val cmd = mergeSurfaceCommand(
            lowerSurfaceId = lowerSurfaceId,
            upperSurfaceId = upperSurfaceId,
            lowerOpacity = lowerOpacity,
            lowerBlendOrdinal = lowerBlendOrdinal,
            upperOpacity = upperOpacity,
            upperBlendOrdinal = upperBlendOrdinal,
        ) ?: return
        pushUndoCommand(cmd)
        onHistoryChanged?.invoke()
    }

    private fun scratch(): GlSurface {
        val existing = strokeScratch
        if (existing != null && existing.width == canvasWidth && existing.height == canvasHeight) {
            return existing
        }
        existing?.release()
        return GlSurface(canvasWidth, canvasHeight).apply { clear(0f, 0f, 0f, 0f) }.also { strokeScratch = it }
    }

    private fun preview(): GlSurface {
        val existing = strokePreview
        if (existing != null && existing.width == canvasWidth && existing.height == canvasHeight) {
            return existing
        }
        existing?.release()
        return GlSurface(canvasWidth, canvasHeight).apply { clear(0f, 0f, 0f, 0f) }.also {
            strokePreview = it
            previewDirtyVersion = -1
            previewSeededCelId = -1L
        }
    }

    // ---- Stroke lifecycle ---------------------------------------------------

    fun beginStroke(surfaceId: Long, brush: Brush, color: RgbaColor, first: InputSample) {
        if (surfaceId < 0L) return
        // An interrupted stream can begin again without ending. Count that stroke as cancelled
        // so attempted = committed + cancelled + noChange always holds in the report.
        cancelStroke()
        val cel = getOrCreateSurface(surfaceId)
        activeStroke = StrokeProcessor(brush)
        strokeCel = cel
        strokeCelId = surfaceId
        strokeBrush = brush
        strokeColor = color
        strokeOpacity = brush.opacity
        strokePointCount = 1
        dirty.reset()
        incrementalPreviewDirty.reset()
        strokeDabs.clear()
        strokeDirtyVersion = 0
        previewDirtyVersion = -1
        previewSeededCelId = -1L

        telemetry.recordStrokeBegin(surfaceId, "${brush.name} ${brush.sizePx.toInt()}px", color.toArgb())
        scratch().clear(0f, 0f, 0f, 0f)   // fresh wet layer
        addDabs(activeStroke!!.add(first))
    }

    fun extendStroke(sample: InputSample) {
        val proc = activeStroke ?: return
        strokePointCount += 1
        addDabs(proc.add(sample))
    }

    /**
     * Coalesces a batch of historical + current S Pen/touch samples into a single GPU
     * VBO upload and draw call, eliminating per-sample FBO tile-flush overhead at 240–480 Hz.
     */
    fun extendStrokeBatch(samples: List<InputSample>) {
        val proc = activeStroke ?: return
        if (samples.isEmpty()) return
        batchDabs.clear()
        for (i in samples.indices) {
            strokePointCount += 1
            val produced = proc.add(samples[i])
            if (produced.isNotEmpty()) batchDabs.addAll(produced)
        }
        if (batchDabs.isNotEmpty()) addDabs(batchDabs)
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

                // Replace the committed dirty rectangle with deterministic CPU-rasterized pixels
                // directly, eliminating both the redundant full-canvas compositeScratchToCel draw
                // and the redundant post-write glReadPixels stall.
                val committed = CpuStrokeRasterizer.commit(
                    baseBottomUpRgba = before,
                    topRect = topRect,
                    brush = brush,
                    color = strokeColor,
                    opacity = strokeOpacity,
                    erase = brush.kind == BrushKind.ERASER,
                    dabs = strokeDabs,
                )
                before.rewind()
                committed.rewind()
                if (before != committed) {
                    before.rewind()
                    committed.rewind()
                    cel.writePixels(glRect.x, glRect.y, glRect.w, glRect.h, committed)
                    committed.rewind()
                    nonZeroPx = DrawingTelemetry.countNonZeroAlphaPixels(committed)
                    val snapshot = StrokeSnapshot(celId, glRect, before, committed)
                    pushUndoCommand(
                        StrokeCommand(snapshot, restore = ::restorePixels),
                    )
                    onHistoryChanged?.invoke()
                    didCommit = true
                } else {
                    before.rewind()
                    nonZeroPx = DrawingTelemetry.countNonZeroAlphaPixels(before)
                }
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
        recordUndoTelemetry()
        activeStroke = null
        strokeCel = null
        strokeCelId = -1L
        strokeBrush = null
        strokePointCount = 0
        strokeDabs.clear()
        strokeDirtyVersion = 0
        previewDirtyVersion = -1
        previewSeededCelId = -1L
        incrementalPreviewDirty.reset()
        return didCommit
    }

    /** Discards an in-progress wet stroke without committing pixels (e.g. when a 2nd finger lands for pinch-zoom or 2-finger undo). */
    fun cancelStroke() {
        if (activeStroke == null) return
        telemetry.recordStrokeCancel(strokePointCount, strokeDabs.size)
        activeStroke = null
        strokeCel = null
        strokeCelId = -1L
        strokeBrush = null
        strokePointCount = 0
        strokeDabs.clear()
        strokeDirtyVersion = 0
        previewDirtyVersion = -1
        previewSeededCelId = -1L
        dirty.reset()
        incrementalPreviewDirty.reset()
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
        if (surfaceId < 0L) return false
        if (x < 0 || y < 0 || x >= canvasWidth || y >= canvasHeight) return false
        val cel = getOrCreateSurface(surfaceId)

        // Read the whole cel as top-down ARGB (fill needs global connectivity).
        val buffer = cel.readPixels(0, 0, canvasWidth, canvasHeight)
        val argb = IntArray(canvasWidth * canvasHeight)
        PixelConvert.rgbaBottomUpToArgbTopDown(buffer, canvasWidth, canvasHeight, argb)

        val result = FloodFill.fill(argb, canvasWidth, canvasHeight, x, y, color.toArgb(), tolerance)
        val rect = result.dirtyRect() ?: return false

        // Snapshot BEFORE within the dirty rect (GL coords) for undo.
        // The whole cel is already in memory, so cut the block out of it, not from the GPU.
        val glRect = topToGlRect(rect)
        val before = PixelConvert.copyRgbaBlock(buffer, canvasWidth, glRect.x, glRect.y, glRect.w, glRect.h)

        // Upload only the changed rectangle back to the cel and reuse the buffer for Undo.
        val after = uploadArgbRegion(cel, argb, rect)
        after.rewind()
        pushUndoCommand(
            StrokeCommand(StrokeSnapshot(surfaceId, glRect, before, after), restore = ::restorePixels, label = "Fill"),
        )
        onHistoryChanged?.invoke()
        return true
    }

    /**
     * Undoable Lasso Fill: fills the closed polygon formed by [points] (`(x, y)` in top-left
     * canvas pixel space) on [surfaceId] in [color] at [opacity]. Uploads only the modified
     * bounding rectangle and registers an undoable [StrokeCommand]. GL thread only.
     */
    fun lassoFillPolygon(
        surfaceId: Long,
        points: List<Pair<Float, Float>>,
        color: RgbaColor,
        opacity: Float = 1f,
    ): Boolean {
        if (surfaceId < 0L || points.size < 3) return false
        val cel = getOrCreateSurface(surfaceId)
        val buffer = cel.readPixels(0, 0, canvasWidth, canvasHeight)
        val argb = IntArray(canvasWidth * canvasHeight)
        PixelConvert.rgbaBottomUpToArgbTopDown(buffer, canvasWidth, canvasHeight, argb)

        val rect = LayerEffectsAndFills.fillPolygon(argb, canvasWidth, canvasHeight, points, color, opacity)
            ?: return false
        val glRect = topToGlRect(rect)
        val before = PixelConvert.copyRgbaBlock(buffer, canvasWidth, glRect.x, glRect.y, glRect.w, glRect.h)
        val after = uploadArgbRegion(cel, argb, rect)
        after.rewind()
        pushUndoCommand(
            StrokeCommand(StrokeSnapshot(surfaceId, glRect, before, after), restore = ::restorePixels, label = "Lasso Fill"),
        )
        onHistoryChanged?.invoke()
        return true
    }

    /**
     * Undoable full-layer pixel operation (Grid Fill, Paper Fill behind paint, Extract Scanned Lines,
     * Outline, or Flat Steps posterize). GL thread only.
     */
    fun applyLayerPixelOp(
        surfaceId: Long,
        label: String,
        op: (argb: IntArray, width: Int, height: Int) -> Boolean,
    ): Boolean {
        if (surfaceId < 0L) return false
        val cel = getOrCreateSurface(surfaceId)
        val before = cel.readPixels(0, 0, canvasWidth, canvasHeight)
        val argb = IntArray(canvasWidth * canvasHeight)
        PixelConvert.rgbaBottomUpToArgbTopDown(before, canvasWidth, canvasHeight, argb)
        if (!op(argb, canvasWidth, canvasHeight)) return false
        val fullRect = IntRect(0, 0, canvasWidth, canvasHeight)
        val after = uploadArgbRegion(cel, argb, fullRect)
        after.rewind()
        pushUndoCommand(
            StrokeCommand(
                StrokeSnapshot(surfaceId, IntRect(0, 0, canvasWidth, canvasHeight), before, after),
                restore = ::restorePixels,
                label = label,
            ),
        )
        onHistoryChanged?.invoke()
        return true
    }

    /** Uploads the [rect] sub-region of a top-down ARGB array into [cel] (RGBA, bottom-up) and returns the uploaded buffer. */
    private fun uploadArgbRegion(cel: GlSurface, argb: IntArray, rect: IntRect): ByteBuffer {
        val region = IntArray(rect.w * rect.h)
        for (row in 0 until rect.h) {
            val srcBase = (rect.y + row) * canvasWidth + rect.x
            System.arraycopy(argb, srcBase, region, row * rect.w, rect.w)
        }
        val buffer = PixelConvert.argbTopDownToRgbaBottomUp(region, rect.w, rect.h)
        // Place at GL bottom-left origin matching topToGlRect.
        cel.writePixels(rect.x, canvasHeight - rect.bottom, rect.w, rect.h, buffer)
        return buffer
    }

    /** Restores a snapshot block to a cel surface (used by undo/redo). GL thread only. */
    private fun restorePixels(surfaceId: Long, rect: IntRect, pixels: ByteBuffer) {
        val surf = surfaces[surfaceId] ?: return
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
        for (i in dabs.indices) {
            val d = dabs[i]
            dirty.addCircle(d.center.x, d.center.y, d.size)
            incrementalPreviewDirty.addCircle(d.center.x, d.center.y, d.size)
        }
        brushRenderer.stampToScratch(scratch(), brush, strokeColor, dabs, buildUp = brush.buildUp)
        strokeDirtyVersion += 1
    }

    // ---- Undo / redo --------------------------------------------------------

    private fun pushUndoCommand(command: com.inkframe.core.common.Command, isTransform: Boolean = false) {
        undoStack.pushAlreadyApplied(command)
        recordUndoTelemetry(isTransform = isTransform)
    }

    private fun recordUndoTelemetry(isTransform: Boolean = false) {
        if (isTransform) {
            telemetry.recordTransformCommit(
                canUndoNow = undoStack.canUndo,
                canRedoNow = undoStack.canRedo,
                undoSize = undoStack.undoCount,
                redoSize = undoStack.redoCount,
            )
        }
        telemetry.recordUndoState(
            canUndoNow = undoStack.canUndo,
            canRedoNow = undoStack.canRedo,
            undoSize = undoStack.undoCount,
            redoSize = undoStack.redoCount,
            compressedBytes = undoStack.retainedBytes,
        )
    }

    fun undo(): Boolean {
        val ok = undoStack.undo()
        if (ok) {
            recordUndoTelemetry()
            onHistoryChanged?.invoke()
        }
        return ok
    }

    fun redo(): Boolean {
        val ok = undoStack.redo()
        if (ok) {
            recordUndoTelemetry()
            onHistoryChanged?.invoke()
        }
        return ok
    }

    val canUndo: Boolean get() = undoStack.canUndo
    val canRedo: Boolean get() = undoStack.canRedo

    // ---- Persistence --------------------------------------------------------

    /**
     * A [ProjectPackage.CelImageIO] bound to this engine's surfaces. Use with
     * [com.inkframe.core.model.ProjectPackage.write] / `read` on the GL thread to save or
     * load cel pixels. On decode, surfaces are created on demand so loading also restores
     * the GPU state for every cel referenced by the document.
     */
    fun celImageIO(): ProjectPackage.CelImageIO = GlCelImageIO(
        width = canvasWidth,
        height = canvasHeight,
        surfaceFor = { id -> surfaces[id] },
        ensureSurface = { id -> getOrCreateSurface(id) },
        cache = encodedCels,
        onUnreadableCel = telemetry::recordEngineError,
    )

    /**
     * Discards all GPU surfaces, resizes engine & compositor targets if [newWidth]/[newHeight]
     * changed, and clears undo history — call before loading or replacing a project.
     */
    fun resetForLoad(newWidth: Int = canvasWidth, newHeight: Int = canvasHeight) {
        documentGeneration += 1L
        activeStroke = null
        strokeCel = null
        strokeCelId = -1L
        strokeBrush = null
        strokePointCount = 0
        strokeDabs.clear()
        strokeDirtyVersion = 0
        previewDirtyVersion = -1
        previewSeededCelId = -1L
        dirty.reset()
        incrementalPreviewDirty.reset()
        surfaces.values.forEach { it.release() }
        surfaces.clear()
        encodedCels.clear()
        val w = newWidth.coerceAtLeast(1)
        val h = newHeight.coerceAtLeast(1)
        if (w != canvasWidth || h != canvasHeight) {
            canvasWidth = w
            canvasHeight = h
            strokeScratch?.release(); strokeScratch = null
            strokePreview?.release(); strokePreview = null
            compositor.resize(w, h)
        } else {
            strokeScratch?.clear(0f, 0f, 0f, 0f)
            strokePreview?.clear(0f, 0f, 0f, 0f)
        }
        telemetry.recordEngineCanvas(canvasWidth, canvasHeight)
        undoStack.clear()
        telemetry.recordUndoState(false, false, 0, 0, compressedBytes = 0L)
        canUndoRedoChanged()
    }

    private fun canUndoRedoChanged() {
        onHistoryChanged?.invoke()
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
        /** Screen-only UV shift for depth-rail parallax preview. Zero for exports and normal view. */
        val offsetX: Float = 0f,
        val offsetY: Float = 0f,
        val motion: MotionUv = MotionUv.Identity,
    )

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
        mirrorView: Boolean = false,
        surroundColor: RgbaColor = Compositor.DEFAULT_SURROUND,
    ) {
        // If a stroke is wet, show a preview (cel + scratch) in place of its cel. The first
        // preview of a stroke covers the whole canvas. After that, only the rectangle the new
        // dabs touched is redrawn, here and in the layer composite, which keeps GPU bandwidth
        // proportional to the pen movement during 120 Hz input.
        var previewSurface: GlSurface? = null
        var previewDamage: IntRect? = null
        var previewSinceStamp = 0L
        val cel = strokeCel
        val brush = strokeBrush
        if (cel != null && brush != null) {
            val pv = preview()
            val seeded = previewSeededCelId == strokeCelId
            if (!seeded || previewDirtyVersion != strokeDirtyVersion) {
                val changed = if (seeded) {
                    incrementalPreviewDirty.toIntRect(canvasWidth, canvasHeight, padding = 2)?.let(::topToGlRect)
                } else {
                    null
                }
                if (!seeded || changed != null) {
                    previewSinceStamp = pv.contentStamp
                    previewDamage = changed
                    val erase = brush.kind == BrushKind.ERASER
                    brushRenderer.drawStrokePreview(
                        target = pv,
                        cel = cel,
                        scratch = scratch(),
                        color = strokeColor,
                        alpha = if (erase) strokeOpacity else strokeOpacity * strokeColor.a,
                        erase = erase,
                        scissorRect = changed,
                    )
                }
                previewSeededCelId = strokeCelId
                previewDirtyVersion = strokeDirtyVersion
                incrementalPreviewDirty.reset()
            }
            previewSurface = pv
        }

        frameDraws.clear()
        for (i in specs.indices) {
            val spec = specs[i]
            if (spec.surfaceId < 0L) continue
            val surf = if (spec.surfaceId == strokeCelId && previewSurface != null) {
                previewSurface
            } else {
                getOrCreateSurface(spec.surfaceId)
            }
            frameDraws.add(
                Compositor.LayerDraw(
                    surf, spec.opacity, spec.blendOrdinal,
                    spec.tintR, spec.tintG, spec.tintB, spec.tintStrength,
                    spec.offsetX, spec.offsetY, spec.motion,
                ),
            )
        }
        val flat = compositor.flatten(frameDraws, previewSurface, previewSinceStamp, previewDamage)
        compositor.present(
            flat, screenW, screenH, showChecker, backgroundColor, invCoeffs,
            isCircular = isCircular,
            mirrorView = mirrorView,
            surroundColor = surroundColor,
        )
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
                motion = spec.motion,
            )
        }
        val flat = compositor.flatten(draws)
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
        val flat = compositor.flatten(draws)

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
     * Copies every surface that changed since its last backup into [store]. Call before the
     * GL context may be lost (e.g. on pause) so artwork can be restored if it is destroyed.
     * GL thread only. Returns the number of surfaces read back.
     */
    fun backupSurfaces(store: SurfaceBackupStore): Int {
        var count = 0
        store.retainOnly(surfaces.keys)
        for ((id, surf) in surfaces) {
            if (store.isCurrent(id, surf.contentStamp)) continue
            store.put(id, canvasWidth, canvasHeight, surf.readPixels(0, 0, canvasWidth, canvasHeight), surf.contentStamp)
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
            val w = snap.width.coerceAtMost(canvasWidth)
            val h = snap.height.coerceAtMost(canvasHeight)
            val pixels = snap.rgbaBottomUp()
            if (snap.width == canvasWidth && snap.height == canvasHeight) {
                surf.writePixels(0, 0, w, h, pixels)
                store.restamp(id, surf.contentStamp)
            } else {
                // Rows are bottom-up, so the image's top-left corner is its last h rows.
                surf.clear(0f, 0f, 0f, 0f)
                val top = PixelConvert.copyRgbaBlock(pixels, snap.width, 0, snap.height - h, w, h)
                surf.writePixels(0, canvasHeight - h, w, h, top)
            }
            count++
        }
        return count
    }

    /** True if no GL surfaces exist yet (e.g. a freshly recreated engine). */
    val hasNoSurfaces: Boolean get() = surfaces.isEmpty()

    fun release() {
        surfaces.values.forEach { it.release() }
        surfaces.clear()
        strokeScratch?.release(); strokeScratch = null
        strokePreview?.release(); strokePreview = null
        brushRenderer.release()
        compositor.release()
    }
}
