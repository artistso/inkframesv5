package com.inkframe.feature.canvas

import com.inkframe.core.model.InkFrameDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassHorizonPresentationTest {
    @Test
    fun originalPaperIsPresentedWithoutCheckerByDefault() {
        val state = StudioState()
        assertFalse(state.showChecker)
        assertEquals(
  InkFrameDefaults.DEFAULT_PAPER.toArgb(),
  InkFrameDefaults.newProject().canvas.backgroundColor.toArgb(),
        )
    }

    @Test
    fun workspaceStatusNamesTheActiveBrushLayerOpacityBlendAndHold() {
        val state = StudioState()
        val line = workspaceStatusLine(state)
        assertTrue(line.contains(state.brush.name.uppercase()))
        assertTrue(line.contains(state.activeLayer.name.uppercase()))
        assertTrue(line.contains("OP 100"))
        assertTrue(line.contains("NORMAL"))
        assertTrue(line.contains("HOLD 1"))
        assertTrue(line.contains("F1"))
    }

    @Test
    fun circularToggleKeepsDocumentBoundsAndCanReturnToRectangle() {
        val state = StudioState()
        val width = state.project.canvas.widthPx
        val height = state.project.canvas.heightPx
        assertFalse(state.project.canvas.isCircular)
        state.toggleCircularCanvas()
        assertTrue(state.project.canvas.isCircular)
        assertEquals(width, state.project.canvas.widthPx)
        assertEquals(height, state.project.canvas.heightPx)
        state.toggleCircularCanvas()
        assertFalse(state.project.canvas.isCircular)
    }
}
