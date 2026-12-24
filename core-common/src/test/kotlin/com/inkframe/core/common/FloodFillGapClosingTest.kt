package com.inkframe.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Gap-closing and reference-layer behaviour of [FloodFill]. The fixture is an 11x11
 * white canvas with a 1px black ring (inset 2..8) and a configurable break in its
 * top edge — the classic leaky line-art outline a colour-drop must not escape.
 */
class FloodFillGapClosingTest {

    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val red = 0xFFFF0000.toInt()

    /** Ring with a [gapWidth]-pixel break centred on the top edge (x = 4,5,6…). */
    private fun ring(gapWidth: Int): IntArray {
        val px = IntArray(11 * 11) { white }
        for (i in 2..8) {
            px[2 * 11 + i] = black
            px[8 * 11 + i] = black
            px[i * 11 + 2] = black
            px[i * 11 + 8] = black
        }
        val gapStart = 5 - gapWidth / 2
        for (x in gapStart until gapStart + gapWidth) px[2 * 11 + x] = white
        return px
    }

    private fun at(px: IntArray, x: Int, y: Int): Int = px[y * 11 + x]

    @Test
    fun strictFillLeaksThroughOnePixelGap() {
        val px = ring(gapWidth = 1)
        val r = FloodFill.fill(px, 11, 11, 5, 5, red)
        assertTrue(r.changed)
        assertEquals(red, at(px, 5, 5)) // interior filled …
        assertEquals(red, at(px, 0, 0)) // … but it escaped through the gap
    }

    @Test
    fun gapClosingKeepsFillInsideLeakyOutline() {
        val px = ring(gapWidth = 1)
        val r = FloodFill.fill(px, 11, 11, 5, 5, red, gapClosing = 1)
        assertTrue(r.changed)
        assertEquals(red, at(px, 5, 5))
        assertEquals(white, at(px, 5, 2)) // bridged gap stays barrier: line preserved
        assertEquals(white, at(px, 0, 0)) // exterior untouched
        assertEquals(black, at(px, 2, 2)) // ring intact
    }

    @Test
    fun gapClosingRadiusMustCoverTheBreak() {
        // A 3px break needs closing radius 2 (closing bridges breaks up to 2*radius).
        val leaked = ring(gapWidth = 3)
        FloodFill.fill(leaked, 11, 11, 5, 5, red, gapClosing = 1)
        assertEquals(red, at(leaked, 0, 0))

        val sealed = ring(gapWidth = 3)
        FloodFill.fill(sealed, 11, 11, 5, 5, red, gapClosing = 2)
        assertEquals(red, at(sealed, 5, 5))
        assertEquals(white, at(sealed, 0, 0))
    }

    @Test
    fun referenceLayerDefinesBoundariesWithoutBeingPainted() {
        val reference = ring(gapWidth = 0)
        val target = IntArray(11 * 11) { 0 }
        val r = FloodFill.fill(target, 11, 11, 5, 5, red, referenceArgb = reference)
        assertTrue(r.changed)
        assertEquals(red, at(target, 5, 5)) // interior of the paint layer filled
        assertEquals(0, at(target, 0, 0)) // exterior stays clear
        assertEquals(0, at(target, 2, 2)) // ring pixels stay clear
        assertEquals(white, at(reference, 5, 5)) // reference never modified
        assertEquals(black, at(reference, 2, 2))
    }

    @Test
    fun referenceFillWithGapClosingSealsLeakyReference() {
        val reference = ring(gapWidth = 1)
        val target = IntArray(11 * 11) { 0 }
        FloodFill.fill(target, 11, 11, 5, 5, red, referenceArgb = reference, gapClosing = 2)
        assertEquals(red, at(target, 5, 5))
        assertEquals(0, at(target, 0, 0))
    }

    @Test
    fun oversizedGapClosingClampsToStudioMaximum() {
        val px = ring(gapWidth = 1)
        FloodFill.fill(px, 11, 11, 5, 5, red, gapClosing = 999)
        assertEquals(white, at(px, 0, 0))
    }
}
