package com.inkframe.feature.canvas

import com.inkframe.core.model.Cel
import com.inkframe.core.model.InkFrameDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Undo, clipboard and lock behaviour of timeline edits, without a GL engine. */
class StudioStateHistoryTest {

    private fun state() = StudioState().apply { replaceProject(InkFrameDefaults.newProject()) }

    @Test
    fun timelineEditsAreUndoableAndRestoreThePlayhead() {
        val state = state()
        state.ensureActiveCel()
        state.insertFrame()
        state.setCurrentHold(3)
        assertEquals(listOf(1, 3), state.scene.holds)

        assertTrue(state.undoStructuralFallback())
        assertEquals(listOf(1, 1), state.scene.holds)
        assertTrue(state.undoStructuralFallback())
        assertEquals(1, state.scene.frameCount)
        assertEquals(0, state.currentFrame)

        assertTrue(state.redoStructuralFallback())
        assertTrue(state.redoStructuralFallback())
        assertEquals(listOf(1, 3), state.scene.holds)
        assertEquals(1, state.currentFrame)
    }

    @Test
    fun redoOfAddLayerKeepsCelsThatStrokesPlacedOnItLater() {
        val state = state()
        state.addLayer("Ink")
        val surfaceId = state.ensureActiveCel()

        state.undoStructuralFallback()
        assertEquals(1, state.scene.layers.size)
        state.redoStructuralFallback()
        assertEquals("the redone stroke needs its cel back", surfaceId, state.activeLayer.cels[0]?.surfaceId)
    }

    @Test
    fun undoRestoresLayerSettingsInHistoryOrder() {
        val state = state()
        val base = state.activeLayerId
        state.addLayer("Ink")
        state.setLayerOpacity(base, 0.4f)
        state.renameLayer(base, "Rough")

        assertTrue(state.undoStructuralFallback())
        assertEquals("Layer 1", state.scene.layers.first().name)
        assertEquals(0.4f, state.scene.layers.first().opacity, 0f)
        assertTrue(state.undoStructuralFallback())
        assertEquals(1f, state.scene.layers.first().opacity, 0f)
        assertTrue(state.undoStructuralFallback())
        assertEquals(1, state.scene.layers.size)
    }

    @Test
    fun undoingAStrokesNewCelRevealsTheHeldDrawingAgain() {
        val state = state()
        val held = state.ensureActiveCel()
        state.insertFrame()
        val placed = Cel(surfaceId = 99L)
        val command = state.placeCelCommand(state.activeLayerId, state.currentFrame, placed)

        command.apply()
        assertEquals(99L, state.drawSpecsSnapshot.last().surfaceId)
        command.revert()
        assertEquals(held, state.drawSpecsSnapshot.last().surfaceId)
        assertFalse(state.hasCelAtCurrentFrame)
        command.apply()
        assertEquals(placed, state.activeLayer.cels[state.currentFrame])
    }

    @Test
    fun undoBeforeFinishDoesNotInstallAHeldFrameCel() {
        val state = state()
        val held = state.ensureActiveCel()
        state.insertFrame()
        val stroke = state.prepareStroke()
        stroke.onPixelsCommitted()
        val command = state.placeCelCommand(
            state.activeLayerId,
            state.currentFrame,
            Cel(surfaceId = stroke.targetSurfaceId),
        )

        command.revert()
        assertFalse(stroke.finish(true))
        assertEquals(held, state.drawSpecsSnapshot.last().surfaceId)
        assertFalse(state.hasCelAtCurrentFrame)
        assertFalse(state.prepareSave(state.project)().activeScene!!.layers.first().cels.containsKey(state.currentFrame))
    }

    @Test
    fun oldHistoryCannotChangeAReplacedProject() {
        val state = state()
        val command = state.placeCelCommand(state.activeLayerId, 0, Cel(surfaceId = 5L))
        val next = InkFrameDefaults.newProject()
        state.replaceProject(next)
        command.apply()
        assertEquals(next, state.project)
    }

    @Test
    fun renderSnapshotFollowsEveryPlayheadMove() {
        val state = state()
        val first = state.ensureActiveCel()
        state.duplicateCelToNextFrame()
        val second = state.activeLayer.cels.getValue(1).surfaceId
        assertEquals(second, state.drawSpecsSnapshot.last().surfaceId)

        state.removeFrame()
        assertEquals(0, state.currentFrame)
        assertEquals(first, state.drawSpecsSnapshot.last().surfaceId)

        state.addLayer("Empty")
        state.moveCel(0, 0)
        assertEquals(state.buildDrawList(), state.drawSpecsSnapshot)
    }

    @Test
    fun clipboardOwnsItsPixels() {
        val state = state()
        val source = state.ensureActiveCel()
        state.copyCel()
        val copied = state.clipboardCel!!.surfaceId
        assertNotEquals("later drawing must not change the copy", source, copied)

        state.insertFrame()
        state.pasteCel()
        val pasted = state.activeLayer.cels.getValue(1).surfaceId
        assertTrue(pasted != source && pasted != copied)

        state.setFrame(0)
        state.cutCel()
        assertNull(state.activeLayer.cels[0])
        assertNotEquals(source, state.clipboardCel!!.surfaceId)
        state.undoStructuralFallback()
        assertEquals(source, state.activeLayer.cels[0]?.surfaceId)
    }

    @Test
    fun lockedLayersRefuseCelEditsAndSayWhy() {
        val state = state()
        state.ensureActiveCel()
        state.copyCel()
        state.insertFrame()
        state.setFrame(0)
        val id = state.activeLayerId
        state.toggleLayerLocked(id)
        val before = state.scene

        state.pasteCel()
        state.cutCel()
        state.clearCelAtCurrentFrame()
        state.moveCel(0, 1)
        state.duplicateCelToNextFrame()
        assertEquals(before, state.scene)
        assertTrue(state.problemMessage!!.endsWith("IS LOCKED"))

        state.addLayer("Upper")
        assertFalse(state.mergeLayerDown(state.activeLayerId))
        state.deleteLayer(id)
        assertEquals(2, state.scene.layers.size)
    }

    @Test
    fun latePlaybackSkipsFramesInsteadOfSlowingDown() {
        val state = state()
        repeat(4) { state.insertFrame() }
        state.togglePlay()
        state.advancePlayback(3)
        assertEquals(3, state.currentFrame)
    }
}
