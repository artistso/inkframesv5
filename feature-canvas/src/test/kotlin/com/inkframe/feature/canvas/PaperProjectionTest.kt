package com.inkframe.feature.canvas

import com.inkframe.core.common.Vec2
import com.inkframe.core.common.ViewportTransform
import org.junit.Assert.*
import org.junit.Test

class PaperProjectionTest {
    private val plan = WorkspaceLayout(1280f, 800f, 1f, false, true)
    private val home = plan.home(plan.stage, 1f)
    private val room = plan.boardLimits(1f)
    private val fit = home.fit(512f, 512f, false)
    private fun project(view: ViewportTransform, circle: Boolean = false) =
        projectPaper(view, home, room, 512f, 512f, circle, 1f)

    @Test fun paperKeepsGrowingAfterTheTimelineReachesAllFourEdges() {
        val a = project(fit.preCompose(3f, 0f, -2 * home.cx, -2 * home.cy))
        val b = project(fit.preCompose(6f, 0f, -5 * home.cx, -5 * home.cy))
        assertEquals(room, a.board)
        assertEquals(a.board, b.board)
        assertEquals(a.paper.width * 2, b.paper.width)
        assertTrue(a.pinned && b.pinned)
        assertFalse(project(fit).pinned)
        assertEquals(home, project(fit).paper)
    }

    @Test fun panPinsOnlyTheReachedEdgeAndReversesWithoutHysteresis() {
        val first = project(fit)
        val mid = project(fit.pan(100f, 0f))
        assertEquals(first.board.cx + 100f, mid.board.cx)
        val edge = project(fit.pan(400f, 0f))
        assertEquals(room.right, edge.board.right)
        assertEquals(first.board.left + 400f, edge.board.left)
        assertEquals(first.paper.cx + 400f, edge.paper.cx)
        assertEquals(first, project(fit.pan(400f, 0f).pan(-400f, 0f)))
    }

    @Test fun pinchRetainsOffCenterDocumentPointAndCorrectPenInverse() {
        val start = Vec2(home.cx - 63f, home.cy + 38f)
        val dest = start + Vec2(100f, -25f)
        val a = Vec2(22f, 0f)
        val b = Vec2(0f, 66f)
        val next = fit.applyGesture(start - a, start + a, dest - b, dest + b)
        val pixel = fit.viewToCanvas(start)
        assertEquals(0f, next.canvasToView(pixel).distanceTo(dest), .001f)
        assertEquals(0f, next.viewToCanvas(dest).distanceTo(pixel), .001f)
        assertEquals(3f, project(next).zoom, .001f)
        assertEquals(home.width * 3, project(next).paper.width, .001f)
    }

    @Test fun phoneTabletPortraitAndLandscapeKeepNumbersInsideClearSpace() {
        for ((w,h) in listOf(360f to 800f, 800f to 1280f, 1280f to 800f, 720f to 360f)) {
            for (circle in listOf(true, false)) {
                val layout = WorkspaceLayout(w,h,4f / 3f,false,true)
                val area = layout.home(layout.stage, 2.5f)
                val safe = layout.boardLimits(2.5f)
                val cam = area.fit(1024f, 768f, circle)
                for (n in 1..200) {
                    val view = cam.preCompose(n / 20f, (n % 13) / 20f, -n * 12f, -n * 7f)
                    val projection = projectPaper(view, area, safe, 1024f, 768f, circle, 2.5f)
                    val board = projection.board
                    assertTrue(board.left >= safe.left - .01f && board.right <= safe.right + .01f)
                    assertTrue(board.top >= safe.top - .01f && board.bottom <= safe.bottom + .01f)
                    assertTrue(board.width > 0f && board.height > 0f)
                    if (circle) {
                        assertEquals(projection.paper.width, projection.paper.height)
                    }
                }
            }
        }
    }

    @Test fun zoomOutShrinksPaperAndTimelineAndResizedGripUsesDisplayScale() {
        val small = project(fit.preCompose(.5f, 0f, home.cx / 2, home.cy / 2))
        assertEquals(home.width / 2, small.paper.width)
        assertEquals(small.paper.width + 28, small.board.width)
        val grip = StageResize(plan.stage, plan.limits)
        assertTrue(grip.begin(StageGrip.W, 50f, 50f, small.zoom))
        val resized = checkNotNull(grip.finish(60f, 50f))
        assertEquals(plan.paperW - 40f, resized.width)
    }

    @Test fun circularTimelineReachesWideAndTallEdgesWhileSheetRemainsRound() {
        val projection = project(fit.preCompose(4f, 0f, -3f * home.cx, -3f * home.cy), circle = true)
        assertEquals(room, projection.board)
        assertEquals(projection.paper.width, projection.paper.height)
        for ((w, h) in listOf(960f to 520f, 520f to 960f, 530f to 530f)) {
            val points = List(100) { dockedOrbitPoint(it, 100, w, h) }
            assertTrue(points.minOf { it.x } < 1f && points.maxOf { it.x } > w - 1f)
            assertTrue(points.minOf { it.y } < 1f && points.maxOf { it.y } > h - 1f)
            for (i in points.indices) {
                val a = points[i]
                val b = points[(i + 1) % points.size]
                assertEquals(orbitLength(w, h) / 100, kotlin.math.hypot(a.x - b.x, a.y - b.y), .05f)
            }
        }
    }

    @Test fun circularSideGripsKeepDiameterEqual() {
        val grip = StageResize(plan.stage, plan.limits, true)
        grip.begin(StageGrip.W, 100f, 200f)
        val side = plan.paperW - 50f
        assertEquals(StageSize(side, side), grip.finish(125f, 200f))
    }

    @Test fun layoutChangesRetainTranslationAndRelativeZoom() {
        val next = PaperArea(450f, 300f, 250f, 250f)
        val cam = fit.preCompose(0f, 2f, home.cx + 2f * home.cy + 33f, home.cy - 2f * home.cx - 15f)
        val changed = cam.reframe(home, next, 512f, 512f, false)
        assertEquals(0f, changed.canvasToView(Vec2(256f, 256f)).distanceTo(Vec2(483f, 285f)), .001f)
        assertEquals(2f, changed.scale / next.fit(512f, 512f, false).scale, .001f)
        assertEquals(cam.rotation, changed.rotation)
    }
}
