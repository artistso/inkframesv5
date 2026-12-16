package com.inkframe.feature.canvas

import org.junit.Assert.*
import org.junit.Test

class FrameInteractionTest {
    @Test fun everyFrameIsReachableIncludingThePartialLastPage() {
        for (capacity in 1..120) {
            for (current in 0..120) {
                val first = firstVisibleFrame(current, capacity)
                assertTrue(current - first in 0 until capacity)
                assertEquals(first, firstVisibleFrame(first, capacity))
            }
        }
    }

    @Test fun dropNeverIndexesPastVisibleSlots() {
        val points = List(120) { FramePoint(it * 34f, 0f) }
        assertEquals(19, frameTarget(points, 121, 19 * 34f, 0f, 17f))
        assertEquals(-1, frameTarget(points, 121, 60f, 200f, 17f))
        assertEquals(-1, frameTarget(points, 1, 34f, 0f, 17f))
        assertEquals(0, frameTarget(points, 1, 0f, 0f, 17f))
    }

    @Test fun heldFrame19SpansTwoTicksAndEndsAtFrame20() {
        val track = FrameTrack(List(121) { if (it == 18) 2 else 1 })
        assertEquals(18, track.frameAt(18f, 122f))
        assertEquals(18, track.frameAt(19.99f, 122f))
        assertEquals(19, track.frameAt(20f, 122f))
        assertEquals(0, track.frameAt(-20f, 122f))
        assertEquals(120, track.frameAt(150f, 122f))
    }

    @Test fun subpixelWidthsAndResizingPreserveCenters() {
        val track = FrameTrack(List(121) { it % 8 + 1 })
        for (width in listOf(43f, 211f, 650f)) for (i in 0..120) {
            val center = (track.fraction(i) + track.fraction(i + 1)) * width / 2
            assertEquals(i, track.frameAt(center, width))
        }
        assertEquals(0, FrameTrack(listOf(1)).frameAt(0f, 0f))
    }
}
