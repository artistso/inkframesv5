package com.inkframe.feature.canvas

import androidx.compose.ui.unit.dp
import com.inkframe.core.common.Vec2
import kotlin.math.hypot
import org.junit.Assert.*
import org.junit.Test

class CirclePaperTest {
    @Test fun fitIsCenteredAndIsotropicAcrossProjectsAndOrientations() {
        for ((w, h) in listOf(512f to 512f, 1024f to 768f, 720f to 1280f, 1280f to 720f)) {
            val circle = CirclePaper(w, h)
            val docCenter = Vec2(w / 2, h / 2)
            val radius = minOf(w, h) / 2
            for ((vw, vh) in listOf(400f to 400f, 450f to 700f, 900f to 450f)) {
                val view = circle.fit(vw, vh)
                val center = Vec2(vw / 2, vh / 2)
                assertEquals(0f, view.canvasToView(docCenter).distanceTo(center), .001f)
                for (unit in listOf(Vec2(1f, 0f), Vec2(0f, -1f), Vec2(-.6f, .8f))) {
                    val edge = view.canvasToView(docCenter + unit * radius)
                    assertEquals(minOf(vw, vh) / 2, center.distanceTo(edge), .001f)
                    val moved = view.pan(71f, -10f)
                    val delta = Vec2(71f, -10f)
                    assertTrue(circle.contains(moved.viewToCanvas(edge + delta - unit)))
                    assertFalse(circle.contains(moved.viewToCanvas(edge + delta + unit)))
                }
            }
        }
    }

    @Test fun visibleInkAreaIsInscribedNotStretchedAcrossTheDocument() {
        val circle = CirclePaper(1280f, 720f)
        assertFalse(circle.contains(Vec2(160f, 360f)))
        assertFalse(circle.contains(Vec2(1120f, 360f)))
        assertTrue(circle.contains(Vec2(280f, 360f)))
        assertTrue(circle.contains(Vec2(1000f, 360f)))
        assertTrue(circle.contains(Vec2(640f, 720f)))
    }

    @Test fun fastObliqueExitStaysOnPenSegmentWithoutHookingTowardTheCenter() {
        val circle = CirclePaper(1024f, 768f)
        val a = Vec2(512f, 192f)
        val expected = Vec2(512f + kotlin.math.sqrt(384f * 384f - 192f * 192f), 192f)
        val direct = circle.exit(a, Vec2(3500f, 192f))
        val last = circle.exit(Vec2(836f, 192f), Vec2(850f, 192f))
        assertEquals(0f, expected.distanceTo(direct), .001f)
        assertEquals(0f, expected.distanceTo(last), .001f)
        assertEquals(Vec2(896f, 384f), circle.exit(Vec2(896f, 384f), Vec2(1000f, 384f)))
    }

    @Test fun frameMarkersFollowRoundPaperOnAnOblongStage() {
        for ((w, h) in listOf(520 to 850, 920 to 640, 512 to 512)) {
            repeat(48) { i ->
                val (x, y) = betaPerimeterPoint(i, 48, w.dp, h.dp, true)
                assertEquals(minOf(w, h) / 2f, hypot(x.value - w / 2f, y.value - h / 2f), .001f)
            }
        }
    }
}
