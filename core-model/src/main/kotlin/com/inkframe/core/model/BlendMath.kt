package com.inkframe.core.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * CPU mirror of the compositor's blend equations.
 *
 * This is the exact channel math dispatched by ordinal in three places, which must
 * never drift apart:
 *  - `engine-gl/.../shaders/composite.frag` (`applyBlend`, the shipping GL path),
 *  - this object (CPU flatten/export and unit-test reference values),
 *  - `native/engine/shaders/blend.comp` + `native/engine/src/blend.cpp` (Vulkan path).
 *
 * Separable modes are evaluated per channel by [blendChannel]; the non-separable
 * Hue/Saturation/Color/Luminosity modes use the W3C compositing equations with
 * ClipColor, matching the shader's `setLum`/`setSat` helpers bit-for-bit in structure
 * (same 0.3/0.59/0.11 luminance weights, same Pegtop soft-light curve).
 *
 * All functions operate on straight-alpha RGB in 0..1 and return RGB in 0..1. Alpha
 * compositing (the "over" step) lives in [compositeOver], which mirrors the shader's
 * `main()` so CPU flattening and the GPU preview agree.
 */
object BlendMath {

    /** Blends one separable channel. Non-separable modes defer to [blend]. */
    fun blendChannel(mode: BlendMode, base: Float, src: Float): Float {
        val b = base.coerceIn(0f, 1f)
        val s = src.coerceIn(0f, 1f)
        return when (mode) {
            BlendMode.NORMAL -> s
            BlendMode.MULTIPLY -> b * s
            BlendMode.SCREEN -> 1f - (1f - b) * (1f - s)
            BlendMode.OVERLAY -> if (b < 0.5f) 2f * b * s else 1f - 2f * (1f - b) * (1f - s)
            BlendMode.ADD -> (b + s).coerceIn(0f, 1f)
            BlendMode.DARKEN -> min(b, s)
            BlendMode.LIGHTEN -> max(b, s)
            BlendMode.DIFFERENCE -> abs(b - s)
            BlendMode.COLOR_BURN -> colorBurn(b, s)
            BlendMode.LINEAR_BURN -> (b + s - 1f).coerceIn(0f, 1f)
            BlendMode.COLOR_DODGE -> colorDodge(b, s)
            BlendMode.SOFT_LIGHT -> (1f - 2f * s) * b * b + 2f * s * b
            BlendMode.HARD_LIGHT -> if (s < 0.5f) 2f * b * s else 1f - 2f * (1f - b) * (1f - s)
            BlendMode.VIVID_LIGHT -> if (s < 0.5f) colorBurn(b, 2f * s) else colorDodge(b, 2f * (s - 0.5f))
            BlendMode.EXCLUSION -> b + s - 2f * b * s
            // Non-separable: a single channel cannot carry the result; see blend().
            BlendMode.HUE, BlendMode.SATURATION, BlendMode.COLOR, BlendMode.LUMINOSITY -> s
        }.coerceIn(0f, 1f)
    }

    fun colorBurn(base: Float, src: Float): Float =
        if (src <= 0f) 0f else 1f - min(1f, (1f - base) / src)

    fun colorDodge(base: Float, src: Float): Float =
        if (src >= 1f) 1f else min(1f, base / (1f - src))

    /** W3C luminance weights — identical in the GLSL and C++ mirrors. */
    fun luminance(r: Float, g: Float, b: Float): Float = 0.3f * r + 0.59f * g + 0.11f * b

    fun saturation(r: Float, g: Float, b: Float): Float = max(r, max(g, b)) - min(r, min(g, b))

    /**
     * Blends straight-alpha [base] with [src] under [mode] and returns blended RGB
     * (alpha is the caller's concern; see [compositeOver]). Separable modes take the
     * per-channel path; HSL modes run the full W3C setLum/setSat/clip sequence.
     */
    fun blend(base: RgbaColor, src: RgbaColor, mode: BlendMode): RgbaColor {
        if (mode !in NON_SEPARABLE) {
            return RgbaColor(
                r = blendChannel(mode, base.r, src.r),
                g = blendChannel(mode, base.g, src.g),
                b = blendChannel(mode, base.b, src.b),
                a = src.a,
            )
        }
        val baseLum = luminance(base.r, base.g, base.b)
        val out: C3 = when (mode) {
            // W3C: Hue = SetLum(SetSat(src, Sat(base)), Lum(base)); Saturation swaps
            // the saturation source; Color keeps src hue/sat at base luminance;
            // Luminosity keeps base hue/sat at src luminance.
            BlendMode.HUE -> setLum(
                setSatInto(C3(src.r, src.g, src.b), saturation(base.r, base.g, base.b)),
                baseLum,
            )
            BlendMode.SATURATION -> setLum(
                setSatInto(C3(base.r, base.g, base.b), saturation(src.r, src.g, src.b)),
                baseLum,
            )
            BlendMode.COLOR -> setLum(C3(src.r, src.g, src.b), baseLum)
            BlendMode.LUMINOSITY -> setLum(
                C3(base.r, base.g, base.b),
                luminance(src.r, src.g, src.b),
            )
            else -> C3(src.r, src.g, src.b) // unreachable: separable modes returned above
        }
        return RgbaColor(
            r = out.r.coerceIn(0f, 1f),
            g = out.g.coerceIn(0f, 1f),
            b = out.b.coerceIn(0f, 1f),
            a = src.a,
        )
    }

    /**
     * Straight-alpha "over" compositing of [src] (scaled by [srcOpacity]) onto [base]
     * under [mode], mirroring `composite.frag` main() exactly:
     * `srcRgb = mix(src.rgb, blended, base.a)`, then premultiplied accumulation and
     * un-premultiply by the output alpha. Fully transparent results return transparent
     * black. Inputs are assumed already in 0..1 (RgbaColor enforces it).
     */
    fun compositeOver(base: RgbaColor, src: RgbaColor, mode: BlendMode, srcOpacity: Float): RgbaColor {
        val sa = (src.a * srcOpacity.coerceIn(0f, 1f)).coerceIn(0f, 1f)
        if (sa <= 0f) return base
        val blended = blend(base, src, mode)
        val ba = base.a
        val srcR = src.r + (blended.r - src.r) * ba
        val srcG = src.g + (blended.g - src.g) * ba
        val srcB = src.b + (blended.b - src.b) * ba
        val outA = sa + ba * (1f - sa)
        if (outA <= 0f) return RgbaColor.TRANSPARENT
        val keepBelow = ba * (1f - sa)
        return RgbaColor(
            r = ((srcR * sa + base.r * keepBelow) / outA).coerceIn(0f, 1f),
            g = ((srcG * sa + base.g * keepBelow) / outA).coerceIn(0f, 1f),
            b = ((srcB * sa + base.b * keepBelow) / outA).coerceIn(0f, 1f),
            a = outA.coerceIn(0f, 1f),
        )
    }

    /** ARGB-int convenience for pixel loops: [compositeOver] on unpacked channels. */
    fun compositeOverArgb(baseArgb: Int, srcArgb: Int, mode: BlendMode, srcOpacity: Float): Int =
        compositeOver(
            RgbaColor.fromArgb(baseArgb),
            RgbaColor.fromArgb(srcArgb),
            mode,
            srcOpacity,
        ).toArgb()

    private val NON_SEPARABLE = setOf(
        BlendMode.HUE, BlendMode.SATURATION, BlendMode.COLOR, BlendMode.LUMINOSITY,
    )

    /** Mutable RGB scratch so HSL modes allocate once per pixel, not once per helper. */
    private class C3(var r: Float, var g: Float, var b: Float)

    private fun setSatInto(c: C3, s: Float): C3 {
        val mn = min(c.r, min(c.g, c.b))
        val mx = max(c.r, max(c.g, c.b))
        if (mx <= mn) {
            val l = luminance(c.r, c.g, c.b)
            c.r = l; c.g = l; c.b = l
            return c
        }
        val mid = c.r + c.g + c.b - mn - mx
        val md = mn + (mid - mn) * (s / (mx - mn))
        val hi = mn + s
        val r = channelForSetSat(c.r, mn, mx, md, hi)
        val g = channelForSetSat(c.g, mn, mx, md, hi)
        val b = channelForSetSat(c.b, mn, mx, md, hi)
        c.r = r; c.g = g; c.b = b
        return c
    }

    private fun channelForSetSat(v: Float, mn: Float, mx: Float, md: Float, hi: Float): Float = when {
        v == mn -> mn
        v == mx -> hi
        else -> md
    }

    /** W3C SetLum + ClipColor, in place. Returns [c] for chaining. */
    private fun setLum(c: C3, l: Float): C3 {
        val d = l - luminance(c.r, c.g, c.b)
        c.r += d; c.g += d; c.b += d
        clipColor(c)
        return c
    }

    private fun clipColor(c: C3) {
        val l = luminance(c.r, c.g, c.b)
        val n = min(c.r, min(c.g, c.b))
        val x = max(c.r, max(c.g, c.b))
        if (n < 0f) {
            val scale = l / (l - n)
            c.r = l + (c.r - l) * scale
            c.g = l + (c.g - l) * scale
            c.b = l + (c.b - l) * scale
        }
        if (x > 1f) {
            val scale = (1f - l) / (x - l)
            c.r = l + (c.r - l) * scale
            c.g = l + (c.g - l) * scale
            c.b = l + (c.b - l) * scale
        }
    }
}
