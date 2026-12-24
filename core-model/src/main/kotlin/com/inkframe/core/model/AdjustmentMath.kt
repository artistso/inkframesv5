package com.inkframe.core.model

import com.inkframe.core.common.Vec2
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Real-time adjustment math (HSB, curves, levels, blur) evaluated on CPU pixel arrays.
 *
 * These are the exact, unit-tested transforms the live adjustment preview applies to
 * dirty tiles before commit: the shader-side equivalents (saturation/luminance HSL
 * ops in `BlendMath`) share the same constants, and [ToneCurve]/[CubicBezier] are the
 * response LUTs the brush studio's pressure/size curves instantiate. Everything here
 * is pure Kotlin over 0..255 channel values — no Android, no GL — so the identical
 * code runs in tests, in CPU export flattening, and (via the native mirror) in the
 * Vulkan compute graph.
 */
object AdjustmentMath {

    // ---- Cubic Bézier response curves (brush pressure/size/opacity LUTs) -----------

    /**
     * Cubic Bézier with fixed endpoints (0,0) and (1,1) and control points
     * ([x1],[y1]), ([x2],[y2]) — the standard editor response curve. [evaluate]
     * inverts x(t) by Newton iteration (x control points are clamped to a monotone
     * arrangement, so inversion is total on 0..1) and returns y(t).
     */
    class CubicBezier(val x1: Float, val y1: Float, val x2: Float, val y2: Float) {
        init {
            require(x1 in 0f..1f && x2 in 0f..1f && y1 in 0f..1f && y2 in 0f..1f) {
                "control points must be within the unit square"
            }
        }

        fun evaluate(x: Float): Float {
            val target = x.coerceIn(0f, 1f)
            if (target <= 0f) return 0f
            if (target >= 1f) return 1f
            var t = target
            repeat(24) {
                val err = bezierX(t) - target
                if (abs(err) < 1e-6f) return bezierY(t).coerceIn(0f, 1f)
                val slope = bezierXSlope(t)
                t = if (abs(slope) < 1e-6f) {
                    // Flat spot: fall back to bisection-safe step toward the target side.
                    if (err > 0f) t * 0.5f else t + (1f - t) * 0.5f
                } else {
                    (t - err / slope).coerceIn(0f, 1f)
                }
            }
            return bezierY(t).coerceIn(0f, 1f)
        }

        private fun bezierX(t: Float): Float {
            val u = 1f - t
            return 3f * u * u * t * x1 + 3f * u * t * t * x2 + t * t * t
        }

        private fun bezierY(t: Float): Float {
            val u = 1f - t
            return 3f * u * u * t * y1 + 3f * u * t * t * y2 + t * t * t
        }

        private fun bezierXSlope(t: Float): Float {
            val u = 1f - t
            return 3f * u * u * x1 + 6f * u * t * (x2 - x1) + 3f * t * t * (1f - x2)
        }

        companion object {
            /** The identity curve y = x. */
            val LINEAR = CubicBezier(1f / 3f, 1f / 3f, 2f / 3f, 2f / 3f)
        }
    }

    // ---- Tone curves (RGB / luminance Curves adjustment) ---------------------------

    /**
     * A tone curve: control points in unit space ([Vec2.x] = input, [Vec2.y] = output),
     * interpolated with Catmull-Rom and sampled into a 256-entry LUT for fast per-pixel
     * application. Points are sorted by x; outside the end points the LUT clamps to the
     * nearest end output. A single point or an empty list is the identity.
     */
    class ToneCurve(points: List<Vec2>) {
        /** 256-entry lookup table, input channel value 0..255 → output 0..255. */
        val lut: IntArray

        init {
            val sorted = points.map {
                Vec2(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f))
            }.sortedBy { it.x }
            lut = IntArray(256) { i ->
                val x = i / 255f
                (sampleCurve(sorted, x) * 255f + 0.5f).toInt().coerceIn(0, 255)
            }
        }

        fun applyChannel(v: Int): Int = lut[v.coerceIn(0, 255)]

        private fun sampleCurve(points: List<Vec2>, x: Float): Float {
            if (points.isEmpty()) return x
            if (points.size == 1) return points[0].y
            if (x <= points.first().x) return points.first().y
            if (x >= points.last().x) return points.last().y
            var segment = 0
            while (segment < points.size - 2 && x > points[segment + 1].x) segment++
            val p1 = points[segment]
            val p2 = points[segment + 1]
            val p0 = points.getOrElse(segment - 1) { Vec2(p1.x - (p2.x - p1.x), p1.y - (p2.y - p1.y)) }
            val p3 = points.getOrElse(segment + 2) { Vec2(p2.x + (p2.x - p1.x), p2.y + (p2.y - p1.y)) }
            val span = (p2.x - p1.x).coerceAtLeast(1e-6f)
            val t = ((x - p1.x) / span).coerceIn(0f, 1f)
            val t2 = t * t
            val t3 = t2 * t
            return 0.5f * (2f * p1.y + (-p0.y + p2.y) * t +
                (2f * p0.y - 5f * p1.y + 4f * p2.y - p3.y) * t2 +
                (-p0.y + 3f * p1.y - 3f * p2.y + p3.y) * t3)
        }

        companion object {
            val IDENTITY_POINTS = listOf(Vec2(0f, 0f), Vec2(1f, 1f))
        }
    }

    /** Per-channel curves plus an optional luminance curve applied first. */
    class Curves(
        val red: ToneCurve = ToneCurve(ToneCurve.IDENTITY_POINTS),
        val green: ToneCurve = ToneCurve(ToneCurve.IDENTITY_POINTS),
        val blue: ToneCurve = ToneCurve(ToneCurve.IDENTITY_POINTS),
        val luminance: ToneCurve? = null,
    ) {
        fun applyToArgb(argb: Int): Int {
            var a = (argb ushr 24) and 0xFF
            var r = (argb ushr 16) and 0xFF
            var g = (argb ushr 8) and 0xFF
            var b = argb and 0xFF
            val lumCurve = luminance
            if (lumCurve != null) {
                // Luminance is the 0.3/0.59/0.11 weighted sum (same weights as BlendMath).
                val l = (0.3f * r + 0.59f * g + 0.11f * b).toInt().coerceIn(0, 255)
                val mapped = lumCurve.applyChannel(l)
                if (l > 0) {
                    val scale = mapped.toFloat() / l.toFloat()
                    r = (r * scale).toInt().coerceIn(0, 255)
                    g = (g * scale).toInt().coerceIn(0, 255)
                    b = (b * scale).toInt().coerceIn(0, 255)
                }
            }
            r = red.applyChannel(r)
            g = green.applyChannel(g)
            b = blue.applyChannel(b)
            return (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    // ---- Levels ---------------------------------------------------------------------

    /**
     * Input/output levels with gamma: clamp the input range, apply gamma, then map
     * into the output range (the output range may be inverted for solarise effects).
     */
    data class Levels(
        val inBlack: Int = 0,
        val inWhite: Int = 255,
        val gamma: Float = 1f,
        val outBlack: Int = 0,
        val outWhite: Int = 255,
    ) {
        init {
            require(inBlack in 0..255 && inWhite in 0..255 && outBlack in 0..255 && outWhite in 0..255) {
                "level endpoints must be 0..255"
            }
            require(inWhite > inBlack) { "inWhite must exceed inBlack" }
            require(gamma > 0.01f && gamma < 100f) { "gamma must be positive" }
        }

        fun applyChannel(v: Int): Int {
            val normalized = ((v - inBlack).toFloat() / (inWhite - inBlack).toFloat()).coerceIn(0f, 1f)
            val corrected = normalized.pow(1f / gamma)
            return (outBlack + corrected * (outWhite - outBlack).toFloat() + 0.5f)
                .toInt().coerceIn(0, 255)
        }

        fun applyToArgb(argb: Int): Int {
            val a = applyChannel((argb ushr 24) and 0xFF)
            val r = applyChannel((argb ushr 16) and 0xFF)
            val g = applyChannel((argb ushr 8) and 0xFF)
            val b = applyChannel(argb and 0xFF)
            return (a shl 24) or (r shl 16) or (g shl 8) or b
        }

        companion object {
            val IDENTITY = Levels()
        }
    }

    // ---- HSB adjustment ---------------------------------------------------------------

    /** Hue rotation (degrees, wraps), saturation scale (1 = unchanged), value shift (-1..1). */
    data class HsbAdjust(
        val hueShiftDeg: Float = 0f,
        val saturationScale: Float = 1f,
        val valueShift: Float = 0f,
    ) {
        fun apply(color: RgbaColor): RgbaColor {
            if (hueShiftDeg == 0f && saturationScale == 1f && valueShift == 0f) return color
            val hsv = Hsv.fromRgba(color)
            return Hsv(
                h = hsv.h + hueShiftDeg,
                s = (hsv.s * saturationScale).coerceIn(0f, 1f),
                v = (hsv.v + valueShift).coerceIn(0f, 1f),
                a = hsv.a,
            ).normalized().toRgba()
        }
    }

    // ---- Blur (Gaussian approximated by three separable box passes) -------------------

    /**
     * Gaussian-style blur of a top-down ARGB array in place, radius [radius] pixels
     * (clamped 0..256; 0 is a no-op). Three box passes approximate a Gaussian closely;
     * radius 1 over a 3x3 impulse spreads energy evenly (each cell ≈ 255/9 per channel).
     */
    fun gaussianBlur(argb: IntArray, width: Int, height: Int, radius: Int) {
        val r = radius.coerceIn(0, 256)
        if (r == 0 || width < 1 || height < 1) return
        require(argb.size >= width * height) { "argb too small for ${width}x$height" }
        val plane = FloatArray(width * height)
        val tmp = FloatArray(width * height)
        for (shift in intArrayOf(24, 16, 8, 0)) {
            for (i in plane.indices) plane[i] = ((argb[i] ushr shift) and 0xFF).toFloat()
            repeat(3) {
                boxBlurHorizontal(plane, tmp, width, height, r)
                boxBlurVertical(tmp, plane, width, height, r)
            }
            for (i in plane.indices) {
                val v = plane[i].toInt().coerceIn(0, 255)
                argb[i] = if (shift == 24) {
                    (v shl 24) or (argb[i] and 0x00FFFFFF)
                } else {
                    (argb[i] and ((0xFF shl shift).inv())) or (v shl shift)
                }
            }
        }
    }

    private fun boxBlurHorizontal(src: FloatArray, dst: FloatArray, w: Int, h: Int, r: Int) {
        for (y in 0 until h) {
            val base = y * w
            var sum = 0f
            val hi0 = min(w - 1, r)
            for (i in 0..hi0) sum += src[base + i]
            for (x in 0 until w) {
                val window = min(w - 1, x + r) - max(0, x - r) + 1
                dst[base + x] = sum / window
                val remove = x - r
                if (remove >= 0) sum -= src[base + remove]
                val add = x + r + 1
                if (add < w) sum += src[base + add]
            }
        }
    }

    private fun boxBlurVertical(src: FloatArray, dst: FloatArray, w: Int, h: Int, r: Int) {
        for (x in 0 until w) {
            var sum = 0f
            val hi0 = min(h - 1, r)
            for (i in 0..hi0) sum += src[i * w + x]
            for (y in 0 until h) {
                val window = min(h - 1, y + r) - max(0, y - r) + 1
                dst[y * w + x] = sum / window
                val remove = y - r
                if (remove >= 0) sum -= src[remove * w + x]
                val add = y + r + 1
                if (add < h) sum += src[add * w + x]
            }
        }
    }
}
