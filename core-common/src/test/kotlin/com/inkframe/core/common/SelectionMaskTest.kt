package com.inkframe.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionMaskTest {

    @Test
    fun rectFillSelectsExactlyTheRectangle() {
        val m = SelectionMask(10, 10)
        m.fillRect(2, 3, 4, 2)
        assertEquals(8, m.countSelected())
        assertEquals(255, m[2, 3])
        assertEquals(0, m[1, 3])
        assertEquals(IntRect(2, 3, 4, 2), m.boundingBox())
    }

    @Test
    fun ellipseContainsCentreButNotCorners() {
        val m = SelectionMask(21, 21)
        m.fillEllipse(10f, 10f, 6f, 4f)
        assertEquals(255, m[10, 10])
        assertEquals(0, m[0, 0])
        assertEquals(0, m[10, 2]) // above the ellipse (radiusY 4 reaches y>=6)
        assertEquals(255, m[15, 10]) // inside radiusX
        assertEquals(0, m[17, 10])
    }

    @Test
    fun polygonLassoFillsTriangleInterior() {
        val m = SelectionMask(12, 12)
        m.fillPolygon(listOf(Vec2(1f, 10f), Vec2(10f, 10f), Vec2(5f, 1f)))
        assertEquals(255, m[5, 9]) // low centre is inside
        assertEquals(0, m[1, 1]) // top-left is outside
        assertEquals(0, m[10, 1])
        assertTrue(m.countSelected() > 20)
    }

    @Test
    fun invertSwapsEmptyAndFull() {
        val m = SelectionMask(4, 4)
        m.invert()
        assertEquals(16, m.countSelected())
        m.invert()
        assertTrue(m.isEmpty)
        assertNull(m.boundingBox())
    }

    @Test
    fun featherSoftensASinglePixelAndConservesMass() {
        val m = SelectionMask(11, 11)
        m[5, 5] = 255
        m.feather(1)
        val centre = m[5, 5]
        assertTrue("centre should soften below 255, was $centre", centre in 1..254)
        assertTrue("neighbour should gain coverage", m[5, 4] > 0 && m[4, 5] > 0)
        var total = 0
        for (y in 0 until 11) for (x in 0 until 11) total += m[x, y]
        // Box blur away from the edges conserves total coverage (up to rounding).
        assertTrue("mass $total should stay near 255", total in 240..270)
    }

    @Test
    fun featherZeroRadiusIsNoOp() {
        val m = SelectionMask(5, 5)
        m[2, 2] = 200
        m.feather(0)
        assertEquals(200, m[2, 2])
    }

    @Test
    fun expandAndContractMorphTheCoreRegion() {
        val m = SelectionMask(15, 15)
        m.fillRect(5, 5, 5, 5)
        m.expand(2)
        assertEquals(9 * 9, m.countSelected())
        m.contract(2)
        assertEquals(5 * 5, m.countSelected())
        m.contract(3)
        assertEquals(0, m.countSelected()) // contracted past nothing
    }

    @Test
    fun wandSelectsContiguousColourRegionOnly() {
        // Left half white, right half black, in a 10x6 canvas.
        val px = IntArray(10 * 6) { i -> if (i % 10 < 5) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        val m = SelectionMask.fromColorRegion(px, 10, 6, 1, 1, tolerance = 0)
        assertEquals(5 * 6, m.countSelected())
        assertEquals(0, m[9, 3])
        val empty = SelectionMask.fromColorRegion(px, 10, 6, -1, 0)
        assertTrue(empty.isEmpty)
    }
}
