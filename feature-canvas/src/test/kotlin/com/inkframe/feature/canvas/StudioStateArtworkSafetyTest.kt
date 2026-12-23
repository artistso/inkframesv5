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
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioStateArtworkSafetyTest {
    private fun studio(
        inkLocked: Boolean = false,
        inkVisible: Boolean = true,
        shadowLocked: Boolean = false,
    ): StudioState {
        val scene = Scene(
            id = "scene",
            name = "Scene",
            frameCount = 3,
            holds = listOf(2, 3, 1),
            layers = listOf(
                Layer(
                    id = "ink",
                    name = "Ink",
                    locked = inkLocked,
                    visible = inkVisible,
                    cels = mapOf(0 to Cel(surfaceId = 10L), 1 to Cel(surfaceId = 11L)),
                ),
                Layer(
                    id = "shadow",
                    name = "Shadow",
                    locked = shadowLocked,
                    cels = mapOf(0 to Cel(surfaceId = 20L), 1 to Cel(surfaceId = 21L)),
                ),
            ),
        )
        return StudioState().apply {
            replaceProject(
                Project(
                    id = "project",
                    name = "Project",
                    canvas = CanvasSpec(32, 32, 12),
                    scenes = listOf(scene),
                    activeSceneId = scene.id,
                ),
            )
        }
    }

    @Test
    fun hiddenActiveLayerStillAutoUnhidesWhenDrawing() {
        val state = studio(inkVisible = false)
        assertFalse(state.activeLayer.visible)
        val sid = state.ensureActiveCel()
        assertTrue(sid > 0L)
        assertTrue(state.activeLayer.visible)
    }

    @Test
    fun overwritePasteAndDuplicateRequireExplicitConfirmation() {
        val state = studio()
        state.copyCel()
        state.setFrame(1)
        val before = state.project
        assertTrue(state.artworkEditDecision(ArtworkEdit.PASTE_CEL) is ArtworkEditDecision.Confirm)
        assertFalse(state.requestArtworkEdit(ArtworkEdit.PASTE_CEL))
        assertEquals(before, state.project)
        assertTrue(state.pendingArtworkConfirm != null)
        state.cancelArtworkEdit()
        assertEquals(before, state.project)

        state.setFrame(0)
        assertTrue(state.artworkEditDecision(ArtworkEdit.DUPLICATE_CEL) is ArtworkEditDecision.Confirm)
        assertFalse(state.requestArtworkEdit(ArtworkEdit.DUPLICATE_CEL))
        assertEquals(before, state.project)
        assertTrue(state.confirmArtworkEdit())
        assertEquals(1, state.currentFrame)
        assertNotEquals(10L, state.activeLayer.cels[1]!!.surfaceId)
        assertNotEquals(11L, state.activeLayer.cels[1]!!.surfaceId)
    }

    @Test
    fun pasteOntoAnEmptyFrameDoesNotNeedConfirmation() {
        val state = studio()
        state.copyCel()
        state.setFrame(2)
        assertEquals(ArtworkEditDecision.Ready, state.artworkEditDecision(ArtworkEdit.PASTE_CEL))
        assertTrue(state.requestArtworkEdit(ArtworkEdit.PASTE_CEL))
        assertTrue(state.activeLayer.cels.containsKey(2))
    }

    @Test
    fun frameDeleteCannotDiscardLockedArtworkOnAnotherLayer() {
        val state = studio(shadowLocked = true)
        val before = state.project
        assertTrue(state.artworkEditDecision(ArtworkEdit.DELETE_FRAME) is ArtworkEditDecision.Blocked)
        assertFalse(state.requestArtworkEdit(ArtworkEdit.DELETE_FRAME))
        state.removeFrame()
        assertEquals(before, state.project)
    }

    @Test
    fun clearAndFrameDeletionRequireConfirmation() {
        val state = studio()
        val before = state.project
        assertFalse(state.requestArtworkEdit(ArtworkEdit.CLEAR_CEL))
        assertFalse(state.requestArtworkEdit(ArtworkEdit.DELETE_FRAME))
        assertEquals(before, state.project)
        assertTrue(state.requestArtworkEdit(ArtworkEdit.CLEAR_CEL).not())
        assertTrue(state.confirmArtworkEdit())
        assertFalse(state.activeLayer.cels.containsKey(0))
        assertFalse(state.requestArtworkEdit(ArtworkEdit.DELETE_FRAME))
        assertTrue(state.confirmArtworkEdit())
        assertEquals(2, state.scene.frameCount)
        assertEquals(11L, state.activeLayer.cels[0]!!.surfaceId)
        assertEquals(listOf(3, 1), state.scene.holds)
    }

    @Test
    fun confirmRechecksTheDocumentAfterTheArtistMovesAway() {
        val state = studio()
        assertFalse(state.requestArtworkEdit(ArtworkEdit.CLEAR_CEL))
        state.setFrame(1)
        assertFalse(state.confirmArtworkEdit())
        assertTrue(state.activeLayer.cels.containsKey(0))
        assertTrue(state.activeLayer.cels.containsKey(1))
    }

    @Test
    fun layerDeleteRequiresConfirmationAndProtectsTheLastLayer() {
        val state = studio()
        assertFalse(state.requestArtworkEdit(ArtworkEdit.DELETE_LAYER))
        assertTrue(state.confirmArtworkEdit())
        assertEquals(listOf("shadow"), state.scene.layers.map { it.id })
        assertEquals("shadow", state.activeLayerId)
        assertFalse(state.requestArtworkEdit(ArtworkEdit.DELETE_LAYER))
        assertEquals(1, state.scene.layers.size)
    }
}
