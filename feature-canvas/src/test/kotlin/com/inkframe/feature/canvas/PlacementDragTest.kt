package com.inkframe.feature.canvas

import com.inkframe.core.common.IntRect
import com.inkframe.core.common.Vec2
import com.inkframe.core.common.ViewportTransform
import com.inkframe.engine.gl.CelPlacement
import org.junit.Assert.*
import org.junit.Test

class PlacementDragTest {
    private val original = CelPlacement(19, IntRect(100, 100, 100, 60))

    @Test fun fastDragEqualsCoalescedDragWithoutCumulativeRounding() {
        val grab = PlacementDrag(7, Vec2(122f, 121f), original, Grip.MOVE)
        repeat(500) { grab.at(Vec2(122f + it / 4f, 121f + it / 3f)) }
        val release = grab.at(Vec2(322.23f, 371.6f))
        assertEquals(original.copy(dx = 200f, dy = 251f), release)
        assertEquals(original, grab.at(grab.start))
        assertEquals(19L, release.surfaceId)
        assertEquals(IntRect(100, 100, 300, 311), release.dirtyRect(512, 512))
    }

    @Test fun rotationAndScalingUseFixedSelectionCenter() {
        val start = original.center + Vec2(10f, 0f)
        val spin = PlacementDrag(1, start, original, Grip.ROTATE)
        val rotated = spin.at(original.center + Vec2(0f, 10f))
        assertEquals(180f, rotated.position(0f, 0f).x, .01f)
        assertEquals(80f, rotated.position(0f, 0f).y, .01f)
        val scale = PlacementDrag(1, start, rotated, Grip.SCALE)
        assertEquals(2f, scale.at(original.center + Vec2(0f, 20f)).scale, .01f)
        assertEquals(original.center, rotated.center)
    }

    @Test fun snappingCanBeDisabledUnderRotatedZoom() {
        val view = ViewportTransform(0f, 2f, 200f, 100f)
        val grab = PlacementDrag(0, view.viewToCanvas(Vec2(0f, 400f)), original.copy(pixel = false), Grip.MOVE)
        val placement = grab.at(view.viewToCanvas(Vec2(5f, 402.5f)))
        assertEquals(1.25f, placement.dx)
        assertEquals(-2.5f, placement.dy)
        assertFalse(placement.clips(512,512))
        assertTrue(placement.copy(dx = 313f).clips(512,512))
    }

    @Test fun marqueeIsClampedInEitherDirection() {
        val grab = PlacementDrag(0, Vec2(125f, 56f), original, Grip.BOX)
        assertEquals(IntRect(0, 56, 125, 456), grab.rectangle(Vec2(-5f, 750f), 512, 512))
        assertNull(grab.rectangle(grab.start, 512, 512))
    }

    @Test fun centerOfTinyDrawingStillMoves() {
        val tiny = CelPlacement(10, IntRect(10, 10, 1, 1))
        assertEquals(Grip.MOVE, tiny.gripAt(tiny.center, 1f))
        assertEquals(Grip.SCALE, original.gripAt(original.position(1f, 0f), 1f))
        assertEquals(Grip.ROTATE, original.gripAt(original.rotationGrip(30f), 1f))
    }

    @Test fun portraitTabletAndShortLandscapeKeepPaperClearOfRail() {
        for ((w,h) in listOf(360 to 800, 800 to 1280, 1280 to 800, 720 to 360, 640 to 360)) {
            for (aspect in listOf(1f, 16f / 9, 9f / 16)) {
                val layout = WorkspaceLayout(w.toFloat(), h.toFloat(), aspect, false, true)
                assertEquals(aspect, layout.paperW / layout.paperH, .001f)
                assertTrue(layout.top + layout.paperH + 28 < layout.railY)
                assertTrue(layout.paperW + 28 <= w)
                assertTrue(layout.railY + 48 <= h - layout.shelfHeight)
            }
        }
    }

    @Test fun dockingRespectsEdgesWithoutMovingInteriorPositions() {
        assertEquals(10f, snapToEdge(21f, 10f, 300f, 12f))
        assertEquals(300f, snapToEdge(293f, 10f, 300f, 12f))
        assertEquals(136f, snapToEdge(136f, 10f, 300f, 12f))
    }
}
