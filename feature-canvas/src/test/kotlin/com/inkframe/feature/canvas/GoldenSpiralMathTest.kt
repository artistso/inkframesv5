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

    @Test
    fun spiralUnfurlRevolvesAlongCurveAndMatchesFinalOffsetAtOne() {
        val startAtZero = GoldenSpiralMath.spiralUnfurlOffset(index = 4, count = 6, progress = 0f, startAngleDeg = 10f)
        assertTrue(hypot(startAtZero.first.value.toDouble(), startAtZero.second.value.toDouble()) < 0.01)

        val mid = GoldenSpiralMath.spiralUnfurlOffset(index = 4, count = 6, progress = 0.5f, startAngleDeg = 10f)
        val end = GoldenSpiralMath.spiralUnfurlOffset(index = 4, count = 6, progress = 1f, startAngleDeg = 10f)
        val target = GoldenSpiralMath.spiralOffset(index = 4, count = 6, startAngleDeg = 10f)

        val midAngle = kotlin.math.atan2(mid.second.value.toDouble(), mid.first.value.toDouble())
        val endAngle = kotlin.math.atan2(end.second.value.toDouble(), end.first.value.toDouble())
        assertTrue("Expected puck to revolve in angle along spiral during unfurl", kotlin.math.abs(endAngle - midAngle) > 0.25)
        assertTrue(kotlin.math.abs(end.first.value - target.first.value) < 0.01f)
        assertTrue(kotlin.math.abs(end.second.value - target.second.value) < 0.01f)
    }

    @Test
    fun spiralScaleAndRotationTransformRadiiAndOrientation() {
        val base = GoldenSpiralMath.spiralOffset(index = 2, count = 5, startAngleDeg = 0f, spiralScale = 1f, spiralRotationDeg = 0f)
        val scaledRotated = GoldenSpiralMath.spiralOffset(index = 2, count = 5, startAngleDeg = 0f, spiralScale = 1.3f, spiralRotationDeg = 90f)
        val rBase = hypot(base.first.value.toDouble(), base.second.value.toDouble())
        val rScaled = hypot(scaledRotated.first.value.toDouble(), scaledRotated.second.value.toDouble())
        assertTrue("Expected scaled spiral radius > base", rScaled > rBase * 1.25)
    }
}
