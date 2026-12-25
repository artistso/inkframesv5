package com.inkframe.engine.gl

import com.inkframe.core.model.RgbaColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayerEffectsAndFillsTest {

    @Test
    fun fillPolygonFillsClosedSquareInteriorAndLeavesExteriorTransparent() {
        val w = 16
        val h = 16
        val argb = IntArray(w * h)
        val poly = listOf(
            4f to 4f,
            12f to 4f,
            12f to 12f,
            4f to 12f,
        )
        val dirty = LayerEffectsAndFills.fillPolygon(
            argb = argb,
            width = w,
            height = h,
            points = poly,
            color = RgbaColor(1f, 0f, 0f, 1f),
        )
        assertNotNull(dirty)
        // Interior pixel (8, 8) is opaque red
        assertEquals(0xFFFF0000.toInt(), argb[8 * w + 8])
        // Exterior pixel (1, 1) remains untouched transparent
        assertEquals(0, argb[1 * w + 1])
    }

    @Test
    fun fillGridAndPaperBehindPreserveExistingOpaquePaint() {
        val w = 16
        val h = 16
        val argb = IntArray(w * h)
        // Paint one opaque blue stroke pixel at (5, 5)
        argb[5 * w + 5] = 0xFF0000FF.toInt()

        assertTrue(
            LayerEffectsAndFills.fillPaperBehind(
                argb = argb,
                width = w,
                height = h,
                paperColor = RgbaColor(0.95f, 0.93f, 0.88f, 1f),
            ),
        )
        // Previously empty pixel (2, 2) now has opaque paper
        assertEquals(0xFF, (argb[2 * w + 2] ushr 24) and 0xFF)
        // Existing opaque blue pixel (5, 5) stays pure blue on top of paper
        assertEquals(0xFF0000FF.toInt(), argb[5 * w + 5])

        assertTrue(
            LayerEffectsAndFills.fillGrid(
                argb = argb,
                width = w,
                height = h,
                color = RgbaColor(0f, 1f, 0f, 1f),
                spacingPx = 8,
                lineWidthPx = 1,
            ),
        )
        // Grid intersection (0, 0) is green
        assertEquals(0xFF00FF00.toInt(), argb[0])
    }

    @Test
    fun extractScannedLinesStripsWhitePaperAndKeepsDarkInk() {
        val w = 8
        val h = 8
        val argb = IntArray(w * h) { 0xFFFFFFFF.toInt() } // pure white scanned sheet
        argb[3 * w + 3] = 0xFF101010.toInt() // dark ink pixel

        assertTrue(LayerEffectsAndFills.extractScannedLines(argb, w, h))
        // White background became transparent
        assertEquals(0, (argb[0] ushr 24) and 0xFF)
        // Dark ink retained strong alpha
        assertTrue(((argb[3 * w + 3] ushr 24) and 0xFF) > 220)
    }

    @Test
    fun applyOutlineAndFlatStepsTransformPixelsPredictably() {
        val w = 12
        val h = 12
        val argb = IntArray(w * h)
        argb[6 * w + 6] = 0xFF6488AA.toInt()

        assertTrue(LayerEffectsAndFills.applyOutline(argb, w, h, RgbaColor(1f, 0f, 0f, 1f), radiusPx = 1))
        // Immediate neighbor (6, 5) gained a red outline pixel
        assertEquals(0xFFFF0000.toInt(), argb[5 * w + 6])
        // Center pixel stayed original color
        assertEquals(0xFF6488AA.toInt(), argb[6 * w + 6])

        assertTrue(LayerEffectsAndFills.applyFlatSteps(argb, w, h, steps = 2))
        // With 2 steps (0 or 255 per channel), 0x64 (100)->0, 0x88 (136)->255, 0xAA (170)->255
        assertEquals(0xFF00FFFF.toInt(), argb[6 * w + 6])
    }
}
