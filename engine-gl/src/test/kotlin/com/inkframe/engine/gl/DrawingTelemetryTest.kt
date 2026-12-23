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
            committed = true,
            points = 12,
            dabs = 28,
            dirtyRect = "500,370 64x48",
            nonZeroPixels = 412,
            canUndoNow = true,
            canRedoNow = false,
            undoSize = 1,
            redoSize = 0,
        )
        telemetry.recordEngineCanvas(1024, 768)
        telemetry.recordTransformCommit(canUndoNow = true, canRedoNow = false, undoSize = 2, redoSize = 0)
        telemetry.recordUndoState(canUndoNow = true, canRedoNow = false, undoSize = 2, redoSize = 0, compressedBytes = 8192L)
        telemetry.recordInputLatencyUs(3200L)
        telemetry.recordInputLatencyUs(1950L)
        telemetry.recordFrame(1, renderDurationUs = 420L)

        val snap = telemetry.snapshot()
        assertEquals(1, snap.strokesCommitted)
        assertEquals(1, snap.strokesAttempted)
        assertEquals(1, snap.transformsCommitted)
        assertEquals(12, snap.lastStrokePoints)
        assertEquals(28, snap.lastStrokeDabs)
        assertEquals(412, snap.lastStrokeNonZeroPixels)
        assertEquals(true, snap.canUndo)
        assertEquals(2, snap.undoDepth)
        assertEquals(8192L, snap.undoCompressedBytes)
        assertEquals(1950L, snap.lastInputLatencyUs)
        assertEquals(3200L, snap.peakInputLatencyUs)
        assertEquals("STYLUS", snap.lastStrokeTool)
        assertEquals(1L, snap.framesRendered)
        assertEquals(420L, snap.lastFrameRenderUs)
        assertEquals("1024x768", snap.engineCanvasSize)
        assertEquals("NONE", snap.lastGlError)

        val formatted = snap.formatForReport()
        assertTrue(formatted.contains("committed=1"))
        assertTrue(formatted.contains("transforms=1"))
        assertTrue(formatted.contains("pts=12"))
        assertTrue(formatted.contains("nonZeroPx=412"))
        assertTrue(formatted.contains("frameUs=420"))
        assertTrue(formatted.contains("inputLatencyUs=1950"))
        assertTrue(formatted.contains("peakLatencyUs=3200"))
        assertTrue(formatted.contains("undoKiB=8"))
        assertTrue(formatted.contains("engineCanvas=1024x768"))
        assertTrue(formatted.contains("canUndo=true (depth=2)"))
    }

    @Test
    fun everyAttemptedStrokeLandsInExactlyOneOutcome() {
        val telemetry = DrawingTelemetry()
        repeat(3) { telemetry.recordStrokeBegin(1L, "Ink", 0) }
        fun end(committed: Boolean) = telemetry.recordStrokeCommit(
            committed = committed, points = 1, dabs = 1, dirtyRect = "none", nonZeroPixels = 0,
            canUndoNow = false, canRedoNow = false, undoSize = 0, redoSize = 0,
        )
        end(committed = true)
        end(committed = false)
        telemetry.recordStrokeCancel(points = 1, dabs = 1)

        val snap = telemetry.snapshot()
        assertEquals(snap.strokesAttempted, snap.strokesCommitted + snap.strokesCancelled + snap.strokesWithoutChange)
        assertTrue(snap.formatForReport().contains("cancelled=1 noChange=1"))
    }

    @Test
    fun percentilesIgnoreOneSlowOutlierThatPeakKeeps() {
        val telemetry = DrawingTelemetry()
        telemetry.recordInputLatencyUs(227_070L)
        repeat(99) { telemetry.recordInputLatencyUs(5_000L) }
        val snap = telemetry.snapshot()
        assertEquals(227_070L, snap.peakInputLatencyUs)
        assertEquals(5_000L, snap.p95InputLatencyUs)
    }

    @Test
    fun lastPointIsFormattedFromPackedCoordinates() {
        val telemetry = DrawingTelemetry()
        assertEquals("none", telemetry.snapshot().lastTouchViewToCanvas)
        telemetry.recordTouchMove(220.9f, 160f, -5f, 400f)
        assertEquals("(220,160) -> (-5,400)", telemetry.snapshot().lastTouchViewToCanvas)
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
