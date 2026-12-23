package com.inkframe.feature.canvas

import com.inkframe.core.model.BlendMode
import com.inkframe.core.model.InkFrameDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioStateDocumentHistoryTest {
    private fun state() = StudioState().apply { replaceProject(InkFrameDefaults.newProject()) }

    @Test
    fun fpsRangeLoopAndCanvasShapeAreUndoable() {
        val state = state()
        val startFps = state.project.canvas.fps
        state.setFps(24)
        state.insertFrame()
        state.setFrame(1)
        state.setInPointToCurrent()
        state.toggleLoop()
        state.toggleCircularCanvas()

        assertEquals(24, state.project.canvas.fps)
        assertTrue(state.project.canvas.isCircular)
        assertFalse(state.scene.loop)
        assertEquals(1, state.scene.playbackRange.first)

        assertTrue(state.undoStructuralFallback())
        assertFalse(state.project.canvas.isCircular)
        assertTrue(state.undoStructuralFallback())
        assertTrue(state.scene.loop)
        assertTrue(state.undoStructuralFallback())
        assertEquals(0, state.scene.playbackRange.first)
        assertTrue(state.undoStructuralFallback())
        assertEquals(1, state.scene.frameCount)
        assertTrue(state.undoStructuralFallback())
        assertEquals(startFps, state.project.canvas.fps)

        assertTrue(state.redoStructuralFallback())
        assertEquals(24, state.project.canvas.fps)
    }

    @Test
    fun layerRenameLockVisibilityOpacityAndBlendAreUndoable() {
        val state = state()
        val id = state.activeLayerId
        state.renameLayer(id, "Rough")
        state.toggleLayerLocked(id)
        state.toggleLayerVisible(id)
        state.setLayerOpacity(id, 0.4f)
        state.setLayerBlendMode(id, BlendMode.MULTIPLY)

        assertEquals("Rough", state.activeLayer.name)
        assertTrue(state.activeLayer.locked)
        assertFalse(state.activeLayer.visible)
        assertEquals(0.4f, state.activeLayer.opacity, 0f)
        assertEquals(BlendMode.MULTIPLY, state.activeLayer.blendMode)

        assertTrue(state.undoStructuralFallback())
        assertEquals(BlendMode.NORMAL, state.activeLayer.blendMode)
        assertTrue(state.undoStructuralFallback())
        assertEquals(1f, state.activeLayer.opacity, 0f)
        assertTrue(state.undoStructuralFallback())
        assertTrue(state.activeLayer.visible)
        assertTrue(state.undoStructuralFallback())
        assertFalse(state.activeLayer.locked)
        assertTrue(state.undoStructuralFallback())
        assertEquals(InkFrameDefaults.newProject().activeScene!!.layers.first().name, state.activeLayer.name)
    }

    @Test
    fun opacitySliderGestureRecordsOneUndoEntry() {
        val state = state()
        val id = state.activeLayerId
        state.beginLayerOpacityGesture()
        state.setLayerOpacity(id, 0.8f)
        state.setLayerOpacity(id, 0.6f)
        state.setLayerOpacity(id, 0.35f)
        state.endLayerOpacityGesture()

        assertEquals(0.35f, state.activeLayer.opacity, 0f)
        assertTrue(state.undoStructuralFallback())
        assertEquals(1f, state.activeLayer.opacity, 0f)
        assertFalse(state.canUndo)
    }

    @Test
    fun documentHistoryStaysSeparateFromPixelHistoryFallback() {
        val state = state()
        state.setFps(8)
        assertTrue(state.canUndo)
        assertTrue(state.undoStructuralFallback())
        assertEquals(InkFrameDefaults.DEFAULT_FPS, state.project.canvas.fps)
    }
}
