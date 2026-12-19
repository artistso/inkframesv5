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
    fun scrubHitFollowsDisplayedSlotsInsteadOfStretchingFrames() {
        // 36 equal slots, 24 real frames: the marker for frame 24 stays frame 24.
        assertEquals(ScrubHit(ScrubTarget.FRAME, 0), GlassCommandPolicy.scrubHit(5f, 360f, 36, 0f, 24))
        assertEquals(ScrubHit(ScrubTarget.FRAME, 23), GlassCommandPolicy.scrubHit(235f, 360f, 36, 0f, 24))
        assertEquals(ScrubHit(ScrubTarget.INSERT, 24), GlassCommandPolicy.scrubHit(245f, 360f, 36, 0f, 24))
        assertEquals(ScrubHit(ScrubTarget.NONE, 35), GlassCommandPolicy.scrubHit(355f, 360f, 36, 0f, 24))
        assertEquals(ScrubHit(ScrubTarget.NONE, 0), GlassCommandPolicy.scrubHit(10f, 100f, 8, 0f, 0))
    }

    @Test
    fun scrubHitAccountsForTheGapBetweenMarkers() {
        // Four slots in 100px with 4px gaps: slot width 22, stride 26.
        assertEquals(ScrubHit(ScrubTarget.FRAME, 0), GlassCommandPolicy.scrubHit(10f, 100f, 4, 4f, 2))
        assertEquals(ScrubHit(ScrubTarget.FRAME, 1), GlassCommandPolicy.scrubHit(30f, 100f, 4, 4f, 2))
        assertEquals(ScrubHit(ScrubTarget.INSERT, 2), GlassCommandPolicy.scrubHit(58f, 100f, 4, 4f, 2))
        assertEquals(ScrubHit(ScrubTarget.NONE, 3), GlassCommandPolicy.scrubHit(90f, 100f, 4, 4f, 2))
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

    @Test
    fun studioHudShowsToolLayerOpacityBlendHoldAndShape() {
        val hud = GlassCommandPolicy.studioHud(
            brushName = "Ink Pen",
            layerName = "Line",
            opacity = 0.75f,
            blendName = "Multiply",
            hold = 2,
            frameIndex = 0,
            frameCount = 12,
            circular = true,
            statusMessage = "HOLD · 2",
        )
        assertTrue(hud.contains("TOOL INK PEN"))
        assertTrue(hud.contains("LAYER LINE"))
        assertTrue(hud.contains("OP 75"))
        assertTrue(hud.contains("MULTIPLY"))
        assertTrue(hud.contains("HOLD 2"))
        assertTrue(hud.contains("1/12"))
        assertTrue(hud.contains("CIRCLE"))
        assertTrue(hud.contains("HOLD · 2"))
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
