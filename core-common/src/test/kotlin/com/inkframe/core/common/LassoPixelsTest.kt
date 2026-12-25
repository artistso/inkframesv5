package com.inkframe.core.common

import org.junit.Assert.*
import org.junit.Test

class LassoPixelsTest {
    private val path = listOf(Vec2(2f,2f), Vec2(6f,2f), Vec2(6f,6f), Vec2(2f,6f))

    // Adapted from the polygon interior test in PR #196.
    @Test fun triangleMovesOnlyInsidePixels() {
        val pixels = IntArray(144) { -1 }
        val m = LassoPixels(12,12,pixels,listOf(Vec2(1f,10f), Vec2(10f,10f), Vec2(5f,1f)))
        val out = IntArray(144)
        assertTrue(m.render(m.home.drag(-1, Vec2(0f,-1f),12,12), out))
        assertEquals(0, out[9*12+5])
        assertEquals(-1, out[1*12+1])
        assertEquals(-1, out[1*12+10])
        assertTrue(pixels.all { it == -1 })
    }

    @Test fun invalidCoordinatesDimensionsAndQuadsAreRejected() {
        for (x in listOf(Float.NaN, Float.POSITIVE_INFINITY, -1f, 13f)) {
            assertTrue(runCatching { LassoPixels(12,12,IntArray(144),path + Vec2(x,0f)) }.isFailure)
        }
        assertTrue(runCatching { LassoPixels(Int.MAX_VALUE,3,IntArray(2),path) }.isFailure)
        assertTrue(runCatching { LassoPixels(12,12,IntArray(144),path) }.isFailure)
        val q = WarpQuad(path[0],path[1],path[2],path[3])
        assertFalse(q.copy(tl=q.br).valid(12,12))
        assertFalse(q.copy(tr=q.br,br=q.tr).valid(12,12))
        assertFalse(q.copy(tr=Vec2(Float.NaN,1f)).valid(12,12))
        assertFalse(q.copy(bl=Vec2(-1f,5f)).valid(12,12))
        assertFalse(q.copy(br=Vec2(3f,3f)).valid(12,12))
        assertFalse(q.copy(br=Vec2(6f,2.001f)).valid(12,12))
    }

    @Test fun projectiveCentreFollowsDiagonalIntersectionAndInverseSamplesSource() {
        val a = IntArray(144) { i -> 0xff000000.toInt() or i }
        val input = LassoPixels(12,12,a,path)
        val q = WarpQuad(Vec2(3f,1f),Vec2(7f,1f),Vec2(9f,10f),Vec2(1f,10f))
        val centre = QuadMapping(q).map(.5f,.5f)
        assertEquals(5f, centre.x,.001f)
        assertEquals(4f, centre.y,.001f)
        val out = IntArray(144)
        assertTrue(input.render(q,out))
        assertEquals(a[4*12+4], out[4*12+5])
        assertEquals(a[5*12+5], out[9*12+8])
        assertEquals(a[0],out[0])
        assertFalse(input.render(input.home,out))
        assertArrayEquals(a,out)
    }

    @Test fun eachCornerMovesIndependentlyAndTranslationKeepsAllPixelsInside() {
        val q = WarpQuad(path[0],path[1],path[2],path[3])
        for (i in 0..3) {
            val next = q.drag(i, Vec2(1f,1f),12,12)
            assertTrue(next.valid(12,12))
            assertEquals(listOf(i), (0..3).filter { next.points[it] != q.points[it] })
        }
        val p = q.drag(-1,Vec2(100f,-999f),12,12)
        assertEquals(Vec2(12f,0f),p.tr)
        assertEquals(Vec2(8f,4f),p.bl)
    }

    @Test fun partialAlphaOverUnselectedInkAndNoPreviewAccumulation() {
        val a = IntArray(144)
        a[3*12+3] = 0x80ff0000.toInt()
        a[3*12+8] = 0x800000ff.toInt()
        val input = LassoPixels(12,12,a,path)
        val out = IntArray(144)
        repeat(3) { assertTrue(input.render(input.home.drag(-1,Vec2(5f,0f),12,12),out)) }
        assertEquals(0, out[3*12+3])
        assertEquals(0xc0aa0055.toInt(), out[3*12+8])
        assertTrue(input.render(input.home.drag(-1,Vec2(1f,0f),12,12),out))
        assertEquals(a[3*12+3],out[3*12+4])
        assertEquals(a[3*12+8],out[3*12+8])
    }

    @Test fun circleCannotHideMovedInkOrOverwriteHiddenPixels() {
        val src = IntArray(144)
        src[0] = -1
        src[26] = 0x80ff0000.toInt()
        val pixels = LassoPixels(12,12,src,path,true)
        val q = pixels.home.drag(-1,Vec2(-2f,-2f),12,12)
        assertTrue(runCatching { pixels.render(q,IntArray(144)) }.isFailure)
        assertEquals(-1,src[0])
        assertEquals(0x80ff0000.toInt(),src[26])
    }

    @Test fun circleDoesNotPickUpHiddenCorners() {
        val a = IntArray(144)
        a[0] = -1
        a[3*12+3] = 0xff000055.toInt()
        val input = LassoPixels(12,12,a,listOf(Vec2(0f,0f), Vec2(6f,0f), Vec2(6f,6f), Vec2(0f,6f)),true)
        val out = IntArray(144)
        input.render(input.home.drag(-1,Vec2(2f,0f),12,12),out)
        assertEquals(-1,out[0])
        assertEquals(0,out[2])
        assertEquals(a[39],out[41])
    }
}
