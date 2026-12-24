package com.inkframe.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloodFillSelectionTest {

    private val white = 0xFFFFFFFF.toInt()
    private val red = 0xFFFF0000.toInt()

    @Test
    fun fillStaysInsideSelectionMask() {
        val px = IntArray(10 * 10) { white }
        val mask = SelectionMask(10, 10)
        mask.fillRect(2, 2, 4, 4) // x,y in 2..5 selected
        val r = FloodFill.fill(px, 10, 10, 3, 3, red, selectionMask = mask)
        assertTrue(r.changed)
        assertEquals(16, r.pixelsFilled)
        assertEquals(red, px[3 * 10 + 3])
        assertEquals(white, px[3 * 10 + 6]) // outside the selection, untouched
        assertEquals(white, px[0])
    }

    @Test
    fun seedOutsideSelectionFillsNothing() {
        val px = IntArray(10 * 10) { white }
        val mask = SelectionMask(10, 10)
        mask.fillRect(2, 2, 4, 4)
        val r = FloodFill.fill(px, 10, 10, 9, 9, red, selectionMask = mask)
        assertFalse(r.changed)
        assertEquals(white, px[9 * 10 + 9])
    }

    @Test
    fun mismatchedMaskDimensionsAreIgnored() {
        val px = IntArray(10 * 10) { white }
        val mask = SelectionMask(4, 4)
        mask.fillRect(0, 0, 4, 4)
        val r = FloodFill.fill(px, 10, 10, 9, 9, red, selectionMask = mask)
        assertTrue(r.changed) // wrong-sized mask ignored, fill behaves normally
    }
}
