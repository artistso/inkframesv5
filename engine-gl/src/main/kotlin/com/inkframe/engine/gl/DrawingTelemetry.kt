package com.inkframe.engine.gl

import com.inkframe.core.common.SampleWindow
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Immutable snapshot of real-time drawing, touch, and OpenGL telemetry.
 *
 * Surfaced through the one-tap REPORT dialog so drawing behavior can be verified
 * directly on physical tablets without logcat or external tooling.
 */
data class DrawingReportSnapshot(
    val strokesAttempted: Int = 0,
    val strokesCommitted: Int = 0,
    val strokesCancelled: Int = 0,
    /** Strokes that finished normally but altered no pixel (off-canvas, erasing nothing). */
    val strokesWithoutChange: Int = 0,
    val lastStrokePoints: Int = 0,
    val lastStrokeDabs: Int = 0,
    val lastStrokeDirtyRect: String = "none",
    val lastStrokeNonZeroPixels: Int = 0,
    val lastStrokeSurfaceId: Long = -1L,
    val lastStrokeBrush: String = "none",
    val lastStrokeColorHex: String = "#00000000",
    val lastStrokeTool: String = "none",
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val undoDepth: Int = 0,
    val redoDepth: Int = 0,
    val touchDownCount: Int = 0,
    val touchMoveCount: Int = 0,
    val touchUpCount: Int = 0,
    val touchCancelCount: Int = 0,
    val touchPointerDownCount: Int = 0,
    val lastTouchViewToCanvas: String = "none",
    val framesRendered: Long = 0L,
    val lastSpecsCount: Int = 0,
    val lastFrameRenderUs: Long = 0L,
    val lastInputLatencyUs: Long = 0L,
    val peakInputLatencyUs: Long = 0L,
    /** 95th percentile over the most recent frames, which one slow first frame cannot skew. */
    val p95FrameRenderUs: Long = 0L,
    val p95InputLatencyUs: Long = 0L,
    val undoCompressedBytes: Long = 0L,
    val engineCanvasSize: String = "uninitialized",
    val transformsCommitted: Int = 0,
    val glRenderer: String = "uninitialized",
    val glVersion: String = "uninitialized",
    val lastGlError: String = "NONE",
    val lastEngineError: String = "NONE",
) {
    fun formatForReport(): String = buildString {
        appendLine("Strokes: committed=$strokesCommitted attempted=$strokesAttempted cancelled=$strokesCancelled noChange=$strokesWithoutChange transforms=$transformsCommitted")
        appendLine("Last stroke: pts=$lastStrokePoints dabs=$lastStrokeDabs nonZeroPx=$lastStrokeNonZeroPixels rect=$lastStrokeDirtyRect cel=$lastStrokeSurfaceId")
        appendLine("Last brush: $lastStrokeBrush color=$lastStrokeColorHex tool=$lastStrokeTool")
        appendLine("Undo/Redo: canUndo=$canUndo (depth=$undoDepth) canRedo=$canRedo (depth=$redoDepth) undoKiB=${undoCompressedBytes / 1024L}")
        appendLine("Touch: down=$touchDownCount move=$touchMoveCount up=$touchUpCount cancel=$touchCancelCount ptrDown=$touchPointerDownCount")
        appendLine("Last point: $lastTouchViewToCanvas")
        appendLine("Render: frames=$framesRendered specs=$lastSpecsCount frameUs=$lastFrameRenderUs p95FrameUs=$p95FrameRenderUs inputLatencyUs=$lastInputLatencyUs p95LatencyUs=$p95InputLatencyUs peakLatencyUs=$peakInputLatencyUs engineCanvas=$engineCanvasSize")
        appendLine("GL: $glRenderer | $glVersion")
        append("Errors: gl=$lastGlError engine=$lastEngineError")
    }
}

/**
 * Thread-safe telemetry accumulator shared between UI touch dispatch and the GL render thread.
 */
class DrawingTelemetry {
    private val strokesAttempted = AtomicInteger(0)
    private val strokesCommitted = AtomicInteger(0)
    private val strokesCancelled = AtomicInteger(0)
    private val strokesWithoutChange = AtomicInteger(0)
    private val lastStrokePoints = AtomicInteger(0)
    private val lastStrokeDabs = AtomicInteger(0)
    private val lastStrokeDirtyRect = AtomicReference("none")
    private val lastStrokeNonZeroPixels = AtomicInteger(0)
    private val lastStrokeSurfaceId = AtomicLong(-1L)
    private val lastStrokeBrush = AtomicReference("none")
    private val lastStrokeColorHex = AtomicReference("#00000000")
    private val lastStrokeTool = AtomicReference("none")
    private val canUndo = AtomicReference(false)
    private val canRedo = AtomicReference(false)
    private val undoDepth = AtomicInteger(0)
    private val redoDepth = AtomicInteger(0)

    private val touchDownCount = AtomicInteger(0)
    private val touchMoveCount = AtomicInteger(0)
    private val touchUpCount = AtomicInteger(0)
    private val touchCancelCount = AtomicInteger(0)
    private val touchPointerDownCount = AtomicInteger(0)
    // Two packed points instead of a String: formatting one per 240 Hz sample fed the GC.
    private val lastTouchView = AtomicLong(NO_POINT)
    private val lastTouchCanvas = AtomicLong(NO_POINT)

    private val framesRendered = AtomicLong(0L)
    private val lastSpecsCount = AtomicInteger(0)
    private val lastFrameRenderUs = AtomicLong(0L)
    private val lastInputLatencyUs = AtomicLong(0L)
    private val peakInputLatencyUs = AtomicLong(0L)
    private val frameWindow = SampleWindow()
    private val latencyWindow = SampleWindow()
    private val undoCompressedBytes = AtomicLong(0L)
    private val engineCanvasSize = AtomicReference("uninitialized")
    private val transformsCommitted = AtomicInteger(0)
    private val glRenderer = AtomicReference("uninitialized")
    private val glVersion = AtomicReference("uninitialized")
    private val lastGlError = AtomicReference("NONE")
    private val lastEngineError = AtomicReference("NONE")

    fun recordTouchDown(viewX: Float, viewY: Float, canvasX: Float, canvasY: Float, tool: String) {
        touchDownCount.incrementAndGet()
        lastStrokeTool.set(tool)
        recordLastPoint(viewX, viewY, canvasX, canvasY)
    }

    fun recordTouchMove(viewX: Float, viewY: Float, canvasX: Float, canvasY: Float) {
        touchMoveCount.incrementAndGet()
        recordLastPoint(viewX, viewY, canvasX, canvasY)
    }

    private fun recordLastPoint(viewX: Float, viewY: Float, canvasX: Float, canvasY: Float) {
        lastTouchView.set(packPoint(viewX, viewY))
        lastTouchCanvas.set(packPoint(canvasX, canvasY))
    }

    private fun formatLastPoint(): String {
        val view = lastTouchView.get()
        val canvas = lastTouchCanvas.get()
        if (view == NO_POINT || canvas == NO_POINT) return "none"
        return "(${(view shr 32).toInt()},${view.toInt()}) -> (${(canvas shr 32).toInt()},${canvas.toInt()})"
    }

    fun recordTouchUp() { touchUpCount.incrementAndGet() }
    fun recordTouchCancel() { touchCancelCount.incrementAndGet() }
    fun recordTouchPointerDown() { touchPointerDownCount.incrementAndGet() }

    fun recordStrokeBegin(surfaceId: Long, brushLabel: String, colorArgb: Int) {
        strokesAttempted.incrementAndGet()
        lastStrokeSurfaceId.set(surfaceId)
        lastStrokeBrush.set(brushLabel)
        lastStrokeColorHex.set("#%08X".format(colorArgb))
    }

    fun recordStrokeCommit(
        committed: Boolean,
        points: Int,
        dabs: Int,
        dirtyRect: String,
        nonZeroPixels: Int,
        canUndoNow: Boolean,
        canRedoNow: Boolean,
        undoSize: Int,
        redoSize: Int,
    ) {
        if (committed) strokesCommitted.incrementAndGet() else strokesWithoutChange.incrementAndGet()
        lastStrokePoints.set(points)
        lastStrokeDabs.set(dabs)
        lastStrokeDirtyRect.set(dirtyRect)
        lastStrokeNonZeroPixels.set(nonZeroPixels)
        recordUndoState(canUndoNow, canRedoNow, undoSize, redoSize)
    }

    fun recordTransformCommit(
        canUndoNow: Boolean,
        canRedoNow: Boolean,
        undoSize: Int,
        redoSize: Int,
    ) {
        transformsCommitted.incrementAndGet()
        recordUndoState(canUndoNow, canRedoNow, undoSize, redoSize)
    }

    fun recordStrokeCancel(points: Int, dabs: Int) {
        strokesCancelled.incrementAndGet()
        lastStrokePoints.set(points)
        lastStrokeDabs.set(dabs)
    }

    fun recordUndoState(
        canUndoNow: Boolean,
        canRedoNow: Boolean,
        undoSize: Int,
        redoSize: Int,
        compressedBytes: Long = -1L,
    ) {
        canUndo.set(canUndoNow)
        canRedo.set(canRedoNow)
        undoDepth.set(undoSize)
        redoDepth.set(redoSize)
        if (compressedBytes >= 0L) undoCompressedBytes.set(compressedBytes)
    }

    fun recordInputLatencyUs(latencyUs: Long) {
        if (latencyUs <= 0L) return
        lastInputLatencyUs.set(latencyUs)
        latencyWindow.add(latencyUs)
        while (true) {
            val prev = peakInputLatencyUs.get()
            if (latencyUs <= prev || peakInputLatencyUs.compareAndSet(prev, latencyUs)) break
        }
    }

    fun recordGlInfo(renderer: String?, version: String?) {
        glRenderer.set(renderer?.ifBlank { "unknown" } ?: "unknown")
        glVersion.set(version?.ifBlank { "unknown" } ?: "unknown")
    }

    fun recordEngineCanvas(width: Int, height: Int) {
        engineCanvasSize.set("${width}x${height}")
    }

    fun recordFrame(specsCount: Int, renderDurationUs: Long = 0L) {
        framesRendered.incrementAndGet()
        lastSpecsCount.set(specsCount)
        if (renderDurationUs > 0L) {
            lastFrameRenderUs.set(renderDurationUs)
            frameWindow.add(renderDurationUs)
        }
    }

    fun recordGlError(op: String, code: Int) {
        if (code != 0) {
            lastGlError.set("$op:0x${Integer.toHexString(code)}")
        }
    }

    fun recordEngineError(error: Throwable) {
        lastEngineError.set("${error.javaClass.simpleName}: ${error.message ?: "no message"}")
    }

    fun snapshot(): DrawingReportSnapshot = DrawingReportSnapshot(
        strokesAttempted = strokesAttempted.get(),
        strokesCommitted = strokesCommitted.get(),
        strokesCancelled = strokesCancelled.get(),
        strokesWithoutChange = strokesWithoutChange.get(),
        lastStrokePoints = lastStrokePoints.get(),
        lastStrokeDabs = lastStrokeDabs.get(),
        lastStrokeDirtyRect = lastStrokeDirtyRect.get(),
        lastStrokeNonZeroPixels = lastStrokeNonZeroPixels.get(),
        lastStrokeSurfaceId = lastStrokeSurfaceId.get(),
        lastStrokeBrush = lastStrokeBrush.get(),
        lastStrokeColorHex = lastStrokeColorHex.get(),
        lastStrokeTool = lastStrokeTool.get(),
        canUndo = canUndo.get(),
        canRedo = canRedo.get(),
        undoDepth = undoDepth.get(),
        redoDepth = redoDepth.get(),
        touchDownCount = touchDownCount.get(),
        touchMoveCount = touchMoveCount.get(),
        touchUpCount = touchUpCount.get(),
        touchCancelCount = touchCancelCount.get(),
        touchPointerDownCount = touchPointerDownCount.get(),
        lastTouchViewToCanvas = formatLastPoint(),
        framesRendered = framesRendered.get(),
        lastSpecsCount = lastSpecsCount.get(),
        lastFrameRenderUs = lastFrameRenderUs.get(),
        lastInputLatencyUs = lastInputLatencyUs.get(),
        peakInputLatencyUs = peakInputLatencyUs.get(),
        p95FrameRenderUs = frameWindow.percentile(95),
        p95InputLatencyUs = latencyWindow.percentile(95),
        undoCompressedBytes = undoCompressedBytes.get(),
        engineCanvasSize = engineCanvasSize.get(),
        transformsCommitted = transformsCommitted.get(),
        glRenderer = glRenderer.get(),
        glVersion = glVersion.get(),
        lastGlError = lastGlError.get(),
        lastEngineError = lastEngineError.get(),
    )

    companion object {
        private const val NO_POINT = Long.MIN_VALUE

        private fun packPoint(x: Float, y: Float): Long =
            (x.toInt().toLong() shl 32) or (y.toInt().toLong() and 0xFFFFFFFFL)

        /** Counts RGBA pixels whose alpha byte is non-zero in a tightly packed RGBA buffer. */
        fun countNonZeroAlphaPixels(rgba: ByteBuffer): Int {
            val dup = rgba.duplicate().apply { position(0) }
            val totalPixels = dup.remaining() / 4
            var count = 0
            for (i in 0 until totalPixels) {
                if (dup.get(i * 4 + 3).toInt() != 0) count++
            }
            return count
        }
    }
}
