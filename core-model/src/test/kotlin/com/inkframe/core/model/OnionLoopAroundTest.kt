package com.inkframe.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnionLoopAroundTest {

    private fun settings(loopAround: Boolean) = OnionSkinSettings(
        enabled = true,
        framesBefore = 2,
        framesAfter = 1,
        loopAround = loopAround,
    )

    @Test
    fun withoutLoopAroundGhostsStopAtTimelineEnds() {
        val ghosts = OnionSkinPlanner.ghostFrames(0, 5, settings(loopAround = false))
        assertEquals(listOf(1), ghosts.map { it.frame })
    }

    @Test
    fun loopAroundWrapsPastGhostsFromClosingFrames() {
        val ghosts = OnionSkinPlanner.ghostFrames(0, 5, settings(loopAround = true))
        // Before: frames 4 (offset -1) and 3 (offset -2) wrap in; after: frame 1.
        assertEquals(setOf(4, 3, 1), ghosts.map { it.frame }.toSet())
        val past = ghosts.first { it.offset == -1 }
        assertEquals(4, past.frame)
        // Farthest-first ordering preserved.
        assertEquals(2, kotlin.math.abs(ghosts.first().offset))
    }

    @Test
    fun loopAroundWrapsFutureGhostsFromOpeningFrames() {
        val ghosts = OnionSkinPlanner.ghostFrames(4, 5, settings(loopAround = true))
        assertEquals(setOf(3, 2, 0), ghosts.map { it.frame }.toSet())
        assertTrue(ghosts.any { it.offset == 1 && it.frame == 0 })
    }

    @Test
    fun loopAroundNeverGhostsTheCurrentFrameItself() {
        val ghosts = OnionSkinPlanner.ghostFrames(2, 3, settings(loopAround = true))
        assertTrue(ghosts.none { it.frame == 2 })
        assertEquals(setOf(0, 1), ghosts.map { it.frame }.toSet())
    }
}
