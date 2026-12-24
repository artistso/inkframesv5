package com.inkframe.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameLocalCompositorTest {
    @Test
    fun eachFrameUsesItsOwnStackOpacityVisibilityAndBlend() {
        val layers = listOf(
            source("Bottom", opacity = 1f, blend = BlendMode.NORMAL, surfaces = mapOf(0 to 10L, 1 to 11L)),
            source("Wash", opacity = 0.5f, blend = BlendMode.MULTIPLY, surfaces = mapOf(0 to 20L), holdPrevious = false),
            source("Hidden", opacity = 1f, blend = BlendMode.SCREEN, surfaces = mapOf(0 to 30L, 1 to 31L), visible = false),
            source("Clear", opacity = 0f, blend = BlendMode.ADD, surfaces = mapOf(1 to 40L)),
        )
        val frame0 = FrameLocalCompositor.stackAt(layers, 0)
        assertEquals(listOf(10L, 20L), frame0.map { it.surfaceId })
        assertEquals(BlendMode.MULTIPLY, frame0[1].blendMode)
        assertEquals(0.5f, frame0[1].opacity, 0.0001f)

        val frame1 = FrameLocalCompositor.stackAt(layers, 1)
        assertEquals(listOf(11L), frame1.map { it.surfaceId })
        assertEquals(0f, frame1.single().tintStrength, 0f)
    }

    @Test
    fun exposureSheetHoldStaysAvailableWhenRequested() {
        val layers = listOf(source("Ink", surfaces = mapOf(0 to 7L), holdPrevious = true))
        assertEquals(7L, FrameLocalCompositor.stackAt(layers, 2).single().surfaceId)
    }

    @Test
    fun onionSkinAndExportShareTheFrameStack() {
        val layers = listOf(
            source("Bottom", surfaces = mapOf(0 to 1L, 1 to 2L)),
            source("Top", opacity = 0.5f, blend = BlendMode.SCREEN, surfaces = mapOf(0 to 3L), holdPrevious = false),
        )
        val exported = FrameLocalCompositor.exportFrame(layers, 0)
        val live = FrameLocalCompositor.liveFrame(
            layers = layers,
            frameCount = 2,
            currentFrame = 1,
            onion = OnionSkinSettings(enabled = true, framesBefore = 1, framesAfter = 0),
        )
        assertEquals(exported.map { it.surfaceId }, listOf(1L, 3L))
        assertEquals(listOf(1L, 3L, 2L), live.map { it.surfaceId })
        assertEquals(0.35f, live[0].opacity, 0.0001f)
        assertEquals(0.5f * 0.35f, live[1].opacity, 0.0001f)
        assertEquals(BlendMode.SCREEN, live[1].blendMode)
        assertTrue(live[0].tintStrength > 0f)
        assertEquals(0f, live.last().tintStrength, 0f)
        assertEquals(
            FrameLocalCompositor.exportFrame(layers, 1).map { it.surfaceId },
            FrameLocalCompositor.liveFrame(layers, 2, 1, OnionSkinSettings(enabled = false)).map { it.surfaceId },
        )
    }

    @Test
    fun unsupportedBlendFailsClosed() {
        // "linear-light" has no native compositor equivalent (color-dodge does).
        val error = runCatching { FrameLocalCompositor.requireSupportedKey("linear-light") }.exceptionOrNull()
        assertTrue(error is FrameLocalCompositor.UnsupportedBlendException)
        assertTrue(error!!.message!!.contains("linear-light"))
    }

    private fun source(
        name: String,
        opacity: Float = 1f,
        blend: BlendMode = BlendMode.NORMAL,
        surfaces: Map<Int, Long>,
        visible: Boolean = true,
        holdPrevious: Boolean = false,
    ) = FrameLocalCompositor.LayerSource(visible, opacity, blend, holdPrevious, surfaces)
}
