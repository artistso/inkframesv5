package com.inkframe.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CircularCanvasMaskTest {
    @Test
    fun centerAndAxesAreInsideWhileCornersAreOutside() {
        assertTrue(CircularCanvasMask.contains(512f, 384f, 1024f, 768f))
        assertTrue(CircularCanvasMask.contains(512f, 0.5f, 1024f, 768f))
        assertTrue(CircularCanvasMask.contains(0.5f, 384f, 1024f, 768f))
        assertFalse(CircularCanvasMask.contains(0f, 0f, 1024f, 768f))
        assertFalse(CircularCanvasMask.contains(1023f, 767f, 1024f, 768f))
        assertFalse(CircularCanvasMask.contains(-1f, 10f, 1024f, 768f))
    }

    @Test
    fun rectangularInputKeepsCornersWhileCircularInputRejectsThem() {
        assertTrue(CircularCanvasMask.acceptsInput(0f, 0f, 1024f, 768f, circular = false))
        assertTrue(CircularCanvasMask.acceptsInput(512f, 384f, 1024f, 768f, circular = true))
        assertFalse(CircularCanvasMask.acceptsInput(0f, 0f, 1024f, 768f, circular = true))
        assertFalse(CircularCanvasMask.acceptsInput(1023f, 767f, 1024f, 768f, circular = true))
        assertFalse(CircularCanvasMask.acceptsInput(-1f, 10f, 1024f, 768f, circular = false))
        assertFalse(CircularCanvasMask.acceptsInput(1024f, 10f, 1024f, 768f, circular = false))
    }

    @Test
    fun clipArgbClearsCornersAndKeepsTheCenterAndBufferSize() {
        val width = 8
        val height = 6
        val pixels = IntArray(width * height) { 0xFFFF00AA.toInt() }
        CircularCanvasMask.clipArgb(pixels, width, height)
        assertEquals(width * height, pixels.size)
        assertEquals(0xFFFF00AA.toInt(), pixels[3 + 3 * width])
        assertEquals(0, pixels[0])
        assertEquals(0, pixels[width - 1])
        assertEquals(0, pixels[(height - 1) * width])
        assertEquals(0, pixels[pixels.lastIndex])
    }
}
