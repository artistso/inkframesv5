package com.inkframe.feature.canvas

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassHorizonLayoutTest {
    @Test
    fun tabLandscapeKeepsStageClearOfNodesAndScrubRail() {
        assertClearWorkspace(width = 1480f, height = 924f)
    }

    @Test
    fun smallerLandscapeTabletKeepsStageClearOfNodesAndScrubRail() {
        assertClearWorkspace(width = 1280f, height = 800f)
        assertClearWorkspace(width = 1024f, height = 640f)
    }

    @Test
    fun defaultCanvasStaysFourByThreeAndInsideTheReservedStage() {
        val fit = GlassHorizonLayout.fitStage(
            maxWidthDp = 1480f,
            maxHeightDp = 924f,
            aspect = 1024f / 768f,
            zen = false,
            timingOpen = false,
            scrubVisible = true,
        )
        assertEquals(4f / 3f, fit.canvasWidthDp / fit.canvasHeightDp, 0.01f)
        assertTrue(fit.canvasWidthDp < 1480f * 0.66f)
        assertTrue(fit.frameTopDp >= GlassHorizonLayout.topChromeDp(zen = false, timingOpen = false))
        assertTrue(fit.frameTopDp + fit.frameHeightDp <= fit.scrubTopDp)
    }

    @Test
    fun nodeColumnsStaySeparatedAndOnScreen() {
        val fit = GlassHorizonLayout.fitStage(
            maxWidthDp = 1024f,
            maxHeightDp = 640f,
            aspect = 4f / 3f,
            zen = false,
            timingOpen = true,
            scrubVisible = true,
        )
        val left = GlassHorizonLayout.nodeYs(5, fit.nodeTopDp, fit.nodeBottomDp)
        val right = GlassHorizonLayout.nodeYs(6, fit.nodeTopDp, fit.nodeBottomDp)
        assertEquals(5, left.size)
        assertEquals(6, right.size)
        for (index in 1 until left.size) {
            assertTrue(left[index] - left[index - 1] >= GlassHorizonLayout.NODE_SIZE_DP * 0.55f)
        }
        assertTrue(right.last() + GlassHorizonLayout.NODE_SIZE_DP <= 640f)
        assertTrue(fit.nodeRightDp + GlassHorizonLayout.NODE_SIZE_DP <= 1024f)
    }

    @Test
    fun touchTargetsMeetTheTabletMinimum() {
        assertTrue(GlassHorizonLayout.PILL_HEIGHT_DP >= GlassHorizonLayout.MIN_TOUCH_DP)
        assertTrue(GlassHorizonLayout.NODE_SIZE_DP >= GlassHorizonLayout.MIN_TOUCH_DP)
        assertTrue(GlassHorizonLayout.CHILD_SIZE_DP >= GlassHorizonLayout.MIN_TOUCH_DP)
    }

    @Test
    fun rectangularPerimeterStaysOnTheFrameAndCircularPerimeterFollowsTheEllipse() {
        val rect = betaPerimeterPoint(0, 8, 400.dp, 300.dp, circular = false)
        assertEquals(0f, rect.second.value, 0.01f)
        val circle = betaPerimeterPoint(0, 8, 400.dp, 300.dp, circular = true)
        val cx = 200f
        val cy = 150f
        val nx = (circle.first.value - cx) / cx
        val ny = (circle.second.value - cy) / cy
        assertEquals(1f, nx * nx + ny * ny, 0.02f)
    }

    private fun assertClearWorkspace(width: Float, height: Float) {
        val fit = GlassHorizonLayout.fitStage(
            maxWidthDp = width,
            maxHeightDp = height,
            aspect = 4f / 3f,
            zen = false,
            timingOpen = false,
            scrubVisible = true,
        )
        val stage = GlassHorizonLayout.stageRect(fit)
        val scrub = GlassHorizonLayout.scrubRect(fit, width)
        assertFalse(stage.overlaps(scrub))
        val leftYs = GlassHorizonLayout.nodeYs(5, fit.nodeTopDp, fit.nodeBottomDp)
        val rightYs = GlassHorizonLayout.nodeYs(6, fit.nodeTopDp, fit.nodeBottomDp)
        leftYs.forEach { y ->
            assertFalse(stage.overlaps(GlassHorizonLayout.nodeRect(fit.nodeLeftDp, y)))
        }
        rightYs.forEach { y ->
            assertFalse(stage.overlaps(GlassHorizonLayout.nodeRect(fit.nodeRightDp, y)))
        }
        assertTrue(fit.frameLeftDp > fit.nodeLeftDp + GlassHorizonLayout.NODE_SIZE_DP)
        assertTrue(fit.frameLeftDp + fit.frameWidthDp < fit.nodeRightDp)
    }
}
