package com.inkframe.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reference-vector tests for [BlendMath]. Expected values are hand-computed from the
 * W3C compositing equations and MUST agree with `composite.frag`, `blend.comp`, and
 * the C++ host tests in `native/engine/tests/host_test.cpp` — one table, three
 * implementations. Base (0.2, 0.4, 0.6), source (0.8, 0.5, 0.2) unless stated.
 */
class BlendMathTest {

    private fun rgb(r: Float, g: Float, b: Float) = RgbaColor(r, g, b, 1f)

    private fun assertRgb(expected: Triple<Float, Float, Float>, actual: RgbaColor) {
        assertEquals(expected.first, actual.r, 1e-4f)
        assertEquals(expected.second, actual.g, 1e-4f)
        assertEquals(expected.third, actual.b, 1e-4f)
    }

    private val base = rgb(0.2f, 0.4f, 0.6f)
    private val src = rgb(0.8f, 0.5f, 0.2f)

    @Test
    fun separableModesMatchHandComputedValues() {
        assertRgb(Triple(0.8f, 0.5f, 0.2f), BlendMath.blend(base, src, BlendMode.NORMAL))
        assertRgb(Triple(0.16f, 0.2f, 0.12f), BlendMath.blend(base, src, BlendMode.MULTIPLY))
        assertRgb(Triple(0.84f, 0.7f, 0.68f), BlendMath.blend(base, src, BlendMode.SCREEN))
        assertRgb(Triple(0.32f, 0.4f, 0.36f), BlendMath.blend(base, src, BlendMode.OVERLAY))
        assertRgb(Triple(1f, 0.9f, 0.8f), BlendMath.blend(base, src, BlendMode.ADD))
        assertRgb(Triple(0.2f, 0.4f, 0.2f), BlendMath.blend(base, src, BlendMode.DARKEN))
        assertRgb(Triple(0.8f, 0.5f, 0.6f), BlendMath.blend(base, src, BlendMode.LIGHTEN))
        assertRgb(Triple(0.6f, 0.1f, 0.4f), BlendMath.blend(base, src, BlendMode.DIFFERENCE))
        assertRgb(Triple(0.68f, 0.5f, 0.56f), BlendMath.blend(base, src, BlendMode.EXCLUSION))
    }

    @Test
    fun burnDodgeAndLinearModesHandleEdges() {
        // Color burn: 1 - (1-b)/s per channel.
        assertRgb(
            Triple(0.8f, 0.6f, 0.4f),
            BlendMath.blend(rgb(0.9f, 0.8f, 0.7f), rgb(0.5f, 0.5f, 0.5f), BlendMode.COLOR_BURN),
        )
        // Color dodge: b/(1-s), clamped at 1.
        assertEquals(0.4f, BlendMath.blendChannel(BlendMode.COLOR_DODGE, 0.2f, 0.5f), 1e-4f)
        assertEquals(1f, BlendMath.blendChannel(BlendMode.COLOR_DODGE, 0.9f, 0.5f), 1e-4f)
        assertEquals(1f, BlendMath.blendChannel(BlendMode.COLOR_DODGE, 0.5f, 1f), 1e-4f)
        assertEquals(0f, BlendMath.blendChannel(BlendMode.COLOR_BURN, 0.5f, 0f), 1e-4f)
        // Linear burn clamps below zero.
        assertEquals(0f, BlendMath.blendChannel(BlendMode.LINEAR_BURN, 0.2f, 0.3f), 1e-4f)
        assertEquals(0.3f, BlendMath.blendChannel(BlendMode.LINEAR_BURN, 0.9f, 0.4f), 1e-4f)
    }

    @Test
    fun softHardAndVividLightFollowTheirCurves() {
        // Pegtop soft light is the identity at s = 0.5.
        assertEquals(0.25f, BlendMath.blendChannel(BlendMode.SOFT_LIGHT, 0.25f, 0.5f), 1e-4f)
        assertEquals(0.0625f, BlendMath.blendChannel(BlendMode.SOFT_LIGHT, 0.25f, 0f), 1e-4f)
        assertEquals(0.4375f, BlendMath.blendChannel(BlendMode.SOFT_LIGHT, 0.25f, 1f), 1e-4f)
        // Hard light swaps overlay's branch onto the source.
        assertEquals(0.68f, BlendMath.blendChannel(BlendMode.HARD_LIGHT, 0.2f, 0.8f), 1e-4f)
        assertEquals(0.32f, BlendMath.blendChannel(BlendMode.HARD_LIGHT, 0.8f, 0.2f), 1e-4f)
        // Vivid light: burn below mid-source, dodge above.
        assertEquals(0.6f, BlendMath.blendChannel(BlendMode.VIVID_LIGHT, 0.8f, 0.25f), 1e-4f)
        assertEquals(0.4f, BlendMath.blendChannel(BlendMode.VIVID_LIGHT, 0.2f, 0.75f), 1e-4f)
    }

    @Test
    fun hslModesMatchW3cReferenceValues() {
        // Hand-computed with W3C Lum = 0.3R+0.59G+0.11B, Sat = max-min.
        // Lum(base)=0.362, Lum(src)=0.557, Sat(base)=0.4, Sat(src)=0.6.
        assertRgb(Triple(0.524f, 0.324f, 0.124f), BlendMath.blend(base, src, BlendMode.HUE))
        assertRgb(Triple(0.119f, 0.419f, 0.719f), BlendMath.blend(base, src, BlendMode.SATURATION))
        assertRgb(Triple(0.605f, 0.305f, 0.005f), BlendMath.blend(base, src, BlendMode.COLOR))
        assertRgb(Triple(0.395f, 0.595f, 0.795f), BlendMath.blend(base, src, BlendMode.LUMINOSITY))
    }

    @Test
    fun everyModeStaysInGamutAndDefinesAllEntries() {
        assertEquals(19, BlendMode.entries.size)
        for (mode in BlendMode.entries) {
            val out = BlendMath.blend(base, src, mode)
            assertTrue("$mode r in gamut", out.r in 0f..1f)
            assertTrue("$mode g in gamut", out.g in 0f..1f)
            assertTrue("$mode b in gamut", out.b in 0f..1f)
            assertTrue("$mode has a label", mode.displayName.isNotBlank())
        }
        // Historic labels/ordinals are persistence- and shader-visible: pin them.
        assertEquals("Normal", BlendMode.NORMAL.displayName)
        assertEquals("Multiply", BlendMode.MULTIPLY.displayName)
        assertEquals("Difference", BlendMode.DIFFERENCE.displayName)
        assertEquals("Linear Dodge", BlendMode.ADD.displayName)
        assertEquals(0, BlendMode.NORMAL.ordinal)
        assertEquals(7, BlendMode.DIFFERENCE.ordinal)
        assertEquals(18, BlendMode.LUMINOSITY.ordinal)
    }

    @Test
    fun compositeOverMirrorsShaderAlphaMath() {
        // Opaque base: blended colour fully replaces at src alpha 1, any mode.
        val opaque = BlendMath.compositeOver(rgb(0.2f, 0.4f, 0.6f), src, BlendMode.MULTIPLY, 1f)
        assertRgb(Triple(0.16f, 0.2f, 0.12f), opaque)
        assertEquals(1f, opaque.a, 1e-4f)
        // Zero opacity is an exact no-op; transparent base shows the source.
        val untouched = BlendMath.compositeOver(base, src, BlendMode.HUE, 0f)
        assertEquals(base, untouched)
        val onClear = BlendMath.compositeOver(RgbaColor.TRANSPARENT, src, BlendMode.HUE, 1f)
        assertRgb(Triple(0.8f, 0.5f, 0.2f), onClear)
        assertEquals(1f, onClear.a, 1e-4f)
    }

    @Test
    fun webKeysResolveAndUnknownKeysFailClosed() {
        assertEquals(BlendMode.COLOR_DODGE, FrameLocalCompositor.requireSupportedKey("color-dodge"))
        assertEquals(BlendMode.ADD, FrameLocalCompositor.requireSupportedKey("linear-dodge"))
        assertEquals(BlendMode.LUMINOSITY, FrameLocalCompositor.requireSupportedKey("luminosity"))
        val error = runCatching { FrameLocalCompositor.requireSupportedKey("no-such-mode") }.exceptionOrNull()
        assertTrue(error is FrameLocalCompositor.UnsupportedBlendException)
    }
}
