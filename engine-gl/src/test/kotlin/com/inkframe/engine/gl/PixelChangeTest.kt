package com.inkframe.engine.gl

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelChangeTest {
    private fun pixels(vararg values: Int): ByteBuffer =
        ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.BIG_ENDIAN).apply {
            values.forEach { putInt(it) }
            position(0)
        }

    @Test
    fun comparesVisibleRgbaAndReportsAlphaLoss() {
        val before = pixels(0x000000ff, 0x000000ff, 0x000000ff, 0, 0x000000ff)
        val after = pixels(0xff0000ff.toInt(), 0x00000080, 0, 0x000000ff, 0x000000ff)
        assertEquals(PixelChange(4, 4, 4, 1, 2), PixelChange.between(before, after))
        assertTrue(PixelChange.between(before, after).hasChanges)
    }

    @Test
    fun identicalArtworkAndHiddenRgbDoNotCreateAChange() {
        val a = pixels(0x00aaaa00, 0x100000ff)
        val b = pixels(0x00000000, 0x100000ff)
        a.position(4)
        b.position(4)
        val result = PixelChange.between(a, b)
        assertEquals(PixelChange(1, 1, 0, 0, 0), result)
        assertFalse(result.hasChanges)
        assertEquals(4, a.position())
        assertEquals(4, b.position())
    }
}
