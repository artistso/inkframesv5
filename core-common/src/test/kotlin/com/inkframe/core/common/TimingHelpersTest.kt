package com.inkframe.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class TimingHelpersTest {

    @Test
    fun debounceWaitsForQuietButNeverPastTheCeiling() {
        val d = DebounceDeadline(quietMs = 3_000L, maxWaitMs = 20_000L)
        assertEquals(3_000L, d.request(1_000L))
        assertEquals(3_000L, d.request(3_000L))
        // Continuous edits: the ceiling is 21 000 ms, counted from the first request.
        assertEquals(1_000L, d.request(20_000L))
        assertEquals(0L, d.request(25_000L))
        d.served()
        assertEquals(3_000L, d.request(26_000L))
    }

    @Test
    fun percentileUsesNearestRankOverRecentSamples() {
        val w = SampleWindow(capacity = 100)
        assertEquals(0L, w.percentile(95))
        for (v in 1L..100L) w.add(v)
        assertEquals(50L, w.percentile(50))
        assertEquals(95L, w.percentile(95))
        assertEquals(100L, w.percentile(100))
        for (v in 1L..100L) w.add(7L) // older samples age out
        assertEquals(7L, w.percentile(100))
        assertEquals(100, w.count)
    }
}
