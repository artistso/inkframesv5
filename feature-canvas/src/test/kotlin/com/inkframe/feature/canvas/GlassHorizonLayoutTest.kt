package com.inkframe.feature.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassHorizonLayoutTest {
    @Test
    fun tabS12UltraLandscapeKeepsStageClearAndTouchTargetsAtLeast48Dp() {
        val layout = GlassHorizonLayout.compute(
            widthDp = GlassHorizonLayout.TAB_S12_ULTRA_LANDSCAPE_WIDTH_DP,
            heightDp = GlassHorizonLayout.TAB_S12_ULTRA_LANDSCAPE_HEIGHT_DP,
            documentAspect = 1024f / 768f,
        )
        assertTrue(layout.stageClearOfChrome)
        assertFalse(GlassHorizonLayout.nodesOverlap(layout.nodes))
        assertEquals(11, layout.nodes.size)
        assertTrue(GlassHorizonLayout.PILL_HEIGHT_DP >= GlassHorizonLayout.MIN_TOUCH_DP)
        assertTrue(GlassHorizonLayout.NODE_SIZE_DP >= GlassHorizonLayout.MIN_TOUCH_DP)
        assertEquals(14f, layout.titleTop, 0.01f)
        assertNotNull(layout.rail)
        assertTrue(layout.canvas.width / layout.canvas.height in 1.32f..1.34f)
        assertTrue(layout.frame.width < layout.widthDp * 0.72f)
        layout.nodes.forEach { node ->
            assertTrue(node.x >= 0f)
            assertTrue(node.y >= 0f)
            assertTrue(node.rect.right <= layout.widthDp + 0.01f)
            assertTrue(node.rect.bottom <= layout.heightDp + 0.01f)
        }
    }

    @Test
    fun smallerTabletsKeepTheSameNonOverlappingShell() {
        val sizes = listOf(
            1280f to 800f,
            1024f to 640f,
            960f to 600f,
        )
        sizes.forEach { (width, height) ->
            val layout = GlassHorizonLayout.compute(width, height, 1024f / 768f, timingOpen = true)
            assertTrue("$width x $height stage", layout.stageClearOfChrome)
            assertFalse("$width x $height nodes", GlassHorizonLayout.nodesOverlap(layout.nodes, gap = 4f))
            assertTrue(layout.compactCluster || width >= 980f)
            assertTrue(layout.canvas.width > 140f)
            assertTrue(layout.canvas.height > 110f)
        }
    }

    @Test
    fun zenModeExpandsTheStageAndHidesChromeNodes() {
        val layout = GlassHorizonLayout.compute(
            widthDp = 1280f,
            heightDp = 800f,
            documentAspect = 4f / 3f,
            zenMode = true,
            scrubVisible = true,
        )
        assertTrue(layout.nodes.isEmpty())
        assertEquals(null, layout.rail)
        assertTrue(layout.frame.width > 1280f * 0.7f)
    }

    @Test
    fun commandClusterAndHudStayAboveTheFrame() {
        val layout = GlassHorizonLayout.compute(1480f, 924f, 4f / 3f, timingOpen = true)
        assertTrue(layout.clusterTop >= layout.titleTop + GlassHorizonLayout.TITLE_BLOCK_DP - 0.01f)
        assertTrue(layout.hudTop >= layout.clusterTop + layout.clusterHeight)
        assertTrue(layout.frame.top >= layout.hudTop + GlassHorizonLayout.HUD_HEIGHT_DP)
        assertTrue(layout.clusterHeight >= GlassHorizonLayout.PILL_HEIGHT_DP)
    }
}
