package com.inkframe.engine.gl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class DrawingTelemetryTest {

    @Test
    fun recordsStrokeCommitPixelsUndoAndFormatsReport() {
        val telemetry = DrawingTelemetry()
        telemetry.recordGlInfo("Mali-G715", "OpenGL ES 3.2")
        telemetry.recordTouchDown(200f, 150f, 512f, 384f, "STYLUS")
        telemetry.recordTouchMove(220f, 160f, 540f, 400f)
        telemetry.recordTouchUp()
        telemetry.recordStrokeBegin(1L, "Ink Pen 14px", 0xFF000000.toInt())
        telemetry.recordStrokeCommit(
            outcome = StrokeOutcome.COMMITTED,
            points = 12,
            dabs = 28,
            dirtyRect = "500,370 64x48",
            nonZeroPixels = 412,
            beforeNonZeroPixels = 0,
            changedPixels = 412,
            clearedPixels = 0,
            reducedAlphaPixels = 0,
            canUndoNow = true,
            canRedoNow = false,
            undoSize = 1,
            redoSize = 0,
        )
        telemetry.recordFrame(1)

        val snap = telemetry.snapshot()
        assertEquals(1, snap.strokesCommitted)
        assertEquals(1, snap.strokesAttempted)
        assertEquals(12, snap.lastStrokePoints)
        assertEquals(28, snap.lastStrokeDabs)
        assertEquals(412, snap.lastStrokeNonZeroPixels)
        assertEquals(true, snap.canUndo)
        assertEquals(1, snap.undoDepth)
        assertEquals("STYLUS", snap.lastStrokeTool)
        assertEquals(1L, snap.framesRendered)
        assertEquals("NONE", snap.lastGlError)

        val formatted = snap.formatForReport()
        assertTrue(formatted.contains("committed=1"))
        assertTrue(formatted.contains("pts=12"))
        assertTrue(formatted.contains("nonZeroPx=412"))
        assertTrue(formatted.contains("canUndo=true (depth=1)"))
        assertTrue(formatted.contains("changed=412"))
        assertEquals(StrokeOutcome.COMMITTED, snap.lastStrokeOutcome)
    }

    @Test
    fun outcomesSeparateNoEffectCancelledUploadFailedAndErase() {
        val telemetry = DrawingTelemetry()
        fun begin() = telemetry.recordStrokeBegin(15L, "Eraser 40px", 0xffc39a18.toInt())
        fun end(outcome: StrokeOutcome, before: Int, after: Int, changed: Int) {
            telemetry.recordStrokeCommit(outcome, 102, 340, "386,116 173x39",
                after, before, changed, before - after, before - after,
                true, false, 76, 0)
        }
        begin()
        end(StrokeOutcome.COMMITTED, 10, 0, 10)
        assertEquals(10, telemetry.snapshot().lastStrokeClearedPixels)
        assertEquals(0, telemetry.snapshot().lastStrokeNonZeroPixels)
        begin()
        end(StrokeOutcome.NO_CHANGE, 0, 0, 0)
        begin()
        end(StrokeOutcome.UPLOAD_FAILED, 0, 0, 0)
        begin()
        telemetry.recordStrokeCancel(3, 1, StrokeCancellation.NAVIGATION)
        begin()
        telemetry.recordStrokeCancel(2, 1, StrokeCancellation.SYSTEM)
        val report = telemetry.snapshot()
        assertEquals(5, report.strokesAttempted)
        assertEquals(1, report.strokesCommitted)
        assertEquals(1, report.strokesNoEffect)
        assertEquals(1, report.strokesUploadFailed)
        assertEquals(2, report.strokesCancelled)
        assertEquals(1, report.strokesCancelledForNavigation)
        assertEquals(1, report.strokesCancelledBySystem)
        assertEquals(StrokeOutcome.CANCELLED, report.lastStrokeOutcome)
        assertEquals(StrokeCancellation.SYSTEM, report.lastStrokeCancelReason)
        assertEquals(0, report.lastStrokeClearedPixels)
        assertEquals("none", report.lastStrokeDirtyRect)
    }

    @Test
    fun countsNonZeroAlphaPixelsAccurately() {
        val buf = ByteBuffer.allocateDirect(4 * 4).order(ByteOrder.nativeOrder())
        // Pixel 0: transparent
        buf.put(0).put(0).put(0).put(0)
        // Pixel 1: opaque black
        buf.put(0).put(0).put(0).put(0xFF.toByte())
        // Pixel 2: semi-transparent red
        buf.put(0xFF.toByte()).put(0).put(0).put(0x40.toByte())
        // Pixel 3: transparent white
        buf.put(0xFF.toByte()).put(0xFF.toByte()).put(0xFF.toByte()).put(0)
        buf.position(0)

        assertEquals(2, DrawingTelemetry.countNonZeroAlphaPixels(buf))
    }
}
