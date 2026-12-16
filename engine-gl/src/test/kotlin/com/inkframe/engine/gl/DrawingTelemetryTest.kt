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
    }

    @Test
    fun recordsEngineCanvasAndReportsItAlongsideProjectCanvas() {
        val telemetry = DrawingTelemetry()
        assertEquals(0, telemetry.snapshot().engineCanvasWidth)
        assertTrue(telemetry.snapshot().formatForReport().contains("Engine canvas: uninitialized"))

        telemetry.recordEngineCanvas(1024, 768)
        val first = telemetry.snapshot()
        assertEquals(1024, first.engineCanvasWidth)
        assertEquals(768, first.engineCanvasHeight)
        assertTrue(first.formatForReport().contains("Engine canvas: 1024x768"))

        // A loaded document re-dimensions the engine; the report follows.
        telemetry.recordEngineCanvas(512, 512)
        assertTrue(telemetry.snapshot().formatForReport().contains("Engine canvas: 512x512"))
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
