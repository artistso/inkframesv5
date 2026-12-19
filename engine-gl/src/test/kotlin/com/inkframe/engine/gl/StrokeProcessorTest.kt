package com.inkframe.engine.gl

import com.inkframe.core.common.Vec2
import com.inkframe.core.model.Brush
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class StrokeProcessorTest {

    private fun brush() = Brush(
        id = "t", name = "Test",
        sizePx = 20f, minSizePx = 20f, spacing = 0.1f,
        pressureToSize = false, smoothing = 0f,
    )

    private fun sample(x: Float, y: Float, t: Long = 0L) = InputSample(Vec2(x, y), 0.8f, t)

    @Test
    fun singleTap_producesOneDab() {
        val sp = StrokeProcessor(brush())
        val dabs = sp.add(sample(50f, 50f)) + sp.finish()
        assertEquals(1, dabs.size)
        assertEquals(50f, dabs[0].center.x, 0.5f)
        assertEquals(50f, dabs[0].center.y, 0.5f)
    }

    @Test
    fun straightLine_producesEvenlySpacedDabs() {
        val sp = StrokeProcessor(brush())
        val all = ArrayList<Dab>()
        for (i in 0..30) all += sp.add(sample(i * 10f, 0f, i * 8L))
        all += sp.finish()

        assertTrue("expected many dabs, got ${all.size}", all.size > 10)

        // Target spacing = spacing(0.1) * diameter(20) = 2px.
        val gaps = all.zipWithNext { a, b -> a.center.distanceTo(b.center) }
            .filter { it > 0.01f }
        val avg = gaps.average()
        assertTrue("avg gap $avg not close to 2px", avg in 1.0..3.5)
    }

    @Test
    fun finish_flushesTailToLastInputPoint() {
        val sp = StrokeProcessor(brush())
        val all = ArrayList<Dab>()
        for (i in 0..7) all += sp.add(sample(i * 13f, 0f, i * 8L))
        all += sp.finish()

        val last = all.last().center
        assertEquals(91f, last.x, 1.25f)
        assertEquals(0f, last.y, 0.5f)
    }

    @Test
    fun finish_flushesTailWhenPenUpRepeatsPreviousPosition() {
        val sp = StrokeProcessor(brush())
        val all = ArrayList<Dab>()
        all += sp.add(sample(0f, 0f, 0L))
        all += sp.add(sample(20f, 0f, 8L))
        all += sp.add(sample(20f, 0f, 16L))
        all += sp.finish()

        val last = all.last().center
        assertEquals(20f, last.x, 0.5f)
        assertEquals(0f, last.y, 0.5f)
    }

    @Test
    fun horizontalStroke_dabsCarryForwardRotation() {
        val sp = StrokeProcessor(brush())
        val all = ArrayList<Dab>()
        for (i in 0..12) all += sp.add(sample(i * 10f, 0f, i * 8L))
        all += sp.finish()

        val rotated = all.drop(1).filter { abs(it.rotationRad) < 0.25f }
        assertTrue("expected horizontal dab rotations", rotated.size >= all.size / 2)
    }

    @Test
    fun dabSize_followsBrushDiameter() {
        val sp = StrokeProcessor(brush())
        val all = ArrayList<Dab>()
        for (i in 0..10) all += sp.add(sample(i * 10f, 0f))
        all += sp.finish()
        all.forEach { assertEquals(20f, it.size, 1e-3f) }
    }

    @Test
    fun reset_clearsState() {
        val sp = StrokeProcessor(brush())
        for (i in 0..10) sp.add(sample(i * 10f, 0f))
        sp.reset()
        val dabs = sp.add(sample(5f, 5f)) + sp.finish()
        assertEquals(1, dabs.size)
    }

    @Test
    fun smoothing_keepsDabsNearInputPath() {
        val smoothBrush = brush().copy(smoothing = 0.5f)
        val sp = StrokeProcessor(smoothBrush)
        val all = ArrayList<Dab>()
        for (i in 0..30) all += sp.add(sample(i * 10f, 0f, i * 8L))
        all += sp.finish()
        // All dabs should remain on/near the horizontal line (y ~ 0).
        all.forEach { assertTrue("dab strayed: ${it.center.y}", abs(it.center.y) < 5f) }
    }

    @Test
    fun tiltAndOrientation_broadenAndRotateDabs() {
        val sp = StrokeProcessor(brush())
        val tilted = sp.add(
            InputSample(
                pos = Vec2(10f, 10f),
                pressure = 1f,
                timeMs = 0L,
                tiltRad = 0.8f,
                orientationRad = 1.2f,
            ),
        )
        assertEquals(1, tilted.size)
        assertTrue("expected tilted dab wider than base 20px", tilted[0].size > 25f)
        assertEquals(1.2f, tilted[0].rotationRad, 1e-3f)
    }

    @Test
    fun quickBendPaintsTheFirstLegBeforeLift() {
        val sp = StrokeProcessor(brush())
        sp.add(sample(0f, 0f))
        sp.add(sample(40f, 0f))
        val firstLeg = sp.add(sample(40f, 40f))
        assertTrue(firstLeg.any { it.center.x in 16f..24f && abs(it.center.y) < 5f })
        val last = sp.finish().last().center
        assertEquals(40f, last.x, 1f)
        assertEquals(40f, last.y, 1f)
    }

    @Test
    fun fastStrokeWithRepeatedLiftHasNoGapAfterInitialDab() {
        val sp = StrokeProcessor(brush())
        val dabs = sp.add(sample(0f, 0f)) + sp.add(sample(90f, 0f)) +
            sp.add(sample(90f, 0f)) + sp.finish()
        assertTrue(dabs.size > 40)
        assertTrue(dabs.zipWithNext().all { (a, b) -> a.center.distanceTo(b.center) < 2.1f })
    }
}
