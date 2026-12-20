package com.inkframe.feature.canvas

import com.inkframe.core.model.ArtworkEdit
import com.inkframe.core.model.ArtworkEditDecision
import com.inkframe.core.model.CanvasSpec
import com.inkframe.core.model.Cel
import com.inkframe.core.model.Layer
import com.inkframe.core.model.Project
import com.inkframe.core.model.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioStateArtworkSafetyTest {
    private fun studio(inkLocked: Boolean = false, inkVisible: Boolean = true, shadowLocked: Boolean = false): StudioState {
        val scene = Scene(
            id = "scene", name = "Scene", frameCount = 3,
            holds = listOf(2, 3, 1),
            layers = listOf(
                Layer(id = "ink", name = "Ink", locked = inkLocked, visible = inkVisible,
                    cels = mapOf(0 to Cel(surfaceId = 10L), 1 to Cel(surfaceId = 11L))),
                Layer(id = "shadow", name = "Shadow", locked = shadowLocked,
                    cels = mapOf(0 to Cel(surfaceId = 20L), 1 to Cel(surfaceId = 21L))),
            ),
        )
        return StudioState().apply {
            replaceProject(Project(id = "project", name = "Project", canvas = CanvasSpec(32, 32, 12),
                scenes = listOf(scene), activeSceneId = scene.id))
        }
    }

    @Test
    fun lockedLayerRejectsAllNewPixelAndCelEdits() {
        val state = studio(inkLocked = true)
        val before = state.project
        assertFalse(state.activeLayerEditable)
        assertNull(state.ensureActiveCel())
        state.copyCel() // copying is read-only; painting and pasting are not
        assertTrue(state.canPaste)
        state.pasteCel()
        state.duplicateCelToNextFrame()
        state.clearCelAtCurrentFrame()
        state.cutCel()
        state.moveCel(0, 2)
        state.deleteLayer("ink")
        assertEquals(before, state.project)
        assertFalse(state.executeArtworkEdit(ArtworkEdit.CLEAR_CEL, confirmed = true))
        state.setFrame(2)
        assertNull(state.ensureActiveCel())
        assertFalse(state.activeLayer.cels.containsKey(2))
    }

    @Test
    fun hiddenLayerCannotAllocateOrAlterCelsUntilShown() {
        val state = studio(inkVisible = false)
        val before = state.project
        assertFalse(state.activeLayerEditable)
        assertNull(state.ensureActiveCel())
        state.clearCelAtCurrentFrame()
        state.duplicateCelToNextFrame()
        assertEquals(before, state.project)
        assertFalse(state.drawSpecsSnapshot.any { it.surfaceId == 10L })
        state.toggleLayerVisible("ink")
        assertTrue(state.activeLayerEditable)
        assertEquals(10L, state.ensureActiveCel())
        assertTrue(state.drawSpecsSnapshot.any { it.surfaceId == 10L })
    }

    @Test
    fun directLayerSelectionRefreshesOnionAndRememberedImportedSelection() {
        val state = studio()
        state.bindFrameActiveLayers(listOf("ink", "shadow", "ink"))
        assertEquals(listOf(11L, 10L, 20L), state.drawSpecsSnapshot.map { it.surfaceId })
        state.selectLayer("shadow")
        assertEquals(listOf(10L, 21L, 20L), state.drawSpecsSnapshot.map { it.surfaceId })
        state.setFrame(1)
        state.setFrame(0)
        assertEquals("shadow", state.activeLayerId)
        state.selectLayer("not-a-layer")
        assertEquals("shadow", state.activeLayerId)
    }

    @Test
    fun overwritePasteAndDuplicateRequireExplicitConfirmation() {
        val state = studio()
        state.copyCel()
        state.setFrame(1)
        val before = state.project
        assertTrue(state.artworkEditDecision(ArtworkEdit.PASTE_CEL) is ArtworkEditDecision.Confirm)
        assertFalse(state.executeArtworkEdit(ArtworkEdit.PASTE_CEL))
        assertEquals(before, state.project)
        state.setFrame(0)
        assertTrue(state.artworkEditDecision(ArtworkEdit.DUPLICATE_CEL) is ArtworkEditDecision.Confirm)
        assertFalse(state.executeArtworkEdit(ArtworkEdit.DUPLICATE_CEL))
        assertEquals(before, state.project)
        assertTrue(state.executeArtworkEdit(ArtworkEdit.DUPLICATE_CEL, confirmed = true))
        assertEquals(1, state.currentFrame)
        assertEquals(2, state.currentHold)
        assertNotEquals(10L, state.activeLayer.cels[1]!!.surfaceId)
        assertNotEquals(11L, state.activeLayer.cels[1]!!.surfaceId)
        assertEquals(state.buildDrawList(), state.drawSpecsSnapshot)
    }

    @Test
    fun clipboardCapturesIndependentSurfaceAndHeldDuration() {
        val state = studio()
        var queuedCopies = 0
        state.postEngineWork = { queuedCopies++ }
        state.setFrame(2) // held exposure resolves to frame 1
        state.copyCel()
        val copy = state.clipboardCel!!
        assertNotEquals(11L, copy.surfaceId)
        assertEquals(1, queuedCopies)
        state.setFrame(0)
        state.confirmPaste()
        assertEquals(1, state.currentHold)
        assertNotEquals(copy.surfaceId, state.activeLayer.cels[0]!!.surfaceId)
        assertEquals(2, queuedCopies)
        state.copyCel()
        assertNotEquals(copy.surfaceId, state.clipboardCel!!.surfaceId)
        assertEquals(3, queuedCopies)
    }

    private fun StudioState.confirmPaste() {
        assertTrue(executeArtworkEdit(ArtworkEdit.PASTE_CEL, confirmed = true))
    }

    @Test
    fun frameDeleteCannotDiscardLockedArtworkOnAnotherLayer() {
        val state = studio(shadowLocked = true)
        val before = state.project
        assertTrue(state.artworkEditDecision(ArtworkEdit.DELETE_FRAME) is ArtworkEditDecision.Blocked)
        assertFalse(state.executeArtworkEdit(ArtworkEdit.DELETE_FRAME, confirmed = true))
        state.removeFrame()
        assertEquals(before, state.project)
    }

    @Test
    fun clearAndFrameDeletionRequireConfirmation() {
        val state = studio()
        val before = state.project
        assertFalse(state.executeArtworkEdit(ArtworkEdit.CLEAR_CEL))
        assertFalse(state.executeArtworkEdit(ArtworkEdit.DELETE_FRAME))
        assertEquals(before, state.project)
        assertTrue(state.executeArtworkEdit(ArtworkEdit.CLEAR_CEL, confirmed = true))
        assertFalse(state.activeLayer.cels.containsKey(0))
        assertTrue(state.executeArtworkEdit(ArtworkEdit.DELETE_FRAME, confirmed = true))
        assertEquals(2, state.scene.frameCount)
        assertEquals(11L, state.activeLayer.cels[0]!!.surfaceId)
        assertEquals(listOf(3, 1), state.scene.holds)
    }

    @Test
    fun layerDeleteRefreshesSelectionAndProtectsLastLayer() {
        val state = studio()
        state.bindFrameActiveLayers(listOf("ink", "shadow", "ink"))
        assertFalse(state.executeArtworkEdit(ArtworkEdit.DELETE_LAYER))
        assertTrue(state.executeArtworkEdit(ArtworkEdit.DELETE_LAYER, confirmed = true))
        assertEquals(listOf("shadow"), state.scene.layers.map { it.id })
        assertEquals("shadow", state.activeLayerId)
        assertEquals(listOf("shadow", "shadow", "shadow"), state.frameActiveLayerIds)
        assertEquals(listOf(21L, 20L), state.drawSpecsSnapshot.map { it.surfaceId })
        assertFalse(state.executeArtworkEdit(ArtworkEdit.DELETE_LAYER, confirmed = true))
    }

    @Test
    fun noopLayerMutationsDoNotDirtyTheDocument() {
        val state = studio()
        val before = state.project
        state.moveLayerDown("ink")
        state.renameLayer("ink", "Ink")
        state.setLayerOpacity("ink", 1f)
        assertEquals(before, state.project)
    }

    @Test fun canceledTouchPreviewPreservesHeldExposureAndDocumentRedo() {
        val state = studio()
        state.setFrame(2)
        state.setCurrentHold(4)
        assertTrue(state.undoDocumentEdit())
        val before = state.project
        val edits = state.editHistory
        val saved = state.buildExportDrawList(2)
        val original = state.drawSpecsSnapshot
        val preview = checkNotNull(state.prepareStroke(fingerDrawing = true))
        assertTrue(state.drawSpecsSnapshot.any { it.surfaceId == preview.targetSurfaceId })
        assertEquals(saved, state.buildExportDrawList(2))
        assertFalse(checkNotNull(preview.finishPreview)(false))
        assertTrue(before === state.project)
        assertEquals(original, state.drawSpecsSnapshot)
        assertEquals(11L, state.activeLayer.celAt(2)?.surfaceId)
        assertEquals(edits, state.editHistory)
        assertTrue(state.redoDocumentEdit())
        assertEquals(4, state.currentHold)
    }

    @Test fun successfulTouchCreatesOneUndoableCelAndStaleContactCannotReplaceIt() {
        val state = studio()
        state.setFrame(2)
        val stale = checkNotNull(state.prepareStroke(fingerDrawing = true))
        val id = checkNotNull(state.ensureActiveCel())
        assertNotEquals(stale.targetSurfaceId, id)
        assertFalse(checkNotNull(stale.finishPreview)(true))
        assertEquals(id, state.activeLayer.cels[2]?.surfaceId)
        assertTrue(state.undoDocumentEdit())
        val preview = checkNotNull(state.prepareStroke(fingerDrawing = true))
        assertTrue(checkNotNull(preview.finishPreview)(true))
        assertEquals(preview.targetSurfaceId, state.activeLayer.cels[2]?.surfaceId)
        assertTrue(state.undoDocumentEdit())
        assertNull(state.activeLayer.cels[2])
        assertFalse(state.undoDocumentEdit())
        assertTrue(state.redoDocumentEdit())
        assertEquals(preview.targetSurfaceId, state.activeLayer.cels[2]?.surfaceId)
    }

    @Test fun touchPreviewCannotBypassLayerProtectionOrFrameOwnership() {
        assertNull(studio(inkLocked = true).apply { setFrame(2) }.prepareStroke(true))
        assertNull(studio(inkVisible = false).apply { setFrame(2) }.prepareStroke(true))
        val state = studio()
        state.setFrame(2)
        val pending = checkNotNull(state.prepareStroke(true))
        state.setFrame(1)
        assertFalse(checkNotNull(pending.finishPreview)(true))
        assertNull(state.activeLayer.cels[2])
        assertEquals(11L, state.activeLayer.cels[1]?.surfaceId)
    }
}
