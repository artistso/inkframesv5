package com.inkframe.core.model

import com.inkframe.core.common.Vec2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class QuickShapeFitterTest {

    @Test
    fun straightStrokeFitsALine() {
        val pts = (0..20).map { i -> Vec2(i * 5f, 20f + (i % 2) * 0.6f) }
        val fit = QuickShapeFitter.recognize(pts, tolerancePx = 4f)
        assertTrue("expected Line, got ${fit.shape}", fit.shape is QuickShape.Line)
        assertTrue(fit.rmsErrorPx < 1f)
    }

    @Test
    fun roundStrokeFitsAnArc() {
        val pts = (0..24).map { i ->
            val a = 2.0 * PI * i / 24.0
            Vec2(100f + 50f * cos(a).toFloat(), 100f + 50f * sin(a).toFloat())
        }
        val fit = QuickShapeFitter.recognize(pts, tolerancePx = 4f)
        val arc = fit.shape as? QuickShape.Arc
        assertTrue("expected Arc, got ${fit.shape}", arc != null)
        assertEquals(100f, arc!!.center.x, 2f)
        assertEquals(100f, arc.center.y, 2f)
        assertEquals(50f, arc.radius, 2f)
    }

    @Test
    fun ovalStrokeFitsAnEllipseOrArc() {
        val pts = (0..32).map { i ->
            val a = 2.0 * PI * i / 32.0
            Vec2(120f + 60f * cos(a).toFloat(), 90f + 28f * sin(a).toFloat())
        }
        val fit = QuickShapeFitter.recognize(pts, tolerancePx = 3f)
        assertTrue(
            "expected Ellipse, got ${fit.shape} (rms ${fit.rmsErrorPx})",
            fit.shape is QuickShape.Ellipse,
        )
        val ellipse = fit.shape as QuickShape.Ellipse
        assertEquals(60f, ellipse.radiusX, 3f)
        assertEquals(28f, ellipse.radiusY, 3f)
    }

    @Test
    fun boxyStrokeFitsARectangle() {
        val pts = ArrayList<Vec2>()
        for (i in 0..10) pts += Vec2(20f + i * 6f, 20f)
        for (i in 1..10) pts += Vec2(80f, 20f + i * 4f)
        for (i in 1..10) pts += Vec2(80f - i * 6f, 60f)
        for (i in 1..9) pts += Vec2(20f, 60f - i * 4f)
        val fit = QuickShapeFitter.recognize(pts, tolerancePx = 3f)
        assertTrue("expected Rect, got ${fit.shape} (rms ${fit.rmsErrorPx})", fit.shape is QuickShape.Rect)
    }

    @Test
    fun triangularStrokeFitsATriangle() {
        val pts = ArrayList<Vec2>()
        val corners = listOf(Vec2(20f, 80f), Vec2(80f, 80f), Vec2(50f, 20f))
        for (edge in 0..2) {
            val from = corners[edge]
            val to = corners[(edge + 1) % 3]
            for (i in 0..12) {
                val t = i / 12f
                pts += Vec2(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)
            }
        }
        val fit = QuickShapeFitter.recognize(pts, tolerancePx = 3f)
        assertTrue(
            "expected Triangle, got ${fit.shape} (rms ${fit.rmsErrorPx})",
            fit.shape is QuickShape.Triangle,
        )
    }

    @Test
    fun scribbleFallsBackToSimplifiedPolyline() {
        val pts = listOf(
            Vec2(0f, 50f), Vec2(30f, 10f), Vec2(60f, 90f),
            Vec2(90f, 20f), Vec2(120f, 70f), Vec2(150f, 30f),
        )
        val fit = QuickShapeFitter.recognize(pts, tolerancePx = 2f)
        assertTrue(fit.shape is QuickShape.Polyline)
        val line = fit.shape as QuickShape.Polyline
        assertTrue(line.points.size >= 3)
        assertEquals(pts.first(), line.points.first())
        assertEquals(pts.last(), line.points.last())
    }

    @Test
    fun pointOnShapeWalksFittedGeometry() {
        val start = QuickShapeFitter.pointOnShape(QuickShape.Line(Vec2(0f, 0f), Vec2(10f, 20f)), 0f)
        val end = QuickShapeFitter.pointOnShape(QuickShape.Line(Vec2(0f, 0f), Vec2(10f, 20f)), 1f)
        assertEquals(Vec2(0f, 0f), start)
        assertEquals(Vec2(10f, 20f), end)
        val rectEnd = QuickShapeFitter.pointOnShape(
            QuickShape.Rect(Vec2(0f, 0f), 10f, 10f), 1f,
        )
        assertEquals(Vec2(0f, 0f), rectEnd) // closed perimeter returns to origin
    }
}
