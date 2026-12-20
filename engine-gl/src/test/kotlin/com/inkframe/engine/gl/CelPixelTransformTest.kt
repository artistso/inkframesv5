package com.inkframe.engine.gl

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI

class CelPixelTransformTest {

    private fun emptyRgba(w: Int, h: Int): ByteBuffer =
        ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())

    private fun setTopDownPixel(buf: ByteBuffer, w: Int, h: Int, topX: Int, topY: Int, r: Int, g: Int, b: Int, a: Int) {
        val glRow = h - 1 - topY
        val off = (glRow * w + topX) * 4
        buf.put(off, r.toByte())
        buf.put(off + 1, g.toByte())
        buf.put(off + 2, b.toByte())
        buf.put(off + 3, a.toByte())
    }

    private fun getAlphaTopDown(buf: ByteBuffer, w: Int, h: Int, topX: Int, topY: Int): Int {
        val glRow = h - 1 - topY
        val off = (glRow * w + topX) * 4
        return buf.get(off + 3).toInt() and 0xFF
    }

    @Test
    fun identityTransformPreservesPixelPosition() {
        val src = emptyRgba(8, 8)
        setTopDownPixel(src, 8, 8, topX = 2, topY = 3, r = 255, g = 40, b = 80, a = 255)
        val out = CelPixelTransform.transformBottomUpRgba(src, 8, 8)
        assertEquals(255, getAlphaTopDown(out, 8, 8, topX = 2, topY = 3))
        assertEquals(0, getAlphaTopDown(out, 8, 8, topX = 5, topY = 4))
    }

    @Test
    fun translationMovesPixelInCanvasTopDownSpace() {
        val src = emptyRgba(8, 8)
        setTopDownPixel(src, 8, 8, topX = 1, topY = 2, r = 200, g = 100, b = 50, a = 255)
        val out = CelPixelTransform.transformBottomUpRgba(src, 8, 8, dxPx = 3f, dyPx = 2f)
        assertEquals(255, getAlphaTopDown(out, 8, 8, topX = 4, topY = 4))
        assertEquals(0, getAlphaTopDown(out, 8, 8, topX = 1, topY = 2))
    }

    @Test
    fun horizontalAndVerticalFlipsMirrorAroundCanvasCenter() {
        val src = emptyRgba(8, 8)
        setTopDownPixel(src, 8, 8, topX = 1, topY = 2, r = 255, g = 255, b = 255, a = 255)

        val flippedH = CelPixelTransform.transformBottomUpRgba(src, 8, 8, flipH = true)
        assertEquals(255, getAlphaTopDown(flippedH, 8, 8, topX = 6, topY = 2))

        val flippedV = CelPixelTransform.transformBottomUpRgba(src, 8, 8, flipV = true)
        assertEquals(255, getAlphaTopDown(flippedV, 8, 8, topX = 1, topY = 5))
    }

    @Test
    fun rotation180MirrorsDiagonalPixelAroundCenter() {
        val src = emptyRgba(8, 8)
        setTopDownPixel(src, 8, 8, topX = 1, topY = 1, r = 255, g = 0, b = 128, a = 255)
        val rotated = CelPixelTransform.transformBottomUpRgba(src, 8, 8, rotationRad = PI.toFloat())
        assertEquals(255, getAlphaTopDown(rotated, 8, 8, topX = 6, topY = 6))
    }
}
