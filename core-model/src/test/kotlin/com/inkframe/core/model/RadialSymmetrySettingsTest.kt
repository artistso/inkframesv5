package com.inkframe.core.model

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.hypot

class RadialSymmetrySettingsTest {

    @Test
    fun clampsSegmentsToSupportedRange() {
        assertEquals(2, RadialSymmetrySettings(segments = 0).clampedSegments)
        assertEquals(2, RadialSymmetrySettings(segments = 1).clampedSegments)
        assertEquals(6, RadialSymmetrySettings(segments = 6).clampedSegments)
        assertEquals(12, RadialSymmetrySettings(segments = 12).clampedSegments)
        assertEquals(32, RadialSymmetrySettings(segments = 99).clampedSegments)
    }

    @Test
    fun radialPointsGenerateArbitrarySegmentCountsPreservingRadius() {
        val pts6 = RadialSymmetrySettings.radialPoints(100f, 100f, 150f, 100f, segments = 6)
        assertEquals(6, pts6.size)
        assertEquals(150f, pts6[0].first, 1e-3f)
        assertEquals(100f, pts6[0].second, 1e-3f)
        for ((x, y) in pts6) {
            assertEquals(50f, hypot(x - 100f, y - 100f), 1e-3f)
        }
        // Opposite point (index 3 of 6) should be (50, 100)
        assertEquals(50f, pts6[3].first, 1e-3f)
        assertEquals(100f, pts6[3].second, 1e-3f)

        val pts5 = RadialSymmetrySettings.radialPoints(0f, 0f, 10f, 0f, segments = 5)
        assertEquals(5, pts5.size)
        for ((x, y) in pts5) {
            assertEquals(10f, hypot(x, y), 1e-3f)
        }
    }
}
