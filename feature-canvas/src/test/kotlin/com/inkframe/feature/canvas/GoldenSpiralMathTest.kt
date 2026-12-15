package com.inkframe.feature.canvas

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class GoldenSpiralMathTest {

    @Test
    fun goldenSpiralExpandsMonotonicallyWithClearSpacing() {
        val points = List(6) { idx ->
            GoldenSpiralMath.spiralOffset(index = idx, count = 6, startAngleDeg = 10f, clockwise = true)
        }
        val radii = points.map { (x, y) -> hypot(x.value.toDouble(), y.value.toDouble()) }
        for (i in 1 until radii.size) {
            assertTrue("Expected spiral radius to grow at index $i", radii[i] > radii[i - 1])
            val gap = hypot(
                (points[i].first.value - points[i - 1].first.value).toDouble(),
                (points[i].second.value - points[i - 1].second.value).toDouble(),
            )
            assertTrue("Adjacent spiral pucks must not overlap (gap=$gap)", gap >= 44.0)
        }
    }

    @Test
    fun fluidMeshRadiusStaysWithinSmoothWaveBounds() {
        val base = 100f
        for (step in 0..10) {
            val t = step / 10f
            val r = GoldenSpiralMath.fluidMeshRadius(base, angleRad = 1.2f, progress = t)
            assertTrue("Fluid mesh radius out of bounds: $r", r in 80f..120f)
        }
    }
}
