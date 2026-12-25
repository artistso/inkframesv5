package com.inkframe.feature.canvas

import com.inkframe.core.model.BlendMode
import com.inkframe.core.model.Cel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TweenAndEyedropperTest {

    @Test
    fun insertInBetweenRequiresTwoFramesAndRepeatsForMoreTweens() {
        val state = StudioState()
        // New project has 1 frame -> refuses cleanly
        assertFalse(state.insertInBetweenFrame())

        // Add a second frame and ink cels on both frames
        val layerId = state.activeLayerId
        state.updateLayer(layerId) { it.copy(cels = mapOf(0 to Cel(surfaceId = 500L))) }
        state.insertFrame() // now 2 frames, currentFrame = 1
        state.updateLayer(layerId) { it.copy(cels = it.cels + (1 to Cel(surfaceId = 501L))) }
        state.setFrame(0)

        // First tap: inserts in-between at index 1 -> 3 frames total, selects frame 1
        assertTrue(state.insertInBetweenFrame())
        assertEquals(3, state.scene.frameCount)
        assertEquals(1, state.currentFrame)
        val firstTweenCel = state.activeLayer.cels[1]
        assertNotNull(firstTweenCel)
        assertEquals(500L, state.activeLayer.cels[0]?.surfaceId)
        assertEquals(501L, state.activeLayer.cels[2]?.surfaceId)

        // Tapping again produces another in-between between frame 1 and frame 2 -> 4 frames total!
        assertTrue(state.insertInBetweenFrame())
        assertEquals(4, state.scene.frameCount)
        assertEquals(2, state.currentFrame)
        assertNotNull(state.activeLayer.cels[2])
        assertEquals(501L, state.activeLayer.cels[3]?.surfaceId)
    }

    @Test
    fun eyedropperCurrentLayerOnlyIsolatesActiveLayerWithoutGhosts() {
        val state = StudioState()
        val bottomId = state.activeLayerId
        state.addLayer()
        val topId = state.activeLayerId

        state.updateLayer(bottomId) { it.copy(cels = mapOf(0 to Cel(surfaceId = 10L)), opacity = 0.8f) }
        state.updateLayer(topId) {
            it.copy(cels = mapOf(0 to Cel(surfaceId = 20L)), opacity = 0.5f, blendMode = BlendMode.MULTIPLY)
        }

        // Default: samples all visible layers
        val allSpecs = state.buildEyedropperSpecs()
        assertEquals(2, allSpecs.size)
        assertEquals(listOf(10L, 20L), allSpecs.map { it.surfaceId })

        // Current layer alone: samples ONLY topId at 1.0 opacity & NORMAL blend
        state.interfacePrefs = state.interfacePrefs.copy(eyedropperCurrentLayerOnly = true)
        val singleSpecs = state.buildEyedropperSpecs()
        assertEquals(1, singleSpecs.size)
        assertEquals(20L, singleSpecs[0].surfaceId)
        assertEquals(1f, singleSpecs[0].opacity, 1e-4f)
        assertEquals(0, singleSpecs[0].blendOrdinal)
    }
}
