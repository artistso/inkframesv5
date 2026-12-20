package com.inkframe.feature.canvas

import androidx.compose.ui.unit.dp
import com.inkframe.core.common.Vec2
import com.inkframe.core.common.ViewportTransform
import com.inkframe.core.model.TimelineDrag
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class PaperProjectionTest {
    private val safe = frameLimits(1280f, 800f, 172f, 760f, false, 1f)
    private val home = PaperArea(safe.cx, safe.cy, 512f, 512f)
    private val fit = home.fit(512f, 512f, false)

    private fun project(cam: ViewportTransform, circle: Boolean = false) =
        projectPaper(cam, home, safe, 512f, 512f, circle, 1f)

    private fun zoom(k: Float) =
        fit.preCompose(k, 0f, (1 - k) * home.cx, (1 - k) * home.cy)

    @Test fun timelineStopsButTheSheetKeepsGrowing() {
        for (circle in listOf(true, false)) {
            val a = project(zoom(4f), circle)
            val b = project(zoom(6f), circle)
            assertEquals(safe, a.board)
            assertEquals(a.board, b.board)
            assertEquals(a.paper.width * 1.5f, b.paper.width, .001f)
            assertTrue(a.pinned && b.pinned)
            assertEquals(284f, project(zoom(.5f), circle).board.width, .001f)
            assertEquals(home, project(fit, circle).paper)
            assertFalse(project(fit, circle).pinned)
        }
    }

    @Test fun onlyTheReachedEdgeStopsAndPanningBackUndocks() {
        val moved = project(fit.pan(375f, 0f))
        assertEquals(safe.right, moved.board.right, .001f)
        assertEquals(project(fit).board.left + 375f, moved.board.left, .001f)
        assertEquals(home.cx + 375f, moved.paper.cx, .001f)
        assertEquals(project(fit), project(fit.pan(375f, 0f).pan(-375f, 0f)))
    }

    @Test fun offCenterPinchKeepsDocumentPointUnderThePen() {
        val anchor = Vec2(home.cx - 61f, home.cy + 41f)
        val target = anchor + Vec2(107f, -33f)
        val x = Vec2(24f, 0f)
        val y = Vec2(0f, 72f)
        val next = fit.applyGesture(anchor - x, anchor + x, target - y, target + y)
        val pixel = fit.viewToCanvas(anchor)
        assertEquals(0f, next.canvasToView(pixel).distanceTo(target), .001f)
        assertEquals(0f, next.viewToCanvas(target).distanceTo(pixel), .001f)
        assertEquals(3f, project(next).zoom, .001f)
    }

    @Test fun resizePreservesZoomRotationAndPannedAnchor() {
        val old = ViewportTransform(0f, 2f, 111f, -34f)
        val after = PaperArea(400f, 700f, 370f, 370f)
        val expected = old.viewToCanvas(Vec2(home.cx, home.cy))
        val cam = old.reframe(home, after, 512f, 512f, false, true)
        assertEquals(0f, expected.distanceTo(cam.viewToCanvas(Vec2(after.cx, after.cy))), .001f)
        assertEquals(2f, cam.scale / after.fit(512f, 512f, true).scale, .001f)
        assertEquals(old.rotation, cam.rotation, .001f)
    }

    @Test fun circleIsRoundOnWideDocumentsAndFastExitsStopOnTheActualRim() {
        val view = home.fit(1024f, 768f, true)
        val mask = CirclePaper(1024f, 768f)
        val center = Vec2(512f, 384f)
        assertFalse(mask.contains(Vec2(0f, 384f)))
        assertTrue(mask.contains(center))
        val edge = mask.exit(center, Vec2(944f, 960f))
        assertEquals(384f, edge.distanceTo(center), .001f)
        assertEquals(256f, view.canvasToView(edge).distanceTo(Vec2(home.cx, home.cy)), .001f)
        assertEquals(0f, view.viewToCanvas(Vec2(home.cx, home.cy)).distanceTo(center), .001f)
    }

    @Test fun markerWindowAndDropTargetsRemainReachableOnTheDockedTimeline() {
        for ((w,h) in listOf(1092f to 588f, 534f to 940f, 172f to 588f, 148f to 148f)) {
            for (round in listOf(true, false)) {
                val count = frameCapacity(w,h,round)
                assertTrue(count in 4..120)
                val points = List(count) {
                    val (x,y) = betaPerimeterPoint(it, count, w.dp, h.dp, round)
                    x.value to y.value
                }
                for (current in listOf(0, 18, 119, 120)) {
                    val first = TimelineDrag.windowStart(current, 121, count)
                    assertTrue(current in first until first + count)
                    val slot = current - first
                    val next = if (slot + 1 < count) slot + 1 else slot - 1
                    val dx = points[next].first - points[slot].first
                    val dy = points[next].second - points[slot].second
                    assertEquals(next, TimelineDrag.DropTargets(points, count, 20f).target(slot, dx, dy))
                }
                for ((x,y) in points) {
                    assertTrue(x >= -.001f && x <= w + .001f && y >= -.001f && y <= h + .001f)
                }
                assertTrue(points.any { abs(it.first - w) < 2f })
                assertTrue(points.any { it.first < 2f })
            }
        }
    }

    @Test fun portraitLandscapeAndDensityChangesKeepTheTrackInBounds() {
        for ((w,h) in listOf(360f to 800f, 800f to 1280f, 1280f to 800f, 720f to 360f)) {
            val room = frameLimits(w, h, if (h < 520f) 122f else 172f, h - 40f, false, 2.5f)
            val area = room.copy(width = room.width * .7f, height = room.height * .7f)
            for (circle in listOf(true, false)) {
                val cam = area.fit(1024f, 768f, circle)
                for (n in 1..200) {
                    val view = cam.preCompose(n / 20f, (n % 13) / 20f, -n * 12f, -n * 7f)
                    val projection = projectPaper(view, area, room, 1024f, 768f, circle, 2.5f)
                    val board = projection.board
                    assertTrue(board.left >= room.left - .01f && board.right <= room.right + .01f)
                    assertTrue(board.top >= room.top - .01f && board.bottom <= room.bottom + .01f)
                    assertTrue(board.width > 0f && board.height > 0f)
                    if (circle) assertEquals(projection.paper.width, projection.paper.height, .001f)
                }
            }
        }
    }
}
