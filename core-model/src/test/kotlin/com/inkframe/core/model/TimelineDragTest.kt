package com.inkframe.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineDragTest {

    // Cells 10 wide, 2 spacing -> pitch 12, strip starting at x=0.
    private val w = 10f
    private val gap = 2f

    @Test
    fun frameAt_mapsWithinCells() {
        assertEquals(0, TimelineDrag.frameAt(0f, 8, w, gap))
        assertEquals(0, TimelineDrag.frameAt(5f, 8, w, gap))   // inside cell 0
        assertEquals(1, TimelineDrag.frameAt(12f, 8, w, gap))  // start of cell 1
        assertEquals(2, TimelineDrag.frameAt(25f, 8, w, gap))  // inside cell 2 (24..34)
    }

    @Test
    fun frameAt_clampsOutOfRange() {
        assertEquals(0, TimelineDrag.frameAt(-50f, 8, w, gap))
        assertEquals(7, TimelineDrag.frameAt(9999f, 8, w, gap))
    }

    @Test
    fun frameAt_honoursStripStart() {
        // Strip offset by 100; x=106 is inside cell 0.
        assertEquals(0, TimelineDrag.frameAt(106f, 8, w, gap, stripStart = 100f))
        assertEquals(1, TimelineDrag.frameAt(112f, 8, w, gap, stripStart = 100f))
    }

    @Test
    fun resolveDrag_movesBetweenCells() {
        // cel exists at frame 1; drag from cell 1 (~x14) to cell 4 (~x50)
        val r = TimelineDrag.resolveDrag(14f, 50f, 8, w, gap) { it == 1 }
        assertEquals(TimelineDrag.DragResult(1, 4), r)
        assertTrue(r!!.isMove)
    }

    @Test
    fun resolveDrag_nullWhenSourceHasNoCel() {
        // No cel at the start cell -> null (caller treats as a tap/seek instead).
        val r = TimelineDrag.resolveDrag(14f, 50f, 8, w, gap) { false }
        assertNull(r)
    }

    @Test
    fun resolveDrag_sameCellIsNotAMove() {
        val r = TimelineDrag.resolveDrag(14f, 18f, 8, w, gap) { it == 1 }
        assertEquals(TimelineDrag.DragResult(1, 1), r)
        assertTrue(!r!!.isMove)
    }

    @Test
    fun resolveDrag_clampsDestinationToStrip() {
        // Drag far past the right edge clamps to last frame.
        val r = TimelineDrag.resolveDrag(14f, 9999f, 6, w, gap) { it == 1 }
        assertEquals(5, r!!.to)
    }

    @Test
    fun frameAt_singleFrameAlwaysZero() {
        assertEquals(0, TimelineDrag.frameAt(500f, 1, w, gap))
    }

    @Test(expected = IllegalArgumentException::class)
    fun frameAt_rejectsZeroFrameCount() {
        TimelineDrag.frameAt(0f, 0, w, gap)
    }

    @Test(expected = IllegalArgumentException::class)
    fun frameAt_rejectsNonPositiveCellWidth() {
        TimelineDrag.frameAt(0f, 8, 0f, gap)
    }

    @Test
    fun longProjectUsesVisibleSlotsAndAbsoluteFrameNumbers() {
        val start = TimelineDrag.windowStart(120, 121, 120)
        assertEquals(1, start)
        val board = TimelineDrag.DropTargets(List(120) { it * 20f to 0f }, 121, 18f)
        assertEquals(120, start + board.target(118, 20f, 0f)!!)
        assertNull(board.target(120, 0f, 0f))
        assertEquals(0, TimelineDrag.windowStart(35, 36, 120))
        assertEquals(120, TimelineDrag.windowStart(143, 250, 120))
    }

    @Test
    fun dropRejectsSourceEmptySlotTiesAndCanvasInterior() {
        val board = TimelineDrag.DropTargets(listOf(0f to 0f, 18f to 0f, 28f to 0f), 2, 20f)
        assertNull(board.target(0, 2f, 0f))
        assertNull(board.target(0, 9f, 0f))
        assertNull(board.target(0, 28f, 0f))
        assertNull(board.target(0, 18f, 40f))
        assertEquals(1, board.target(0, 17f, 2f))
        assertEquals(0, board.target(1, -18f, 0f))
    }

    @Test
    fun scrubRespectsHoldsSkipsRepeatsAndUsesLiveWidth() {
        val track = TimelineDrag.ScrubTrack(listOf(1, 3, 1))
        assertEquals(0, track.seek(-1f, 100f, 2))
        assertEquals(1, track.seek(20f, 100f, 0))
        assertNull(track.seek(79f, 100f, 1))
        assertEquals(2, track.seek(80f, 100f, 1))
        assertEquals(1, track.seek(80f, 200f, 2))
        assertEquals(2, track.seek(110f, 100f, 0))
        assertNull(track.seek(10f, 0f, 0))
        assertEquals(0.5f, track.center(1), 0.001f)
    }
}
