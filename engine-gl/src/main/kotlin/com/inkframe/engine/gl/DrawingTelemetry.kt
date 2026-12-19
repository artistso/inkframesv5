package com.inkframe.engine.gl

import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

enum class StrokeOutcome { NONE, IN_PROGRESS, COMMITTED, NO_CHANGE, CANCELLED, UPLOAD_FAILED }
enum class StrokeCancellation { NAVIGATION, SYSTEM, OTHER }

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
    val glRenderer: String = "uninitialized",
    val glVersion: String = "uninitialized",
    val lastGlError: String = "NONE",
    val lastEngineError: String = "NONE",
    val strokesNoEffect: Int = 0,
    val strokesUploadFailed: Int = 0,
    val strokesCancelledForNavigation: Int = 0,
    val strokesCancelledBySystem: Int = 0,
    val lastStrokeOutcome: StrokeOutcome = StrokeOutcome.NONE,
    val lastStrokeBeforeNonZeroPixels: Int = 0,
    val lastStrokeChangedPixels: Int = 0,
    val lastStrokeClearedPixels: Int = 0,
    val lastStrokeReducedAlphaPixels: Int = 0,
    val lastStrokeCancelReason: StrokeCancellation? = null,
) {
    fun formatForReport(): String = buildString {
        appendLine("Strokes: committed=$strokesCommitted attempted=$strokesAttempted cancelled=$strokesCancelled noEffect=$strokesNoEffect uploadFailed=$strokesUploadFailed")
        appendLine("Cancellations: navigation=$strokesCancelledForNavigation system=$strokesCancelledBySystem")
        appendLine("Last stroke outcome: $lastStrokeOutcome${lastStrokeCancelReason?.let { " ($it)" }.orEmpty()}")
        appendLine("Last stroke: pts=$lastStrokePoints dabs=$lastStrokeDabs nonZeroPx=$lastStrokeNonZeroPixels rect=$lastStrokeDirtyRect cel=$lastStrokeSurfaceId")
        appendLine("Pixels: before=$lastStrokeBeforeNonZeroPixels after=$lastStrokeNonZeroPixels changed=$lastStrokeChangedPixels cleared=$lastStrokeClearedPixels alphaReduced=$lastStrokeReducedAlphaPixels")
        appendLine("Last brush: $lastStrokeBrush color=$lastStrokeColorHex tool=$lastStrokeTool")
        appendLine("Undo/Redo: canUndo=$canUndo (depth=$undoDepth) canRedo=$canRedo (depth=$redoDepth)")
        appendLine("Touch: down=$touchDownCount move=$touchMoveCount up=$touchUpCount cancel=$touchCancelCount ptrDown=$touchPointerDownCount")
        appendLine("Last point: $lastTouchViewToCanvas")
        appendLine("Render: frames=$framesRendered specs=$lastSpecsCount")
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
    private val strokesNoEffect = AtomicInteger(0)
    private val strokesUploadFailed = AtomicInteger(0)
    private val strokesCancelledForNavigation = AtomicInteger(0)
    private val strokesCancelledBySystem = AtomicInteger(0)
    private val lastStrokeOutcome = AtomicReference(StrokeOutcome.NONE)
    private val lastStrokeCancelReason = AtomicReference<StrokeCancellation?>(null)
    private val lastStrokeBeforeNonZeroPixels = AtomicInteger(0)
    private val lastStrokeChangedPixels = AtomicInteger(0)
    private val lastStrokeClearedPixels = AtomicInteger(0)
    private val lastStrokeReducedAlphaPixels = AtomicInteger(0)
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
    private val lastTouchViewToCanvas = AtomicReference("none")

    private val framesRendered = AtomicLong(0L)
    private val lastSpecsCount = AtomicInteger(0)
    private val glRenderer = AtomicReference("uninitialized")
    private val glVersion = AtomicReference("uninitialized")
    private val lastGlError = AtomicReference("NONE")
    private val lastEngineError = AtomicReference("NONE")

    fun recordTouchDown(viewX: Float, viewY: Float, canvasX: Float, canvasY: Float, tool: String) {
        touchDownCount.incrementAndGet()
        lastStrokeTool.set(tool)
        lastTouchViewToCanvas.set(
            "(${viewX.toInt()},${viewY.toInt()}) -> (${canvasX.toInt()},${canvasY.toInt()})",
        )
    }

    fun recordTouchMove(viewX: Float, viewY: Float, canvasX: Float, canvasY: Float) {
        touchMoveCount.incrementAndGet()
        lastTouchViewToCanvas.set(
            "(${viewX.toInt()},${viewY.toInt()}) -> (${canvasX.toInt()},${canvasY.toInt()})",
        )
    }

    fun recordTouchUp() { touchUpCount.incrementAndGet() }
    fun recordTouchCancel() { touchCancelCount.incrementAndGet() }
    fun recordTouchPointerDown() { touchPointerDownCount.incrementAndGet() }

    fun recordStrokeBegin(surfaceId: Long, brushLabel: String, colorArgb: Int) {
        strokesAttempted.incrementAndGet()
        lastStrokeOutcome.set(StrokeOutcome.IN_PROGRESS)
        lastStrokeCancelReason.set(null)
        lastStrokePoints.set(0)
        lastStrokeDabs.set(0)
        lastStrokeDirtyRect.set("none")
        lastStrokeNonZeroPixels.set(0)
        lastStrokeBeforeNonZeroPixels.set(0)
        lastStrokeChangedPixels.set(0)
        lastStrokeClearedPixels.set(0)
        lastStrokeReducedAlphaPixels.set(0)
        lastStrokeSurfaceId.set(surfaceId)
        lastStrokeBrush.set(brushLabel)
        lastStrokeColorHex.set("#%08X".format(colorArgb))
    }

    fun recordStrokeCommit(
        outcome: StrokeOutcome,
        points: Int,
        dabs: Int,
        dirtyRect: String,
        nonZeroPixels: Int,
        beforeNonZeroPixels: Int,
        changedPixels: Int,
        clearedPixels: Int,
        reducedAlphaPixels: Int,
        canUndoNow: Boolean,
        canRedoNow: Boolean,
        undoSize: Int,
        redoSize: Int,
    ) {
        when (outcome) {
            StrokeOutcome.COMMITTED -> strokesCommitted.incrementAndGet()
            StrokeOutcome.NO_CHANGE -> strokesNoEffect.incrementAndGet()
            StrokeOutcome.UPLOAD_FAILED -> strokesUploadFailed.incrementAndGet()
            else -> error("Invalid stroke completion outcome: $outcome")
        }
        lastStrokePoints.set(points)
        lastStrokeDabs.set(dabs)
        lastStrokeDirtyRect.set(dirtyRect)
        lastStrokeNonZeroPixels.set(nonZeroPixels)
        lastStrokeBeforeNonZeroPixels.set(beforeNonZeroPixels)
        lastStrokeChangedPixels.set(changedPixels)
        lastStrokeClearedPixels.set(clearedPixels)
        lastStrokeReducedAlphaPixels.set(reducedAlphaPixels)
        lastStrokeOutcome.set(outcome)
        recordUndoState(canUndoNow, canRedoNow, undoSize, redoSize)
    }

    fun recordStrokeCancel(points: Int, dabs: Int, reason: StrokeCancellation) {
        strokesCancelled.incrementAndGet()
        when (reason) {
            StrokeCancellation.NAVIGATION -> strokesCancelledForNavigation.incrementAndGet()
            StrokeCancellation.SYSTEM -> strokesCancelledBySystem.incrementAndGet()
            StrokeCancellation.OTHER -> Unit
        }
        lastStrokeCancelReason.set(reason)
        lastStrokeOutcome.set(StrokeOutcome.CANCELLED)
        lastStrokePoints.set(points)
        lastStrokeDabs.set(dabs)
    }

    fun recordUndoState(canUndoNow: Boolean, canRedoNow: Boolean, undoSize: Int, redoSize: Int) {
        canUndo.set(canUndoNow)
        canRedo.set(canRedoNow)
        undoDepth.set(undoSize)
        redoDepth.set(redoSize)
    }

    fun recordGlInfo(renderer: String?, version: String?) {
        glRenderer.set(renderer?.ifBlank { "unknown" } ?: "unknown")
        glVersion.set(version?.ifBlank { "unknown" } ?: "unknown")
    }

    fun recordFrame(specsCount: Int) {
        framesRendered.incrementAndGet()
        lastSpecsCount.set(specsCount)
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
        lastTouchViewToCanvas = lastTouchViewToCanvas.get(),
        framesRendered = framesRendered.get(),
        lastSpecsCount = lastSpecsCount.get(),
        glRenderer = glRenderer.get(),
        glVersion = glVersion.get(),
        lastGlError = lastGlError.get(),
        lastEngineError = lastEngineError.get(),
        strokesNoEffect = strokesNoEffect.get(),
        strokesUploadFailed = strokesUploadFailed.get(),
        strokesCancelledForNavigation = strokesCancelledForNavigation.get(),
        strokesCancelledBySystem = strokesCancelledBySystem.get(),
        lastStrokeOutcome = lastStrokeOutcome.get(),
        lastStrokeBeforeNonZeroPixels = lastStrokeBeforeNonZeroPixels.get(),
        lastStrokeChangedPixels = lastStrokeChangedPixels.get(),
        lastStrokeClearedPixels = lastStrokeClearedPixels.get(),
        lastStrokeReducedAlphaPixels = lastStrokeReducedAlphaPixels.get(),
        lastStrokeCancelReason = lastStrokeCancelReason.get(),
    )

    companion object {
        /** Counts RGBA pixels whose alpha byte is non-zero in a tightly packed RGBA buffer. */
        fun countNonZeroAlphaPixels(rgba: ByteBuffer): Int {
            val dup = rgba.duplicate().apply { position(0) }
            val totalPixels = dup.remaining() / 4
            var count = 0
            for (i in 0 until totalPixels) {
                val alpha = dup.get(i * 4 + 3).toInt() and 0xFF
                if (alpha > 0) count++
            }
            return count
        }
    }
}
