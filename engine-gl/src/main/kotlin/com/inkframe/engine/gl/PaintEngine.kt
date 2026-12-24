package com.inkframe.engine.gl

import android.content.Context
import com.inkframe.core.common.DirtyRegion
import com.inkframe.core.common.FloodFill
import com.inkframe.core.common.IntRect
import com.inkframe.core.common.SelectionMask
import com.inkframe.core.common.Symmetry
import com.inkframe.core.common.SymmetryMode
import com.inkframe.core.common.UndoStack
import com.inkframe.core.common.Vec2
import com.inkframe.core.model.AdjustmentMath
import com.inkframe.core.model.Brush
import com.inkframe.core.model.BrushKind
import com.inkframe.core.model.ColorSampler
import com.inkframe.core.model.ProjectPackage
import com.inkframe.core.model.QuickShape
import com.inkframe.core.model.QuickShapeFitter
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

    // Assisted-drawing state for the active stroke (set by beginStroke, cleared on end/cancel).
    // One StrokeProcessor per symmetry copy so dab spacing never interpolates between copies.
    private var strokeProcessors: List<StrokeProcessor> = listOf()
    private var strokeSymmetryMode: SymmetryMode = SymmetryMode.NONE
    private var strokeSymmetryCenter: Vec2 = Vec2(0f, 0f)
    private var strokeRadialCopies: Int = 8
    private var strokeSelectionMask: SelectionMask? = null
    private var strokeAlphaLock: Boolean = false
    private var strokeQuickShape: Boolean = false
    private val strokeRawPoints = ArrayList<Vec2>()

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

    fun beginStroke(
        surfaceId: Long,
        brush: Brush,
        color: RgbaColor,
        first: InputSample,
        symmetryMode: SymmetryMode = SymmetryMode.NONE,
        symmetryCenter: Vec2 = Vec2(canvasWidth * 0.5f, canvasHeight * 0.5f),
        radialCopies: Int = 8,
        selectionMask: SelectionMask? = null,
        alphaLock: Boolean = false,
        quickShape: Boolean = false,
    ) {
        if (surfaceId < 0L) return
        // An interrupted stream can begin again without ending. Count that stroke as cancelled
        // so attempted = committed + cancelled + noChange always holds in the report.
        cancelStroke()
        val cel = getOrCreateSurface(surfaceId)
        strokeSymmetryMode = symmetryMode
        strokeSymmetryCenter = symmetryCenter
        strokeRadialCopies = radialCopies
        strokeSelectionMask = selectionMask?.takeIf { it.width == canvasWidth && it.height == canvasHeight }
        strokeAlphaLock = alphaLock
        strokeQuickShape = quickShape
        strokeRawPoints.clear()
        strokeRawPoints.add(first.pos)
        val copyCount = symmetryCopyCount(symmetryMode, radialCopies)
        strokeProcessors = List(copyCount) { StrokeProcessor(brush) }
        activeStroke = strokeProcessors.firstOrNull()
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
        val copies = transformedSamples(first)
        for (i in copies.indices) {
            addDabs(strokeProcessors[i].add(copies[i]))
        }
    }

    private fun symmetryCopyCount(mode: SymmetryMode, radialCopies: Int): Int = when (mode) {
        SymmetryMode.NONE -> 1
        SymmetryMode.VERTICAL, SymmetryMode.HORIZONTAL -> 2
        SymmetryMode.QUAD -> 4
        SymmetryMode.RADIAL -> radialCopies.coerceIn(2, Symmetry.MAX_RADIAL_COPIES)
    }

    /** Applies the active symmetry transform to one sample, returning one sample per copy. */
    private fun transformedSamples(sample: InputSample): List<InputSample> {
        if (strokeSymmetryMode == SymmetryMode.NONE) return listOf(sample)
        val copies = Symmetry.transformedPoints(
            listOf(sample.pos), strokeSymmetryMode, strokeSymmetryCenter, strokeRadialCopies,
        )
        return copies.map { pts -> if (pts.isEmpty()) sample else sample.copy(pos = pts[0]) }
    }

    fun extendStroke(sample: InputSample) {
        if (activeStroke == null) return
        strokePointCount += 1
        strokeRawPoints.add(sample.pos)
        val copies = transformedSamples(sample)
        for (i in 0 until minOf(copies.size, strokeProcessors.size)) {
            addDabs(strokeProcessors[i].add(copies[i]))
        }
    }

    /**
     * Coalesces a batch of historical + current S Pen/touch samples into a single GPU
     * VBO upload and draw call, eliminating per-sample FBO tile-flush overhead at 240–480 Hz.
     */
    fun extendStrokeBatch(samples: List<InputSample>) {
        if (activeStroke == null) return
        if (samples.isEmpty()) return
        batchDabs.clear()
        for (i in samples.indices) {
            strokePointCount += 1
            strokeRawPoints.add(samples[i].pos)
            val copies = transformedSamples(samples[i])
            for (c in 0 until minOf(copies.size, strokeProcessors.size)) {
                val produced = strokeProcessors[c].add(copies[c])
                if (produced.isNotEmpty()) batchDabs.addAll(produced)
            }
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
            // Flush the tail dab of every symmetry copy, then optionally swap the
            // freehand dabs for a clean fitted shape (QuickShape) before committing.
            for (processor in strokeProcessors) {
                addDabs(processor.finish())
            }
            if (strokeProcessors.isEmpty()) addDabs(proc.finish())
            if (strokeQuickShape) replaceDabsWithQuickShape(brush)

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
                // Selection mask + alpha-lock: blend the committed pixels back toward
                // the pre-stroke cel wherever the stroke is not allowed to land.
                if (strokeSelectionMask != null || strokeAlphaLock) {
                    applyCommitConstraints(before, committed, topRect)
                }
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
        clearStrokeAssistState()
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
        clearStrokeAssistState()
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
    fun floodFill(
        surfaceId: Long,
        x: Int,
        y: Int,
        color: RgbaColor,
        tolerance: Int = 24,
        gapClosing: Int = 0,
        referenceSurfaceId: Long = -1L,
        selectionMask: SelectionMask? = null,
        alphaLock: Boolean = false,
    ): Boolean {
        if (surfaceId < 0L) return false
        if (x < 0 || y < 0 || x >= canvasWidth || y >= canvasHeight) return false
        val cel = getOrCreateSurface(surfaceId)

        // Read the whole cel as top-down ARGB (fill needs global connectivity).
        val buffer = cel.readPixels(0, 0, canvasWidth, canvasHeight)
        val argb = IntArray(canvasWidth * canvasHeight)
        PixelConvert.rgbaBottomUpToArgbTopDown(buffer, canvasWidth, canvasHeight, argb)

        // Reference-layer targeting: boundaries come from the reference cel's pixels
        // (typically clean ink) while the colour lands on this cel.
        val referenceArgb = if (referenceSurfaceId >= 0L) {
            val refBuffer = getOrCreateSurface(referenceSurfaceId)
                .readPixels(0, 0, canvasWidth, canvasHeight)
            IntArray(canvasWidth * canvasHeight).also {
                PixelConvert.rgbaBottomUpToArgbTopDown(refBuffer, canvasWidth, canvasHeight, it)
            }
        } else {
            null
        }

        val origArgb = if (alphaLock) argb.copyOf() else null
        val result = FloodFill.fill(
            argb, canvasWidth, canvasHeight, x, y, color.toArgb(), tolerance, referenceArgb, gapClosing,
            selectionMask = selectionMask?.takeIf { it.width == canvasWidth && it.height == canvasHeight },
        )
        val rect = result.dirtyRect() ?: return false
        if (origArgb != null) {
            // Alpha-lock: the fill may only land where the cel already has alpha.
            var anyChange = false
            for (row in rect.y until rect.bottom) {
                val base = row * canvasWidth
                for (col in rect.x until rect.x + rect.w) {
                    val i = base + col
                    if ((origArgb[i] ushr 24) == 0) {
                        argb[i] = origArgb[i]
                    } else if (argb[i] != origArgb[i]) {
                        anyChange = true
                    }
                }
            }
            if (!anyChange) return false
        }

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

    /**
     * Applies a per-pixel ARGB [transform] (curves / levels / HSB via
     * [AdjustmentMath]) to a whole cel, optionally confined to [selectionMask]
     * (feathered pixels blend original→adjusted). Registers one undo step.
     * GL thread only. Returns true if any pixel changed.
     */
    fun applyAdjustment(
        surfaceId: Long,
        transform: (Int) -> Int,
        label: String = "Adjustment",
        selectionMask: SelectionMask? = null,
    ): Boolean {
        if (surfaceId < 0L) return false
        val cel = getOrCreateSurface(surfaceId)
        val beforeBuffer = cel.readPixels(0, 0, canvasWidth, canvasHeight)
        val argb = IntArray(canvasWidth * canvasHeight)
        PixelConvert.rgbaBottomUpToArgbTopDown(beforeBuffer, canvasWidth, canvasHeight, argb)
        val orig = argb.copyOf()
        val mask = selectionMask?.takeIf { it.width == canvasWidth && it.height == canvasHeight }
        var changed = false
        for (i in argb.indices) {
            var next = transform(argb[i])
            if (mask != null) {
                val f = mask.alpha[i].toInt() and 0xFF
                if (f < 255) next = blendArgb(orig[i], next, f / 255f)
            }
            if (next != argb[i]) changed = true
            argb[i] = next
        }
        if (!changed) return false
        val after = PixelConvert.argbTopDownToRgbaBottomUp(argb, canvasWidth, canvasHeight)
        cel.writePixels(0, 0, canvasWidth, canvasHeight, after)
        after.rewind()
        beforeBuffer.rewind()
        val glRect = IntRect(0, 0, canvasWidth, canvasHeight)
        pushUndoCommand(
            StrokeCommand(StrokeSnapshot(surfaceId, glRect, beforeBuffer, after), restore = ::restorePixels, label = label),
        )
        onHistoryChanged?.invoke()
        return true
    }

    /**
     * Gaussian-blurs a whole cel ([radius] 0..256, via [AdjustmentMath]), optionally
     * confined to [selectionMask] with feathered blending. One undo step. GL thread only.
     */
    fun applyBlur(
        surfaceId: Long,
        radius: Int,
        label: String = "Blur",
        selectionMask: SelectionMask? = null,
    ): Boolean {
        val r = radius.coerceIn(0, 256)
        if (r == 0 || surfaceId < 0L) return false
        return applyWholeImage(surfaceId, label, selectionMask) { argb ->
            AdjustmentMath.gaussianBlur(argb, canvasWidth, canvasHeight, r)
        }
    }

    /** Whole-image variant of [applyAdjustment] for filters that need neighbourhoods (blur). */
    private fun applyWholeImage(
        surfaceId: Long,
        label: String,
        selectionMask: SelectionMask?,
        filter: (IntArray) -> Unit,
    ): Boolean {
        val cel = getOrCreateSurface(surfaceId)
        val beforeBuffer = cel.readPixels(0, 0, canvasWidth, canvasHeight)
        val argb = IntArray(canvasWidth * canvasHeight)
        PixelConvert.rgbaBottomUpToArgbTopDown(beforeBuffer, canvasWidth, canvasHeight, argb)
        val orig = argb.copyOf()
        val blurred = argb.copyOf()
        filter(blurred)
        val mask = selectionMask?.takeIf { it.width == canvasWidth && it.height == canvasHeight }
        var changed = false
        for (i in argb.indices) {
            var next = blurred[i]
            if (mask != null) {
                val f = mask.alpha[i].toInt() and 0xFF
                if (f < 255) next = blendArgb(orig[i], next, f / 255f)
            }
            if (next != orig[i]) changed = true
            argb[i] = next
        }
        if (!changed) return false
        val after = PixelConvert.argbTopDownToRgbaBottomUp(argb, canvasWidth, canvasHeight)
        cel.writePixels(0, 0, canvasWidth, canvasHeight, after)
        after.rewind()
        beforeBuffer.rewind()
        pushUndoCommand(
            StrokeCommand(
                StrokeSnapshot(surfaceId, IntRect(0, 0, canvasWidth, canvasHeight), beforeBuffer, after),
                restore = ::restorePixels, label = label,
            ),
        )
        onHistoryChanged?.invoke()
        return true
    }

    /** Per-channel linear blend between two ARGB pixels by [factor] 0..1 toward [b]. */
    private fun blendArgb(a: Int, b: Int, factor: Float): Int {
        val f = factor.coerceIn(0f, 1f)
        fun mix(ca: Int, cb: Int) = (ca + (cb - ca) * f + 0.5f).toInt().coerceIn(0, 255)
        return (mix(a ushr 24 and 0xFF, b ushr 24 and 0xFF) shl 24) or
            (mix(a shr 16 and 0xFF, b shr 16 and 0xFF) shl 16) or
            (mix(a shr 8 and 0xFF, b shr 8 and 0xFF) shl 8) or
            mix(a and 0xFF, b and 0xFF)
    }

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

    private fun clearStrokeAssistState() {
        strokeProcessors = emptyList()
        strokeSymmetryMode = SymmetryMode.NONE
        strokeRadialCopies = 8
        strokeSelectionMask = null
        strokeAlphaLock = false
        strokeQuickShape = false
        strokeRawPoints.clear()
    }

    /**
     * QuickShape: replaces the just-finished freehand dabs with a clean stamp run
     * along the fitted analytical shape (line / arc / ellipse / rect / triangle /
     * simplified polyline), expanded through the active symmetry transform. The
     * CPU commit path rasterizes [strokeDabs], so swapping them here is the whole
     * feature — the wet GPU preview keeps showing the freehand stroke until commit.
     */
    private fun replaceDabsWithQuickShape(brush: Brush) {
        if (strokeRawPoints.size < 3) return
        val fit = QuickShapeFitter.recognize(strokeRawPoints, tolerancePx = 4f)
        val shape = fit.shape
        val avgFlow = if (strokeDabs.isEmpty()) 1f
            else strokeDabs.sumOf { it.flow.toDouble() }.toFloat() / strokeDabs.size
        val flow = avgFlow.coerceIn(0.02f, 1f)
        val spacing = (brush.sizePx * 0.22f).coerceAtLeast(1.5f)
        val steps = (quickShapeLength(shape) / spacing).toInt().coerceIn(2, 8192)
        val outline = ArrayList<Vec2>(steps + 1)
        for (i in 0..steps) {
            outline.add(QuickShapeFitter.pointOnShape(shape, i.toFloat() / steps))
        }
        val copies = Symmetry.transformedPoints(outline, strokeSymmetryMode, strokeSymmetryCenter, strokeRadialCopies)
        strokeDabs.clear()
        dirty.reset()
        incrementalPreviewDirty.reset()
        for (copy in copies) {
            for (p in copy) {
                strokeDabs.add(Dab(p, brush.sizePx, 0f, flow))
                dirty.addCircle(p.x, p.y, brush.sizePx)
                incrementalPreviewDirty.addCircle(p.x, p.y, brush.sizePx)
            }
        }
    }

    private fun quickShapeLength(shape: QuickShape): Float = when (shape) {
        is QuickShape.Line -> kotlin.math.hypot(shape.b.x - shape.a.x, shape.b.y - shape.a.y)
        is QuickShape.Polyline -> {
            var total = 0f
            for (i in 1 until shape.points.size) {
                val a = shape.points[i - 1]; val b = shape.points[i]
                total += kotlin.math.hypot(b.x - a.x, b.y - a.y)
            }
            total
        }
        is QuickShape.Arc -> shape.radius * kotlin.math.abs(shape.endAngleRad - shape.startAngleRad)
        is QuickShape.Ellipse -> {
            val a = shape.radiusX; val b = shape.radiusY
            kotlin.math.PI.toFloat() * (3f * (a + b) -
                kotlin.math.sqrt((3f * a + b) * (a + 3f * b).coerceAtLeast(0f)))
        }
        is QuickShape.Rect -> 2f * (shape.width + shape.height).coerceAtLeast(0f)
        is QuickShape.Triangle ->
            kotlin.math.hypot(shape.b.x - shape.a.x, shape.b.y - shape.a.y) +
                kotlin.math.hypot(shape.c.x - shape.b.x, shape.c.y - shape.b.y) +
                kotlin.math.hypot(shape.a.x - shape.c.x, shape.a.y - shape.c.y)
    }

    /**
     * Blends committed pixels back toward the pre-stroke cel by a per-pixel factor:
     * the selection mask alpha where a selection is active, and the destination
     * alpha under alpha-lock (paint/erase confined to the existing silhouette).
     * Both buffers are bottom-up RGBA over [topRect]; the mask is top-down canvas space.
     */
    private fun applyCommitConstraints(before: ByteBuffer, committed: ByteBuffer, topRect: IntRect) {
        val w = topRect.w; val h = topRect.h
        if (w <= 0 || h <= 0) return
        val count = w * h * 4
        val b = ByteArray(count); val c = ByteArray(count)
        before.duplicate().apply { position(0) }.get(b)
        committed.duplicate().apply { position(0) }.get(c)
        val mask = strokeSelectionMask
        for (topY in 0 until h) {
            val row = h - 1 - topY
            val canvasY = topRect.y + topY
            val rowBase = row * w * 4
            for (x in 0 until w) {
                var factor = 1f
                if (mask != null) factor *= mask[topRect.x + x, canvasY] / 255f
                val idx = rowBase + x * 4
                if (strokeAlphaLock) factor *= (b[idx + 3].toInt() and 0xFF) / 255f
                if (factor >= 0.999f) continue
                for (ch in 0..3) {
                    val bv = b[idx + ch].toInt() and 0xFF
                    val cv = c[idx + ch].toInt() and 0xFF
                    c[idx + ch] = (bv + (cv - bv) * factor + 0.5f).toInt().coerceIn(0, 255).toByte()
                }
            }
        }
        committed.rewind()
        committed.put(c)
        committed.rewind()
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
        /** Clip-to-below: this layer shows only where the base layer below it has alpha. */
        val clippingMask: Boolean = false,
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
                    spec.clippingMask,
                ),
            )
        }
        val flat = compositor.flatten(frameDraws, previewSurface, previewSinceStamp, previewDamage)
        compositor.present(flat, screenW, screenH, showChecker, backgroundColor, invCoeffs, isCircular)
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
                spec.clippingMask,
            )
        }
        val flat = compositor.flatten(draws)
        val buffer = flat.readPixels(0, 0, canvasWidth, canvasHeight)
        val out = IntArray(canvasWidth * canvasHeight)
        PixelConvert.rgbaBottomUpToArgbTopDown(buffer, canvasWidth, canvasHeight, out)
        return out
    }

    /** Reads one cel back as a top-down ARGB array (colour-range wand source). GL thread only. */
    fun surfaceArgb(surfaceId: Long): IntArray? {
        if (surfaceId < 0L) return null
        val surf = surfaces[surfaceId] ?: return null
        val buffer = surf.readPixels(0, 0, canvasWidth, canvasHeight)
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
                spec.clippingMask,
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
