package com.inkframe.core.common

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ExportMatteTest {
    private val red = 0xFFFF0000.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val halfBlack = 0x80000000.toInt()

    private fun apply(px: IntArray, mode: ExportMatte.Mode, circular: Boolean = false, w: Int = px.size, h: Int = 1) =
        px.copyOf().also { ExportMatte.apply(it, w, h, mode, paperArgb = white, circular = circular) }

    @Test
    fun keepAlphaLeavesPixelsAlone() {
        val px = intArrayOf(0, halfBlack, red)
        assertArrayEquals(px, apply(px, ExportMatte.Mode.KEEP_ALPHA))
    }

    @Test
    fun binaryAlphaKeepsClearPixelsAndBlendsSoftEdges() {
        val out = apply(intArrayOf(0, halfBlack, red, 0x08112233), ExportMatte.Mode.BINARY_ALPHA)
        assertArrayEquals(intArrayOf(0, 0xFF7F7F7F.toInt(), red, 0), out)
    }

    @Test
    fun opaqueFillsClearPixelsWithPaper() {
        assertArrayEquals(
            intArrayOf(white, 0xFF7F7F7F.toInt(), red),
            apply(intArrayOf(0, halfBlack, red), ExportMatte.Mode.OPAQUE),
        )
    }

    @Test
    fun circularFramesAreClippedForEveryFormat() {
        val px = IntArray(64) { red }
        for (mode in ExportMatte.Mode.entries) {
            val out = apply(px, mode, circular = true, w = 8, h = 8)
            assertEquals("$mode centre", red, out[4 * 8 + 4])
            val corner = if (mode == ExportMatte.Mode.OPAQUE) 0xFF000000.toInt() else 0
            assertEquals("$mode corner", corner, out[0])
        }
    }
}
