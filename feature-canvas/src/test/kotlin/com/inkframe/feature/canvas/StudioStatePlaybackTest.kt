package com.inkframe.feature.canvas

import com.inkframe.core.model.CanvasSpec
import com.inkframe.core.model.Cel
import com.inkframe.core.model.InkFrameDefaults
import com.inkframe.core.model.Layer
import com.inkframe.core.model.Project
import com.inkframe.core.model.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioStatePlaybackTest {
    @Test
    fun insertFrameAddsAfterCurrentAndExpandsPlaybackRange() {
        val state = StudioState()
        state.replaceProject(InkFrameDefaults.newProject())
        state.insertFrame()
        assertEquals(2, state.scene.frameCount)
        assertEquals(1, state.currentFrame)
        assertEquals(0..1, state.scene.playbackRange)
        assertEquals(listOf(1, 1), state.scene.holds)
    }

    @Test
    fun playbackRestartsAtRangeStartWhenPressedAtEnd() {
        val state = StudioState()
        state.replaceProject(InkFrameDefaults.newProject())
        state.insertFrame()
        state.togglePlay()
        assertTrue(state.isPlaying)
        assertEquals(0, state.currentFrame)
        state.stop()
        assertFalse(state.isPlaying)
    }

    @Test
    fun oneFrameProjectDoesNotPretendToPlay() {
        val state = StudioState()
        state.replaceProject(InkFrameDefaults.newProject())
        state.togglePlay()
        assertFalse(state.isPlaying)
        assertEquals("ADD AT LEAST 2 FRAMES TO PLAY", state.statusMessage)
    }

    @Test
    fun currentHoldCanBeAdjustedAndIsClamped() {
        val state = StudioState()
        state.replaceProject(InkFrameDefaults.newProject())
        state.adjustCurrentHold(2)
        assertEquals(3, state.currentHold)
        state.setCurrentHold(99)
        assertEquals(Scene.MAX_HOLD, state.currentHold)
        state.setCurrentHold(-4)
        assertEquals(Scene.MIN_HOLD, state.currentHold)
    }

    @Test
    fun playbackConsumesCurrentFrameHoldBeforeAdvancing() {
        val state = StudioState()
        state.replaceProject(InkFrameDefaults.newProject())
        state.insertFrame()
        state.setFrame(0)
        state.setCurrentHold(3)
        state.togglePlay()

        state.advancePlayback()
        assertEquals(0, state.currentFrame)
        state.advancePlayback()
        assertEquals(0, state.currentFrame)
        state.advancePlayback()
        assertEquals(1, state.currentFrame)
    }

    @Test
    fun duplicateCopiesPixelsIndependentlyAndPreservesHold() {
        val state = StudioState()
        state.replaceProject(twoFrameProject())
        state.setFrame(0)
        state.duplicateCelToNextFrame()

        assertEquals(1, state.currentFrame)
        assertEquals(4, state.currentHold)
        val source = state.activeLayer.cels[0]!!
        val duplicate = state.activeLayer.cels[1]!!
        assertNotEquals(source.surfaceId, duplicate.surfaceId)
    }

    @Test
    fun copyPasteCarriesExposureTiming() {
        val state = StudioState()
        state.replaceProject(twoFrameProject())
        state.setFrame(0)
        state.copyCel()
        state.setFrame(1)
        state.pasteCel()

        assertEquals(4, state.currentHold)
        val source = state.activeLayer.cels[0]!!
        val pasted = state.activeLayer.cels[1]!!
        assertNotEquals(source.surfaceId, pasted.surfaceId)
    }

    @Test
    fun cancelledStrokeRollsBackOnlyItsNewBlankCel() {
        val state = StudioState()
        state.replaceProject(InkFrameDefaults.newProject())
        assertFalse(state.hasCelAtCurrentFrame)

        val prepared = state.prepareActiveCel()
        assertTrue(prepared.wasCreated)
        assertTrue(state.hasCelAtCurrentFrame)

        prepared.rollback()
        assertFalse(state.hasCelAtCurrentFrame)
    }

    @Test
    fun cancelledStrokeNeverRemovesAnExistingCel() {
        val state = StudioState()
        state.replaceProject(twoFrameProject())
        val prepared = state.prepareActiveCel()

        assertFalse(prepared.wasCreated)
        prepared.rollback()

        assertTrue(state.hasCelAtCurrentFrame)
        assertEquals(10L, state.activeLayer.cels[0]?.surfaceId)
    }

    @Test
    fun noOpFillAndCancellationRestoreHeldExposureWithoutEditingTheProject() {
        val state = StudioState()
        val original = twoFrameProject()
        state.replaceProject(original)
        state.setFrame(1)
        repeat(2) {
            val attempt = state.prepareStroke()
            assertNotEquals(10L, attempt.targetSurfaceId)
            assertEquals(10L, state.buildExportDrawList(1).last().surfaceId)
            assertFalse(attempt.finish(false))
            assertFalse(state.hasCelAtCurrentFrame)
            assertEquals(10L, state.drawSpecsSnapshot.last().surfaceId)
            assertTrue(state.project === original)
        }
    }

    @Test
    fun overlappingContactsShareOneCelAndFirstCommitSurvivesLaterCancellation() {
        val state = StudioState()
        state.replaceProject(twoFrameProject())
        state.setFrame(1)
        val first = state.prepareStroke()
        val next = state.prepareStroke()
        assertEquals(first.targetSurfaceId, next.targetSurfaceId)
        assertTrue(first.finish(true))
        assertFalse(next.finish(false))
        assertFalse(first.finish(false))
        assertEquals(first.targetSurfaceId, state.activeLayer.cels[1]?.surfaceId)
    }

    @Test
    fun saveAtLiftSeesOnlyCommittedPixelsBeforeUiAcknowledgement() {
        val state = StudioState()
        state.replaceProject(twoFrameProject())
        state.setFrame(1)
        val target = state.prepareStroke()
        val save = state.prepareSave(state.project)
        assertFalse(save().activeScene!!.layers.first().cels.containsKey(1))
        target.onPixelsCommitted()
        assertEquals(target.targetSurfaceId, save().activeScene!!.layers.first().cels[1]?.surfaceId)
        assertFalse(state.hasCelAtCurrentFrame)
        target.finish(true)
        assertEquals(target.targetSurfaceId, state.activeLayer.cels[1]?.surfaceId)
    }

    @Test
    fun delayedResultCannotTouchReplacementEvenIfSurfaceIdsAreReused() {
        val state = StudioState()
        state.replaceProject(twoFrameProject())
        state.setFrame(1)
        val obsolete = state.prepareStroke()
        state.replaceProject(twoFrameProject())
        state.setFrame(1)
        val current = state.prepareStroke()
        assertEquals(obsolete.targetSurfaceId, current.targetSurfaceId)
        assertFalse(obsolete.finish(true))
        assertFalse(state.hasCelAtCurrentFrame)
        assertTrue(current.finish(true))
    }

    @Test
    fun hiddenLayerOnlyAutoRevealsForCommittedInkAndLockedLayerStaysUnchanged() {
        val state = StudioState()
        state.replaceProject(twoFrameProject())
        val id = state.activeLayerId
        state.toggleLayerVisible(id)
        assertFalse(state.activeLayer.visible)
        state.prepareStroke().finish(false)
        assertFalse(state.activeLayer.visible)
        state.prepareStroke().finish(true)
        assertTrue(state.activeLayer.visible)
        state.toggleLayerLocked(id)
        state.setFrame(1)
        assertTrue(state.prepareStroke().isLayerLocked)
        assertFalse(state.hasCelAtCurrentFrame)
    }

    @Test
    fun frameChangeRestoresTheImportedActiveLayer() {
        val state = StudioState()
        val ink = Layer(id = "ink", name = "Ink", holdPrevious = false)
        val shadow = Layer(id = "shadow", name = "Shadow", holdPrevious = false)
        val scene = Scene(
            id = "scene",
            name = "Scene",
            frameCount = 2,
            layers = listOf(ink, shadow),
            holds = listOf(1, 1),
        )
        state.replaceProject(
            Project(
                id = "project",
                name = "Project",
                canvas = CanvasSpec(8, 8, 12),
                scenes = listOf(scene),
                activeSceneId = scene.id,
            ),
        )
        state.bindFrameActiveLayers(listOf("ink", "shadow"))
        assertEquals("ink", state.activeLayerId)
        state.setFrame(1)
        assertEquals("shadow", state.activeLayerId)
        state.advancePlayback()
        assertEquals("ink", state.activeLayerId)
    }

    @Test
    fun manualSeekDrawingAndEditsPausePlayback() {
        val state = StudioState()
        state.replaceProject(twoFrameProject())
        state.togglePlay()
        assertTrue(state.isPlaying)
        state.setFrame(1)
        assertFalse(state.isPlaying)

        state.setFrame(0)
        state.togglePlay()
        assertTrue(state.isPlaying)
        state.prepareStroke()
        assertFalse(state.isPlaying)

        state.togglePlay()
        assertTrue(state.isPlaying)
        state.insertFrame()
        assertFalse(state.isPlaying)
    }

    @Test
    fun playbackHidesOnionGhostsAndPauseRestoresThem() {
        val state = StudioState()
        val layer = Layer(
            id = "layer",
            name = "Layer",
            cels = mapOf(0 to Cel(surfaceId = 10L), 1 to Cel(surfaceId = 11L), 2 to Cel(surfaceId = 12L)),
        )
        val scene = Scene(
            id = "scene",
            name = "Scene",
            frameCount = 3,
            layers = listOf(layer),
            holds = listOf(1, 1, 1),
        )
        state.replaceProject(
            Project(
                id = "project",
                name = "Project",
                canvas = CanvasSpec(32, 32, 12),
                scenes = listOf(scene),
                activeSceneId = scene.id,
            ),
        )
        state.onionSkin = state.onionSkin.copy(enabled = true, framesBefore = 1, framesAfter = 1)
        state.setFrame(1)
        val paused = state.buildDrawList().map { it.surfaceId }
        assertTrue(paused.contains(10L))
        assertTrue(paused.contains(11L))
        assertTrue(paused.contains(12L))

        state.togglePlay()
        val playing = state.buildDrawList().map { it.surfaceId }
        assertEquals(listOf(11L), playing)

        state.stop()
        val restored = state.buildDrawList().map { it.surfaceId }
        assertTrue(restored.contains(10L))
        assertTrue(restored.contains(12L))
    }

    private fun twoFrameProject(): Project {
        val layer = Layer(
            id = "layer",
            name = "Layer",
            cels = mapOf(0 to Cel(id = "cel", surfaceId = 10L)),
        )
        val scene = Scene(
            id = "scene",
            name = "Scene",
            frameCount = 2,
            layers = listOf(layer),
            holds = listOf(4, 1),
        )
        return Project(
            id = "project",
            name = "Project",
            canvas = CanvasSpec(320, 240, 12),
            scenes = listOf(scene),
            activeSceneId = scene.id,
        )
    }
}
