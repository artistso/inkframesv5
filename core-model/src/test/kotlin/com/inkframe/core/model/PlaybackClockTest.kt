package com.inkframe.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackClockTest {
    private val ms = 1_000_000L

    /** Sleeps exactly as told, then spends [workMs] rendering, and counts ticks in [seconds]. */
    private fun play(fps: Int, workMs: Long, seconds: Int): Int {
        var now = 5_000L * ms
        val end = now + seconds * 1_000L * ms
        val clock = PlaybackClock(fps, now)
        var ticks = 0
        while (true) {
            now += clock.delayMs(now) * ms
            if (now > end) return ticks
            ticks += clock.takeDueTicks(now)
            now += workMs * ms
        }
    }

    @Test
    fun frameRateHoldsWithRenderCostAndFractionalFrameTimes() {
        for (fps in listOf(12, 24, 30, 60)) {
            assertEquals("$fps fps", (fps * 10).toDouble(), play(fps, workMs = 5, seconds = 10).toDouble(), 1.0)
        }
    }

    @Test
    fun slowRenderingSkipsTicksInsteadOfSlowingDown() {
        assertEquals(240.0, play(fps = 24, workMs = 70, seconds = 10).toDouble(), 2.0)
    }

    @Test
    fun aLongStallRestartsTheScheduleInsteadOfRacing() {
        val clock = PlaybackClock(24, startNs = 0L)
        val stall = 60_000L * ms
        assertEquals(PlaybackClock.MAX_CATCH_UP_TICKS, clock.takeDueTicks(stall))
        assertEquals(0, clock.takeDueTicks(stall))
        assertTrue(clock.delayMs(stall) in 1L..42L)
    }

    @Test
    fun nothingIsDueBeforeTheFirstFrameTime() {
        val clock = PlaybackClock(10, startNs = 0L)
        assertEquals(100L, clock.delayMs(0L))
        assertEquals(0, clock.takeDueTicks(99L * ms))
        assertEquals(1, clock.takeDueTicks(100L * ms))
    }
}
