package com.inkframe.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class SymmetryAndGuidesTest {

    private val centre = Vec2(50f, 40f)

    @Test
    fun verticalMirrorReflectsAcrossCentreAxis() {
        val copies = Symmetry.transformedPoints(
            listOf(Vec2(60f, 40f), Vec2(70f, 30f)),
            SymmetryMode.VERTICAL,
            centre,
        )
        assertEquals(2, copies.size)
        assertEquals(Vec2(40f, 40f), copies[1][0])
        assertEquals(Vec2(30f, 30f), copies[1][1])
    }

    @Test
    fun quadProducesFourCopiesIncludingOriginal() {
        val copies = Symmetry.transformedPoints(listOf(Vec2(60f, 30f)), SymmetryMode.QUAD, centre)
        assertEquals(4, copies.size)
        assertEquals(Vec2(60f, 30f), copies[0][0])
        assertEquals(Vec2(40f, 30f), copies[1][0])
        assertEquals(Vec2(60f, 50f), copies[2][0])
        assertEquals(Vec2(40f, 50f), copies[3][0])
    }

    @Test
    fun radialCopiesRotateEvenlyAndClamp() {
        val copies = Symmetry.transformedPoints(
            listOf(Vec2(60f, 40f)),
            SymmetryMode.RADIAL,
            centre,
            radialCopies = 4,
        )
        assertEquals(4, copies.size)
        // 90° about (50,40): (60,40) -> (50,50) in y-down canvas space.
        val quarter = copies[1][0]
        assertEquals(50f, quarter.x, 1e-3f)
        assertEquals(50f, quarter.y, 1e-3f)
        val clamped = Symmetry.transformedPoints(
            listOf(Vec2(60f, 40f)), SymmetryMode.RADIAL, centre, radialCopies = 1000,
        )
        assertEquals(Symmetry.MAX_RADIAL_COPIES, clamped.size)
    }

    @Test
    fun angleSnappingPullsNearMultiplesOnly() {
        assertEquals(45f, Symmetry.snapAngleDeg(44f), 1e-4f)
        // 53° is 7° from 60°: outside a tighter 5° tolerance, so it stays put.
        assertEquals(53f, Symmetry.snapAngleDeg(53f, toleranceDeg = 5f), 1e-4f)
        assertEquals(90f, Symmetry.snapAngleDeg(97f), 1e-4f)
        assertEquals(12f, Symmetry.snapAngleDeg(12f, snapDeg = 0f), 1e-4f)
    }

    @Test
    fun squareGridCountsInteriorLinesOnly() {
        val lines = Guides.squareGrid(100, 80, 25)
        assertEquals(6, lines.size) // x = 25,50,75 and y = 25,50,75
        assertTrue(Guides.squareGrid(100, 80, 0).isEmpty())
    }

    @Test
    fun isometricSegmentsStayInsideCanvasAtThirtyDegrees() {
        val lines = Guides.isometric(200, 160, 20)
        assertTrue(lines.isNotEmpty())
        for (seg in lines) {
            for (p in listOf(seg.a, seg.b)) {
                assertTrue(p.x in -0.01f..200.01f && p.y in -0.01f..160.01f)
            }
        }
        // At least one segment runs at the ±30° isometric angle (slope ≈ tan30°).
        val slanted = lines.any { seg ->
            val dx = seg.b.x - seg.a.x
            val dy = seg.b.y - seg.a.y
            abs(dx) > 1f && abs(abs(dy / dx) - 0.57735f) < 0.01f
        }
        assertTrue("expected a ±30° isometric family", slanted)
    }

    @Test
    fun perspectiveFanRaysMeetBottomEdge() {
        val rays = Guides.perspectiveFan(Vec2(100f, 60f), 200, 160, 5)
        assertEquals(5, rays.size)
        for (ray in rays) {
            assertEquals(Vec2(100f, 60f), ray.a)
            assertEquals(160f, ray.b.y, 1e-3f)
        }
        assertEquals(100f, rays[2].b.x, 1e-3f) // middle ray is centred
    }

    @Test
    fun fisheyePointsLieOnTheirCircles() {
        val arcs = Guides.fisheyeArcs(Vec2(50f, 50f), listOf(10f, 25f), segmentsPerArc = 36)
        assertEquals(2, arcs.size)
        for ((i, arc) in arcs.withIndex()) {
            val radius = listOf(10f, 25f)[i]
            for (p in arc) {
                assertEquals(radius, hypot(p.x - 50f, p.y - 50f), 1e-3f)
            }
        }
    }

    @Test
    fun clipSegmentHandlesInsideOutsideAndCrossing() {
        val inside = Guides.clipSegmentToRect(Vec2(10f, 10f), Vec2(20f, 20f), 100f, 100f)
        assertEquals(Vec2(10f, 10f), inside?.a)
        assertEquals(Vec2(20f, 20f), inside?.b)
        assertNull(Guides.clipSegmentToRect(Vec2(-10f, -10f), Vec2(-5f, -5f), 100f, 100f))
        val crossing = Guides.clipSegmentToRect(Vec2(-50f, 50f), Vec2(150f, 50f), 100f, 100f)
        assertEquals(Vec2(0f, 50f), crossing?.a)
        assertEquals(Vec2(100f, 50f), crossing?.b)
    }
}
