package com.inkframe.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassCommandPolicyTest {
    @Test
    fun opacityCyclesThroughQuartersThenReturnsToFull() {
        assertEquals(0.75f, GlassCommandPolicy.nextOpacity(1f))
        assertEquals(0.5f, GlassCommandPolicy.nextOpacity(0.75f))
        assertEquals(0.25f, GlassCommandPolicy.nextOpacity(0.5f))
        assertEquals(1f, GlassCommandPolicy.nextOpacity(0.25f))
        assertEquals(1f, GlassCommandPolicy.nextOpacity(0.33f))
        assertEquals("OP 100", GlassCommandPolicy.opacityLabel(1f))
        assertEquals("OP 25", GlassCommandPolicy.opacityLabel(0.25f))
    }

    @Test
    fun scrubIndexStaysInsideExistingFrames() {
        assertEquals(0, GlassCommandPolicy.scrubIndex(-1f, 8))
        assertEquals(0, GlassCommandPolicy.scrubIndex(0f, 8))
        assertEquals(4, GlassCommandPolicy.scrubIndex(0.5f, 8))
        assertEquals(7, GlassCommandPolicy.scrubIndex(0.999f, 8))
        assertEquals(7, GlassCommandPolicy.scrubIndex(4f, 8))
        assertEquals(0, GlassCommandPolicy.scrubIndex(0.5f, 0))
    }

    @Test
    fun allRingsExpandsAndFocusCollapsesToExistingFrames() {
        assertEquals(24, GlassCommandPolicy.visibleSlots(1, 24, 120, showAllRings = true))
        assertEquals(2, GlassCommandPolicy.visibleSlots(1, 24, 120, showAllRings = false))
        assertEquals(48, GlassCommandPolicy.visibleSlots(100, 24, 48, showAllRings = true))
        assertEquals(48, GlassCommandPolicy.visibleSlots(100, 24, 48, showAllRings = false))
    }

    @Test
    fun holdIndicatorAppearsOnlyAboveOneTick() {
        assertFalse(GlassCommandPolicy.holdIndicatorVisible(1))
        assertTrue(GlassCommandPolicy.holdIndicatorVisible(2))
        assertTrue(GlassCommandPolicy.holdIndicatorVisible(8))
    }

    @Test
    fun offlineReportNamesTheOpenStudioState() {
        val report = GlassCommandPolicy.offlineReport(
            projectName = "Canvas",
            widthPx = 1024,
            heightPx = 768,
            fps = 12,
            frameIndex = 0,
            frameCount = 4,
            hold = 2,
            layerName = "Layer 1",
            layerCount = 1,
            brushName = "Ink Pen",
            brushSizePx = 14,
        )
        assertTrue(report.contains("The Glass Horizon"))
        assertTrue(report.contains("Canvas: 1024x768 @ 12fps"))
        assertTrue(report.contains("Frame: 1 / 4  hold 2"))
        assertTrue(report.contains("Brush: Ink Pen 14px"))
        assertFalse(report.contains("http"))
    }
}

class RenderedFrameNavigationTest {
    @Test
    fun selectAndInsertEachRequestExactlyOneRedraw() {
        val frames = mutableListOf<Int>()
        var inserts = 0
        var renders = 0
        val navigation = RenderedFrameNavigation(
            selectFrame = { frames += it },
            insertFrame = { inserts += 1 },
            requestRender = { renders += 1 },
        )

        navigation.select(3)
        navigation.insert()

        assertEquals(listOf(3), frames)
        assertEquals(1, inserts)
        assertEquals(2, renders)
    }
}
