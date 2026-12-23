package com.inkframe.feature.canvas

import com.inkframe.core.model.InkFrameDefaults
import com.inkframe.core.model.ProjectPackage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class StudioStateLayerAndVisibilityTest {

    @Test
    fun studioStateStartsOnCanonicalGlassHorizonDocumentWithoutUntitledPlaceholder() {
        val state = StudioState()
        assertEquals(InkFrameDefaults.DEFAULT_PROJECT_NAME, state.project.name)
        assertEquals(InkFrameDefaults.DEFAULT_WIDTH_PX, state.project.canvas.widthPx)
        assertEquals(InkFrameDefaults.DEFAULT_HEIGHT_PX, state.project.canvas.heightPx)
        assertEquals(InkFrameDefaults.DEFAULT_FPS, state.project.canvas.fps)
        assertEquals(InkFrameDefaults.DEFAULT_PAPER.toArgb(), state.project.canvas.backgroundColor.toArgb())
    }

    @Test
    fun ensureActiveCelAutoUnhidesHiddenActiveLayerSoStrokesRemainVisible() {
        val state = StudioState()
        state.toggleLayerVisible(state.activeLayerId)
        assertFalse(state.activeLayer.visible)

        val sid = state.ensureActiveCel()
        assertTrue(sid > 0L)
        assertTrue("Drawing on a hidden active layer must auto-unhide it", state.activeLayer.visible)
        assertEquals(1, state.drawSpecsSnapshot.size)
    }

    @Test
    fun duplicateMergeAndReorderLayersPreserveStructure() {
        val state = StudioState()
        val bottomId = state.activeLayerId
        val bottomSid = state.ensureActiveCel()

        state.duplicateLayer(bottomId)
        assertEquals(2, state.scene.layers.size)
        val duplicatedLayer = state.activeLayer
        assertNotEquals(bottomId, duplicatedLayer.id)
        assertNotEquals(bottomSid, duplicatedLayer.cels[0]?.surfaceId)

        assertTrue(state.mergeLayerDown(duplicatedLayer.id))
        assertEquals(1, state.scene.layers.size)
        assertEquals(bottomId, state.activeLayerId)

        state.addLayer("Top")
        val topId = state.activeLayerId
        state.moveLayerTo(topId, 0)
        assertEquals(topId, state.scene.layers.first().id)
    }

    @Test
    fun projectPackageInvokesOnDocumentLoadedBeforeDecodingCels() {
        val state = StudioState()
        val sid = state.ensureActiveCel()
        val events = ArrayList<String>()
        val out = ByteArrayOutputStream()
        val fakeEncodeIo = object : ProjectPackage.CelImageIO {
            override fun encode(surfaceId: Long): ByteArray? = byteArrayOf(1, 2, 3, 4)
            override fun decode(surfaceId: Long, bytes: ByteArray) {
                events.add("decode:$surfaceId")
            }
        }
        ProjectPackage.write(state.project, fakeEncodeIo, out)

        val loaded = ProjectPackage.read(
            io = fakeEncodeIo,
            input = ByteArrayInputStream(out.toByteArray()),
            onDocumentLoaded = { doc ->
                events.add("header:${doc.canvas.widthPx}x${doc.canvas.heightPx}")
            },
        )
        assertEquals(1024, loaded.canvas.widthPx)
        assertEquals(listOf("header:1024x768", "decode:$sid"), events)
    }

    @Test
    fun structuralLayerOperationsAreUndoableAndRedoableInOneStep() {
        val state = StudioState()
        val baseId = state.activeLayerId

        // 1. Add layer + undo + redo
        state.addLayer("Sketch")
        val sketchId = state.activeLayerId
        assertEquals(2, state.scene.layers.size)
        assertTrue(state.canUndo)
        assertTrue(state.undoStructuralFallback())
        assertEquals(1, state.scene.layers.size)
        assertEquals(baseId, state.activeLayerId)
        assertTrue(state.canRedo)
        assertTrue(state.redoStructuralFallback())
        assertEquals(2, state.scene.layers.size)
        assertEquals(sketchId, state.activeLayerId)

        // 2. Reorder + undo
        state.moveLayerTo(sketchId, 0)
        assertEquals(sketchId, state.scene.layers.first().id)
        assertTrue(state.undoStructuralFallback())
        assertEquals(baseId, state.scene.layers.first().id)

        // 3. Delete layer + undo restores layer & active selection
        state.deleteLayer(sketchId)
        assertEquals(1, state.scene.layers.size)
        assertTrue(state.undoStructuralFallback())
        assertEquals(2, state.scene.layers.size)
        assertEquals(sketchId, state.activeLayerId)

        // 4. Merge layer down + undo restores both layers
        assertTrue(state.mergeLayerDown(sketchId))
        assertEquals(1, state.scene.layers.size)
        assertTrue(state.undoStructuralFallback())
        assertEquals(2, state.scene.layers.size)
        assertEquals(sketchId, state.activeLayerId)
    }
}
