package com.inkframe.feature.canvas

import org.junit.Assert.assertEquals
import org.junit.Test

class PanelSnapperTest {

    @Test
    fun defaultsUseSixteenPtSnapAndPopupPalettePenButton() {
        val prefs = PanelBehaviorPrefs()
        assertEquals(16f, prefs.snapDistancePt, 0.001f)
        assertEquals(PenButtonAction.POPUP_PALETTE, prefs.penButtonAction)
        assertEquals(true, prefs.movablePanels)
        assertEquals(true, prefs.snapToEdgesAndPanels)
    }

    @Test
    fun snapsToWorkspaceEdgesWithinTolerance() {
        val (x, y) = PanelSnapper.snap(
            candidateX = 22f,
            candidateY = 20f,
            panelWidth = 200f,
            panelHeight = 100f,
            workspaceWidth = 1000f,
            workspaceHeight = 800f,
            snapDistancePx = 16f,
            marginPx = 12f,
        )
        assertEquals(12f, x, 0.001f)
        assertEquals(12f, y, 0.001f)

        val (rx, ry) = PanelSnapper.snap(
            candidateX = 778f,
            candidateY = 678f,
            panelWidth = 200f,
            panelHeight = 100f,
            workspaceWidth = 1000f,
            workspaceHeight = 800f,
            snapDistancePx = 16f,
            marginPx = 12f,
        )
        assertEquals(788f, rx, 0.001f)
        assertEquals(688f, ry, 0.001f)
    }

    @Test
    fun snapsToSiblingEdgeWithinTolerance() {
        val sibling = PanelRect(left = 300f, top = 100f, width = 200f, height = 240f)
        val (x, y) = PanelSnapper.snap(
            candidateX = 518f, // within 16px of sibling.right + 12 (512)
            candidateY = 108f, // within 16px of sibling.top (100)
            panelWidth = 180f,
            panelHeight = 160f,
            workspaceWidth = 1200f,
            workspaceHeight = 900f,
            snapDistancePx = 16f,
            marginPx = 12f,
            siblings = listOf(sibling),
        )
        assertEquals(512f, x, 0.001f)
        assertEquals(100f, y, 0.001f)
    }

    @Test
    fun clampsOutsideWorkspaceWithoutSnappingAwayWhenDistanceZero() {
        val (x, y) = PanelSnapper.snap(
            candidateX = -40f,
            candidateY = 999f,
            panelWidth = 200f,
            panelHeight = 100f,
            workspaceWidth = 1000f,
            workspaceHeight = 800f,
            snapDistancePx = 0f,
            marginPx = 12f,
        )
        assertEquals(12f, x, 0.001f)
        assertEquals(688f, y, 0.001f)
    }
}
