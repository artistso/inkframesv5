package com.inkframe.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CanvasMaskTest {
    @Test
    fun rectangleAcceptsInteriorAndRejectsOutside() {
        assertTrue(CanvasMask.contains(10f, 10f, 100f, 80f, circular = false))
        assertTrue(CanvasMask.contains(0f, 0f, 100f, 80f, circular = false))
        assertTrue(CanvasMask.contains(100f, 80f, 100f, 80f, circular = false))
        assertFalse(CanvasMask.contains(-1f, 10f, 100f, 80f, circular = false))
        assertFalse(CanvasMask.contains(10f, 81f, 100f, 80f, circular = false))
    }

    @Test
    fun circleAcceptsCenterAndRejectsCornersOfTheSameBounds() {
        assertTrue(CanvasMask.contains(50f, 40f, 100f, 80f, circular = true))
        assertTrue(CanvasMask.contains(50f, 0f, 100f, 80f, circular = true))
        assertFalse(CanvasMask.contains(0f, 0f, 100f, 80f, circular = true))
        assertFalse(CanvasMask.contains(100f, 80f, 100f, 80f, circular = true))
        assertFalse(CanvasMask.contains(8f, 8f, 100f, 80f, circular = true))
    }

    @Test
    fun defaultProjectStaysRectangularUntilTheFlagIsSet() {
        val canvas = InkFrameDefaults.newProject().canvas
        assertFalse(canvas.isCircular)
        assertTrue(
            CanvasMask.contains(
                0f,
                0f,
                canvas.widthPx.toFloat(),
                canvas.heightPx.toFloat(),
                canvas.isCircular,
            ),
        )
    }
}
