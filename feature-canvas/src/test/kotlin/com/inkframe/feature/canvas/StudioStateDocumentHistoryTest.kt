package com.inkframe.feature.canvas

import com.inkframe.core.model.ArtworkEdit
import com.inkframe.core.model.BlendMode
import com.inkframe.core.model.CanvasSpec
import com.inkframe.core.model.Cel
import com.inkframe.core.model.Layer
import com.inkframe.core.model.Project
import com.inkframe.core.model.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioStateDocumentHistoryTest {
    private fun studio(): StudioState {
        val scene = Scene(
            id = "scene", name = "Scene", frameCount = 3, holds = listOf(2, 3, 4),
            layers = listOf(
                Layer(id = "ink", name = "Ink", cels = mapOf(0 to Cel(surfaceId = 10L), 2 to Cel(surfaceId = 12L))),
                Layer(id = "shadow", name = "Shadow", cels = mapOf(1 to Cel(surfaceId = 20L))),
            ),
        )
        return StudioState().apply {
            replaceProject(Project(id = "project", name = "Project", canvas = CanvasSpec(32, 32, 12),
                scenes = listOf(scene), activeSceneId = scene.id))
            bindFrameActiveLayers(listOf("ink", "shadow", "ink"))
        }
    }

    @Test
    fun duplicateAtEndIsOneTransactionAndRedoReusesTheClonedSurface() {
        val state = studio()
        var clones = 0
        state.postEngineWork = { clones++ }
        state.setFrame(2)
        val before = state.scene
        state.duplicateCelToNextFrame()
        val duplicate = state.activeLayer.cels[3]!!.surfaceId
        val after = state.scene
        assertEquals(4, state.currentHold)
        assertEquals(3, state.currentFrame)
        assertEquals(listOf("Duplicate cel"), state.editHistory.undoLabels)
        assertEquals(1, clones)
        assertTrue(state.undoDocumentEdit())
        assertEquals(before, state.scene)
        assertEquals(2, state.currentFrame)
        assertEquals(listOf("ink", "shadow", "ink"), state.frameActiveLayerIds)
        assertTrue(state.redoDocumentEdit())
        assertEquals(after, state.scene)
        assertEquals(duplicate, state.activeLayer.cels[3]!!.surfaceId)
        assertEquals(listOf("ink", "shadow", "ink", "ink"), state.frameActiveLayerIds)
        assertEquals(1, clones) // no second pixel clone on redo
        assertEquals(state.buildDrawList(), state.drawSpecsSnapshot)
    }

    @Test
    fun deletingLayerAndFrameCanRestoreExactArtworkHandlesAndSelection() {
        val state = studio()
        state.setFrame(1)
        val before = state.scene
        assertEquals("shadow", state.activeLayerId)
        assertTrue(state.executeArtworkEdit(ArtworkEdit.DELETE_LAYER, confirmed = true))
        assertEquals("ink", state.activeLayerId)
        assertTrue(state.undoDocumentEdit())
        assertEquals(before, state.scene)
        assertEquals("shadow", state.activeLayerId)
        assertEquals(listOf("ink", "shadow", "ink"), state.frameActiveLayerIds)
        assertEquals(20L, state.activeLayer.cels[1]!!.surfaceId)
        assertTrue(state.executeArtworkEdit(ArtworkEdit.DELETE_FRAME, confirmed = true))
        assertFalse(state.editHistory.canRedo)
        assertEquals(2, state.scene.frameCount)
        assertTrue(state.undoDocumentEdit())
        assertEquals(before, state.scene)
        assertEquals(1, state.currentFrame)
        assertEquals("shadow", state.activeLayerId)
        assertEquals(3, state.currentHold)
        assertEquals(state.buildDrawList(), state.drawSpecsSnapshot)
        assertTrue(state.redoDocumentEdit())
        assertEquals(2, state.scene.frameCount)
    }

    @Test
    fun frameMoveUndoRedoRestoresHoldsAndImportedLayerOrder() {
        val state = studio()
        val before = state.scene
        state.moveFrame(1, 0)
        val after = state.scene
        assertEquals(listOf(3, 2, 4), after.holds)
        assertEquals(listOf("shadow", "ink", "ink"), state.frameActiveLayerIds)
        assertEquals("shadow", state.activeLayerId)
        assertTrue(state.undoDocumentEdit())
        assertEquals(before, state.scene)
        assertEquals(listOf("ink", "shadow", "ink"), state.frameActiveLayerIds)
        assertEquals("ink", state.activeLayerId)
        assertTrue(state.redoDocumentEdit())
        assertEquals(after, state.scene)
        assertEquals("shadow", state.activeLayerId)
        assertEquals(20L, state.activeLayer.cels[0]!!.surfaceId)
    }

    @Test
    fun timingAndLayerPropertyHistoryPreservesMonotonicSaveClock() {
        val state = studio()
        val before = state.scene
        state.setFps(24)
        state.setCurrentHold(5)
        state.toggleLoop()
        state.renameLayer("ink", "Line art")
        state.setLayerBlendMode("ink", BlendMode.MULTIPLY)
        state.toggleCircularCanvas()
        assertEquals(6, state.editHistory.undoLabels.size)
        val latest = state.project.modifiedAtEpochMs
        repeat(6) { assertTrue(state.undoDocumentEdit()) }
        assertEquals(before, state.scene)
        assertEquals(12, state.project.canvas.fps)
        assertFalse(state.project.canvas.isCircular)
        assertTrue(state.project.modifiedAtEpochMs > latest)
        repeat(6) { assertTrue(state.redoDocumentEdit()) }
        assertEquals(24, state.project.canvas.fps)
        assertEquals(5, state.currentHold)
        assertFalse(state.scene.loop)
        assertEquals("Line art", state.activeLayer.name)
        assertEquals(BlendMode.MULTIPLY, state.activeLayer.blendMode)
        assertTrue(state.project.canvas.isCircular)
    }

    @Test
    fun creationRedoRestoresSameSurfaceAndNewBranchNeverReusesId() {
        val state = studio()
        state.setFrame(1)
        state.selectLayer("ink") // no authored cel here
        val id = state.ensureActiveCel()!!
        assertEquals(listOf("Create drawing cel"), state.editHistory.undoLabels)
        assertTrue(state.undoDocumentEdit())
        assertFalse(state.activeLayer.cels.containsKey(1))
        assertTrue(state.redoDocumentEdit())
        assertEquals(id, state.activeLayer.cels[1]!!.surfaceId)
        assertTrue(state.undoDocumentEdit())
        val next = state.ensureActiveCel()!!
        assertNotEquals(id, next)
        assertTrue(next > id)
        assertFalse(state.editHistory.canRedo)
    }

    @Test
    fun opacityDragCoalescesAndRestoresOriginalLayerOpacity() {
        val state = studio()
        val gesture = Any()
        for (step in 19 downTo 6) state.setLayerOpacity("ink", step / 20f, gesture)
        assertEquals(listOf("Change layer opacity"), state.editHistory.undoLabels)
        assertEquals(0.3f, state.activeLayer.opacity, 1e-5f)
        assertTrue(state.undoDocumentEdit())
        assertEquals(1f, state.activeLayer.opacity, 1e-5f)
        assertTrue(state.redoDocumentEdit())
        assertEquals(0.3f, state.activeLayer.opacity, 1e-5f)
    }

    @Test
    fun selectionRejectedEditsCopyAndNoopsAreNotDocumentHistory() {
        val state = studio()
        state.selectLayer("shadow")
        state.setFrame(2)
        state.setFps(12)
        state.renameLayer("ink", "Ink")
        state.moveLayerDown("ink")
        state.copyCel()
        state.moveFrame(1, 1)
        assertFalse(state.executeArtworkEdit(ArtworkEdit.DELETE_LAYER)) // no confirmation
        assertFalse(state.editHistory.canUndo)
        state.toggleLayerLocked("ink")
        state.selectLayer("ink")
        state.ensureActiveCel()
        assertFalse(state.executeArtworkEdit(ArtworkEdit.CLEAR_CEL, confirmed = true))
        assertEquals(listOf("Change layer lock"), state.editHistory.undoLabels)
        assertTrue(state.undoDocumentEdit())
        assertTrue(state.activeLayerEditable)
        assertTrue(state.editHistory.canRedo)
    }

    @Test
    fun newPixelChangePrunesDocumentRedoButKeepsEarlierEdits() {
        val state = studio()
        state.renameLayer("ink", "Clean ink")
        state.setFps(24)
        assertTrue(state.undoDocumentEdit())
        assertTrue(state.editHistory.canRedo)
        state.markArtworkModified()
        assertFalse(state.editHistory.canRedo)
        assertEquals(listOf("Rename layer"), state.editHistory.undoLabels)
        assertTrue(state.undoDocumentEdit())
        assertEquals("Ink", state.activeLayer.name)
        // Pixel history is a separate engine stack; structural operations never
        // manufacture a brush Undo or Redo entry.
        assertFalse(state.canUndo)
        assertFalse(state.canRedo)
    }

    @Test
    fun projectReplacementAndBusyGuardKeepEngineHandlesScoped() {
        val state = studio()
        state.addLayer()
        state.setBusy(true)
        assertFalse(state.undoDocumentEdit())
        assertTrue(state.editHistory.canUndo)
        state.setBusy(false)
        assertTrue(state.undoDocumentEdit())
        assertTrue(state.editHistory.canRedo)
        val replacement = state.project.copy(id = "replacement")
        state.replaceProject(replacement)
        assertFalse(state.editHistory.canUndo)
        assertFalse(state.editHistory.canRedo)
        assertFalse(state.redoDocumentEdit())
    }

    @Test
    fun pasteAndClearHistoryRestoreOverwrittenAndCopiedHandles() {
        val state = studio()
        state.copyCel()
        state.setFrame(2)
        assertTrue(state.executeArtworkEdit(ArtworkEdit.PASTE_CEL, confirmed = true))
        val pasted = state.activeLayer.cels[2]!!.surfaceId
        assertNotEquals(12L, pasted)
        assertEquals(2, state.currentHold)
        assertEquals(listOf("Paste cel"), state.editHistory.undoLabels)
        assertTrue(state.undoDocumentEdit())
        assertEquals(12L, state.activeLayer.cels[2]!!.surfaceId)
        assertEquals(4, state.currentHold)
        assertTrue(state.redoDocumentEdit())
        assertEquals(pasted, state.activeLayer.cels[2]!!.surfaceId)
        assertTrue(state.executeArtworkEdit(ArtworkEdit.CLEAR_CEL, confirmed = true))
        assertFalse(state.activeLayer.cels.containsKey(2))
        assertTrue(state.undoDocumentEdit())
        assertEquals(pasted, state.activeLayer.cels[2]!!.surfaceId)
    }
}
