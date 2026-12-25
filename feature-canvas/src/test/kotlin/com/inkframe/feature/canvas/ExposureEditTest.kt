package com.inkframe.feature.canvas

import com.inkframe.core.model.ExportPlanner
import com.inkframe.core.model.ExposureSheet
import com.inkframe.core.model.InkFrameDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExposureEditTest {
    @Test fun editingASelectedRowChangesPlaybackAndExportInOneUndoStep() {
        val state = StudioState()
        state.replaceProject(InkFrameDefaults.newProject())
        state.insertFrame()
        state.insertFrame()
        state.togglePlay()
        state.setFrame(1)
        assertFalse(state.isPlaying)
        state.setCurrentHold(4)
        assertEquals(listOf(1, 4, 1), state.scene.holds)
        val sheet = ExposureSheet(state.scene.holds)
        assertEquals(500L, sheet.startMillis(2, 10))
        val plan = ExportPlanner.plan(state.scene, state.project.canvas)
        assertEquals(listOf(0, 1, 1, 1, 1, 2), plan.expandedPngFrameIndices())
        state.togglePlay()
        repeat(3) { state.advancePlayback() }
        assertEquals(1, state.currentFrame)
        state.advancePlayback()
        assertEquals(2, state.currentFrame)
        state.stop()
        assertTrue(state.undoStructuralFallback())
        assertEquals(listOf(1, 1, 1), state.scene.holds)
        assertTrue(state.redoStructuralFallback())
        assertEquals(listOf(1, 4, 1), state.scene.holds)
    }
}
