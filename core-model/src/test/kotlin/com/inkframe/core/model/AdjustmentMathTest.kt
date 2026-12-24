package com.inkframe.core.model

import com.inkframe.core.common.Vec2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdjustmentMathTest {

    @Test
    fun bezierLinearIsIdentityAndEndpointsAreFixed() {
        val linear = AdjustmentMath.CubicBezier.LINEAR
        assertEquals(0f, linear.evaluate(0f), 1e-4f)
        assertEquals(1f, linear.evaluate(1f), 1e-4f)
        assertEquals(0.37f, linear.evaluate(0.37f), 1e-3f)
        assertEquals(0.5f, linear.evaluate(0.5f), 1e-3f)
    }

    @Test
    fun bezierEaseCurveIsMonotonicAndPullsMidpointDown() {
        // Control points bow below the diagonal: input 0.5 maps below 0.5.
        val ease = AdjustmentMath.CubicBezier(0.42f, 0f, 0.58f, 0.2f)
        var previous = -1f
        for (i in 0..20) {
            val y = ease.evaluate(i / 20f)
            assertTrue("monotonic at $i", y >= previous - 1e-4f)
            assertTrue(y in 0f..1f)
            previous = y
        }
        assertTrue(ease.evaluate(0.5f) < 0.5f)
        assertEquals(0f, ease.evaluate(0f), 1e-4f)
        assertEquals(1f, ease.evaluate(1f), 1e-4f)
    }

    @Test
    fun toneCurveIdentityAndLift() {
        val identity = AdjustmentMath.ToneCurve(AdjustmentMath.ToneCurve.IDENTITY_POINTS)
        for (v in listOf(0, 17, 128, 255)) assertEquals(v, identity.applyChannel(v))
        // Raising the mid point lifts mid-tones; endpoints stay pinned by clamping.
        val lifted = AdjustmentMath.ToneCurve(
            listOf(Vec2(0f, 0f), Vec2(0.5f, 0.75f), Vec2(1f, 1f)),
        )
        assertEquals(0, lifted.applyChannel(0))
        assertEquals(255, lifted.applyChannel(255))
        assertTrue(lifted.applyChannel(128) > 160)
    }

    @Test
    fun curvesApplyPerChannelAndLeaveAlphaAlone() {
        val curves = AdjustmentMath.Curves(
            red = AdjustmentMath.ToneCurve(listOf(Vec2(0f, 0f), Vec2(1f, 0.5f))),
        )
        val out = curves.applyToArgb(0x80FF8040.toInt())
        assertEquals(0x80, (out ushr 24) and 0xFF)
        assertEquals(128, (out ushr 16) and 0xFF) // 255 * 0.5 = 127.5 -> 127 or 128
        assertEquals(0x40, out and 0xFF) // blue identity: 0x40 unchanged
    }

    @Test
    fun levelsGammaAndRangeMapping() {
        assertEquals(128, AdjustmentMath.Levels.IDENTITY.applyChannel(128))
        val gamma2 = AdjustmentMath.Levels(gamma = 2f)
        // (128/255)^(1/2) * 255 = 180.7, rounded to nearest = 181.
        assertEquals(181, gamma2.applyChannel(128))
        val cropped = AdjustmentMath.Levels(inBlack = 10, inWhite = 210)
        assertEquals(0, cropped.applyChannel(5))
        assertEquals(255, cropped.applyChannel(250))
        assertEquals(128, cropped.applyChannel(110)) // midpoint of 10..210
        val invertedOut = AdjustmentMath.Levels(outBlack = 255, outWhite = 0)
        assertEquals(255, invertedOut.applyChannel(0))
        assertEquals(0, invertedOut.applyChannel(255))
    }

    @Test
    fun hsbHueRotationTurnsRedToGreen() {
        val red = RgbaColor(1f, 0f, 0f)
        val green = AdjustmentMath.HsbAdjust(hueShiftDeg = 120f).apply(red)
        assertEquals(0f, green.r, 0.02f)
        assertEquals(1f, green.g, 0.02f)
        assertEquals(0f, green.b, 0.02f)
        val grey = AdjustmentMath.HsbAdjust(saturationScale = 0f)
            .apply(RgbaColor(0.8f, 0.2f, 0.2f))
        assertTrue("saturation 0 must equalise channels", grey.r == grey.g && grey.g == grey.b)
    }

    @Test
    fun gaussianBlurSpreadsAnImpulseEvenly() {
        val px = IntArray(9) { 0xFF000000.toInt() }
        px[4] = 0xFFFFFFFF.toInt() // centre of 3x3
        AdjustmentMath.gaussianBlur(px, 3, 3, radius = 1)
        val centreR = (px[4] ushr 16) and 0xFF
        val cornerR = (px[0] ushr 16) and 0xFF
        assertTrue("centre should keep a share, was $centreR", centreR in 40..120)
        assertTrue("corners should receive a share, was $cornerR", cornerR in 5..80)
        assertEquals(255, (px[4] ushr 24) and 0xFF) // opaque stays opaque
        // Radius 0 is a no-op.
        val untouched = IntArray(9) { 0xFF112233.toInt() }
        AdjustmentMath.gaussianBlur(untouched, 3, 3, radius = 0)
        assertTrue(untouched.all { it == 0xFF112233.toInt() })
    }
}
