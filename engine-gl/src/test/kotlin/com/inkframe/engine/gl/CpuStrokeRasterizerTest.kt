package com.inkframe.engine.gl

import com.inkframe.core.common.IntRect
import com.inkframe.core.common.Vec2
import com.inkframe.core.model.DefaultBrushes
import com.inkframe.core.model.RgbaColor
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CpuStrokeRasterizerTest {
    @Test
    fun paintDabWritesVisibleCenterAndLeavesOutsideTransparent() {
        val out = CpuStrokeRasterizer.commit(
            baseBottomUpRgba = ByteBuffer.allocateDirect(10 * 10 * 4),
            topRect = IntRect(0, 0, 10, 10),
            brush = DefaultBrushes.pencil.copy(sizePx = 6f, pressureToSize = false),
            color = RgbaColor.BLACK,
            opacity = 1f,
            erase = false,
            dabs = listOf(Dab(Vec2(5f, 5f), 6f, 0f, 1f)),
        )
        assertTrue(alphaAtTopDown(out, 10, 10, 5, 5) > 0)
        assertEquals(0, alphaAtTopDown(out, 10, 10, 0, 0))
    }

    @Test
    fun eraserDabReducesExistingAlpha() {
        val base = ByteBuffer.allocateDirect(10 * 10 * 4)
        repeat(10 * 10) {
            base.put(0).put(0).put(0).put(0xFF.toByte())
        }
        base.position(0)
        val out = CpuStrokeRasterizer.commit(
            baseBottomUpRgba = base,
            topRect = IntRect(0, 0, 10, 10),
            brush = DefaultBrushes.eraser.copy(sizePx = 6f, pressureToSize = false),
            color = RgbaColor.BLACK,
            opacity = 1f,
            erase = true,
            dabs = listOf(Dab(Vec2(5f, 5f), 6f, 0f, 1f)),
        )
        assertTrue(alphaAtTopDown(out, 10, 10, 5, 5) < 255)
        assertEquals(255, alphaAtTopDown(out, 10, 10, 0, 0))
    }

    @Test
    fun halfOpacityEraserKeepsHalfTheCoverageIndependentlyOfPaintColor() {
        val base = ByteBuffer.allocateDirect(16 * 16 * 4)
        repeat(16 * 16) {
            base.put(0x7f).put(0x30).put(0x20).put(0xff.toByte())
        }
        base.position(0)
        val out = CpuStrokeRasterizer.commit(
            base, IntRect(0, 0, 16, 16), DefaultBrushes.eraser,
            RgbaColor.BLACK.withAlpha(0f), 0.5f, true,
            listOf(Dab(Vec2(8f, 8f), 12f, 0f, 1f)),
        )
        assertEquals(128, alphaAtTopDown(out, 16, 16, 8, 8))
        assertEquals(255, alphaAtTopDown(out, 16, 16, 0, 0))
        val delta = PixelChange.between(base, out)
        assertTrue(delta.reducedAlphaPixels > 0)
        assertEquals(0, delta.clearedPixels)
        assertEquals(delta.beforeNonZeroPixels, delta.afterNonZeroPixels)
    }

    @Test
    fun erasingTransparentCanvasDoesNotChangeArtwork() {
        val base = ByteBuffer.allocateDirect(10 * 10 * 4)
        val out = CpuStrokeRasterizer.commit(
            base, IntRect(0, 0, 10, 10), DefaultBrushes.eraser,
            RgbaColor.BLACK, 1f, true, listOf(Dab(Vec2(5f, 5f), 6f, 0f, 1f)),
        )
        assertEquals(PixelChange(), PixelChange.between(base, out))
    }

    @Test
    fun zeroOpacityBrushOrEraserLeavesPaintUntouched() {
        val base = ByteBuffer.allocateDirect(10 * 10 * 4)
        repeat(100) {
            base.put(0x10).put(0x20).put(0x30).put(0x80.toByte())
        }
        base.position(0)
        for (eraser in listOf(true, false)) {
            val out = CpuStrokeRasterizer.commit(
                base, IntRect(0, 0, 10, 10), DefaultBrushes.eraser,
                RgbaColor.BLACK, 0f, eraser, listOf(Dab(Vec2(5f, 5f), 6f, 0f, 1f)),
            )
            assertEquals(0, PixelChange.between(base, out).changedPixels)
        }
    }

    @Test
    fun completeEraseReportsClearedPixelsEvenWithZeroPixelsRemaining() {
        val base = ByteBuffer.allocateDirect(4).apply {
            put(0x10).put(0x30).put(0x70).put(0xff.toByte())
            position(0)
        }
        val out = CpuStrokeRasterizer.commit(
            base, IntRect(0, 0, 1, 1), DefaultBrushes.eraser,
            RgbaColor.BLACK, 1f, true, listOf(Dab(Vec2(0.5f, 0.5f), 6f, 0f, 1f)),
        )
        assertEquals(PixelChange(1, 0, 1, 1, 1), PixelChange.between(base, out))
        assertEquals(0, out.getInt(0))
    }

    private fun alphaAtTopDown(buffer: ByteBuffer, width: Int, height: Int, x: Int, y: Int): Int {
        val bottomRow = height - 1 - y
        return buffer.get((bottomRow * width + x) * 4 + 3).toInt() and 0xFF
    }
}
