package com.inkframe.feature.canvas

import com.inkframe.core.model.*
import org.junit.Assert.*
import org.junit.Test

class MotionPreviewTest {
    @Test fun draftDoesNotTouchDocumentAndPlaybackMatchesExport() {
        val state = StudioState()
        val project = InkFrameDefaults.newProject()
        val layer = Layer(name = "Actor", cels = mapOf(0 to Cel(surfaceId = 1L)))
        val scene = Scene(name = "Shot", frameCount = 2, layers = listOf(layer))
        state.replaceProject(project.copy(scenes = listOf(scene), activeSceneId = scene.id))
        state.showMotion(true)
        val track = MotionTrack(listOf(MotionKey(0, x = 0.25f)))
        state.editMotion(null, track, false)
        assertEquals(-0.25f, state.drawSpecsSnapshot.single().motion.tx, 0f)
        assertTrue(state.scene.camera.keys.isEmpty())
        assertEquals(MotionUv.Identity, state.buildExportDrawList(0).single().motion)
        state.editMotion(null, track, true)
        state.showMotion(false)
        assertEquals(MotionUv.Identity, state.buildDrawList().single().motion)
        state.togglePlay()
        assertEquals(state.buildExportDrawList(0), state.buildDrawList())
        state.stop()
        assertTrue(state.undoStructuralFallback())
        assertTrue(state.scene.camera.keys.isEmpty())
        assertTrue(state.redoStructuralFallback())
        assertEquals(track, state.scene.camera)
    }

    @Test fun lockedLayerAndCyclicParentAreUnchanged() {
        val state = StudioState()
        state.replaceProject(InkFrameDefaults.newProject())
        val id = state.activeLayerId
        state.editMotion(id, MotionTrack(parent = id), true)
        assertNull(state.activeLayer.motion.parent)
        state.toggleLayerLocked(id)
        state.editMotion(id, MotionTrack(listOf(MotionKey(0, x = 1f))), true)
        assertTrue(state.activeLayer.motion.keys.isEmpty())
    }
}
