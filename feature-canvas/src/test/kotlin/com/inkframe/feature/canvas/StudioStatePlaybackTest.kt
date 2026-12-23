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

    @Test
    fun reorderKeepsImportedLayerDrawingAndExposureTogether() {
        val state = StudioState()
        val project = twoFrameProject()
        val scene = project.scenes.single()
        val layers = scene.layers + Layer(id = "shadow", name = "Shadow")
        state.replaceProject(project.copy(scenes = listOf(scene.copy(layers = layers))))
        state.bindFrameActiveLayers(listOf("layer", "shadow"))
        state.setFrame(1)
        state.moveFrame(0, 1)
        assertEquals(1, state.currentFrame)
        assertEquals("layer", state.activeLayerId)
        assertEquals(10L, state.activeLayer.cels[1]!!.surfaceId)
        assertEquals(4, state.currentHold)
        state.setFrame(0)
        assertEquals("shadow", state.activeLayerId)
        state.insertFrame()
        state.setFrame(2)
        assertEquals("layer", state.activeLayerId)
        state.removeFrame()
        assertEquals(listOf("shadow", "shadow"), state.frameActiveLayerIds)
    }

    @Test
    fun duplicateAtEndCanBeDraggedAndMirroredOnAnImportedTimeline() {
        val state = StudioState()
        state.replaceProject(twoFrameProject())
        state.bindFrameActiveLayers(listOf("layer", "layer"))
        state.moveFrame(0, 1)
        state.duplicateCelToNextFrame()
        state.moveFrame(2, 0)
        state.pingPongScene()
        state.reverseScene()
        assertEquals(4, state.frameActiveLayerIds.size)
        assertEquals(state.scene.frameCount, state.frameActiveLayerIds.size)
        assertTrue(state.frameActiveLayerIds.all { it == "layer" })
    }

    @Test
    fun invalidDropDoesNotMoveTheLastFrame() {
        val state = StudioState()
        state.replaceProject(twoFrameProject())
        val before = state.project
        state.moveFrame(0, 2)
        assertEquals(before, state.project)
    }

    @Test
    fun playbackHidesOnionGhostsAndStopRestoresThem() {
        val state = StudioState()
        val project = twoFrameProject()
        val scene = project.scenes.single()
        val ink = scene.layers.single().copy(
            cels = mapOf(0 to Cel(surfaceId = 10L), 1 to Cel(surfaceId = 20L)),
        )
        state.replaceProject(project.copy(scenes = listOf(scene.copy(layers = listOf(ink)))))
        val editing = state.drawSpecsSnapshot
        assertEquals(listOf(20L, 10L), editing.map { it.surfaceId })
        state.togglePlay()
        assertEquals(state.buildExportDrawList(0), state.drawSpecsSnapshot)
        assertFalse(state.advancePlayback())
        state.stop()
        assertEquals(editing, state.drawSpecsSnapshot)
    }

    @Test
    fun onionSettingsRefreshVisibleLayersAndExcludeHeldSurface() {
        val state = StudioState()
        val project = twoFrameProject()
        val scene = project.scenes.single()
        val ink = scene.layers.single().copy(holdPrevious = true)
        val shadow = Layer(id = "shadow", name = "Shadow", cels = mapOf(
            0 to Cel(surfaceId = 30L), 1 to Cel(surfaceId = 40L),
        ))
        state.replaceProject(project.copy(scenes = listOf(scene.copy(layers = listOf(ink, shadow)))))
        state.setFrame(1)
        assertEquals(listOf(10L, 40L), state.drawSpecsSnapshot.map { it.surfaceId })
        state.updateOnionSkin { it.copy(allVisibleLayers = true) }
        assertEquals(listOf(10L, 30L, 40L), state.drawSpecsSnapshot.map { it.surfaceId })
        state.updateOnionSkin { it.copy(enabled = false) }
        assertEquals(listOf(10L, 40L), state.drawSpecsSnapshot.map { it.surfaceId })
    }

    @Test
    fun manualSeekAndDrawingPausePlaybackAtStableFrame() {
        val state = StudioState()
        state.replaceProject(twoFrameProject())
        state.togglePlay()
        state.setFrame(1)
        assertFalse(state.isPlaying)
        assertEquals(1, state.currentFrame)
        state.togglePlay()
        assertTrue(state.isPlaying)
        val frame = state.currentFrame
        val surfaceId = state.ensureActiveCel()
        assertFalse(state.isPlaying)
        assertEquals(frame, state.currentFrame)
        assertEquals(surfaceId, state.activeLayer.cels[frame]!!.surfaceId)
    }

    @Test
    fun oneShotPreviewStopsAfterLastHoldAndRestoresEditing() {
        val state = StudioState()
        state.replaceProject(twoFrameProject())
        state.toggleLoop()
        state.togglePlay()
        state.advancePlayback(4)
        assertEquals(1, state.currentFrame)
        assertTrue(state.isPlaying)
        assertTrue(state.advancePlayback(1))
        assertFalse(state.isPlaying)
        assertEquals(1, state.currentFrame)
    }
}
