package com.inkframe.engine.gl

import com.inkframe.core.common.IntRect
import com.inkframe.core.model.RgbaColor
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Pure top-down ARGB (`0xAARRGGBB`, straight alpha) pixel operations for:
 *  - **Lasso Fill** (`fillPolygon`): scanline even-odd polygon interior fill in the brush's colour.
 *  - **Grid Layer Fill** (`fillGrid`): grid lines drawn in the brush's colour over existing pixels.
 *  - **Paper Layer Fill** (`fillPaperBehind`): procedural warm paper grain composited BEHIND existing paint.
 *  - **Scanned Line Extract** (`extractScannedLines`): strips white/light paper background into transparency while keeping dark ink lines.
 *  - **Outline Effect** (`applyOutline`): adds a crisp ring around opaque paint edges.
 *  - **Posterize / Flat Steps** (`applyFlatSteps`): quantizes RGB channels to [steps] flat steps.
 *
 * Fully unit-testable on the JVM without an Android/GL context.
 */
object LayerEffectsAndFills {

    /**
     * Fills the closed polygon formed by [points] (`(x, y)` in top-left canvas pixel space)
     * into [argb] (`width * height`) using the even-odd scanline rule and straight-alpha
     * `src OVER dst` compositing with [color] modulated by [opacity].
     * Returns the modified bounding [IntRect], or `null` if fewer than 3 points or nothing changed.
     */
    fun fillPolygon(
        argb: IntArray,
        width: Int,
        height: Int,
        points: List<Pair<Float, Float>>,
        color: RgbaColor,
        opacity: Float = 1f,
    ): IntRect? {
        if (width <= 0 || height <= 0 || points.size < 3) return null
        val srcA = (color.a * opacity).coerceIn(0f, 1f)
        if (srcA <= 1e-4f) return null

        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for ((px, py) in points) {
            if (px < minX) minX = px
            if (px > maxX) maxX = px
            if (py < minY) minY = py
            if (py > maxY) maxY = py
        }
        val yStart = floor(minY.toDouble()).toInt().coerceIn(0, height - 1)
        val yEnd = ceil(maxY.toDouble()).toInt().coerceIn(0, height - 1)
        val xBoundMin = floor(minX.toDouble()).toInt().coerceIn(0, width - 1)
        val xBoundMax = ceil(maxX.toDouble()).toInt().coerceIn(0, width - 1)
        if (yStart > yEnd || xBoundMin > xBoundMax) return null

        val intersections = FloatArray(points.size + 2)
        var dirtyMinX = width
        var dirtyMaxX = -1
        var dirtyMinY = height
        var dirtyMaxY = -1

        val n = points.size
        for (y in yStart..yEnd) {
            val scanY = y + 0.5f
            var count = 0
            var j = n - 1
            for (i in 0 until n) {
                val (xi, yi) = points[i]
                val (xj, yj) = points[j]
                if ((yi <= scanY && yj > scanY) || (yj <= scanY && yi > scanY)) {
                    val t = (scanY - yi) / (yj - yi)
                    intersections[count++] = xi + t * (xj - xi)
                }
                j = i
            }
            if (count >= 2) {
                intersections.sort(0, count)
                val rowBase = y * width
                var k = 0
                while (k + 1 < count) {
                    val x0 = ceil((intersections[k] - 0.5f).toDouble()).toInt().coerceAtLeast(0)
                    val x1 = floor((intersections[k + 1] - 0.5f).toDouble()).toInt().coerceAtMost(width - 1)
                    if (x0 <= x1) {
                        if (x0 < dirtyMinX) dirtyMinX = x0
                        if (x1 > dirtyMaxX) dirtyMaxX = x1
                        if (y < dirtyMinY) dirtyMinY = y
                        if (y > dirtyMaxY) dirtyMaxY = y
                        for (x in x0..x1) {
                            argb[rowBase + x] = blendOverArgb(argb[rowBase + x], color.r, color.g, color.b, srcA)
                        }
                    }
                    k += 2
                }
            }
        }

        if (dirtyMaxX < dirtyMinX || dirtyMaxY < dirtyMinY) return null
        return IntRect(dirtyMinX, dirtyMinY, dirtyMaxX - dirtyMinX + 1, dirtyMaxY - dirtyMinY + 1)
    }

    /**
     * Fills [argb] with a crisp grid in [color] spaced every [spacingPx] pixels with line
     * thickness [lineWidthPx], composited OVER existing pixels on the layer.
     */
    fun fillGrid(
        argb: IntArray,
        width: Int,
        height: Int,
        color: RgbaColor,
        spacingPx: Int = 48,
        lineWidthPx: Int = 2,
    ): Boolean {
        if (width <= 0 || height <= 0) return false
        val step = spacingPx.coerceAtLeast(4)
        val thick = lineWidthPx.coerceIn(1, step - 1)
        val srcA = color.a.coerceIn(0.05f, 1f)
        for (y in 0 until height) {
            val onH = (y % step) < thick
            val rowBase = y * width
            for (x in 0 until width) {
                if (onH || (x % step) < thick) {
                    argb[rowBase + x] = blendOverArgb(argb[rowBase + x], color.r, color.g, color.b, srcA)
                }
            }
        }
        return true
    }

    /**
     * Fills [argb] with a tactile paper texture in [paperColor] (modulated by deterministic
     * procedural tooth/grain) BEHIND the layer's existing paint (`existing OVER paper`).
     */
    fun fillPaperBehind(
        argb: IntArray,
        width: Int,
        height: Int,
        paperColor: RgbaColor,
        grainStrength: Float = 0.08f,
    ): Boolean {
        if (width <= 0 || height <= 0) return false
        val strength = grainStrength.coerceIn(0f, 0.35f)
        for (y in 0 until height) {
            val rowBase = y * width
            for (x in 0 until width) {
                // Deterministic hash grain in [-0.5, +0.5]
                val h = ((x * 73856093) xor (y * 19349663)) and 0xFFFF
                val noise = (h / 65535f - 0.5f) * 2f * strength
                val pr = (paperColor.r + noise).coerceIn(0f, 1f)
                val pg = (paperColor.g + noise).coerceIn(0f, 1f)
                val pb = (paperColor.b + noise).coerceIn(0f, 1f)
                val existing = argb[rowBase + x]
                val paperArgb = packArgb(pr, pg, pb, 1f)
                val exA = ((existing ushr 24) and 0xFF) / 255f
                argb[rowBase + x] = if (exA <= 1e-4f) {
                    paperArgb
                } else {
                    val exR = ((existing ushr 16) and 0xFF) / 255f
                    val exG = ((existing ushr 8) and 0xFF) / 255f
                    val exB = (existing and 0xFF) / 255f
                    blendOverArgb(paperArgb, exR, exG, exB, exA)
                }
            }
        }
        return true
    }

    /**
     * Scanned drawing line extraction ("Keep lines off the paper"): turns white/bright paper
     * pixels transparent while preserving dark line-art strokes with smooth antialiased alpha.
     */
    fun extractScannedLines(argb: IntArray, width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        var changed = false
        for (i in 0 until width * height) {
            val c = argb[i]
            val a = ((c ushr 24) and 0xFF) / 255f
            if (a <= 1e-4f) continue
            val r = ((c ushr 16) and 0xFF) / 255f
            val g = ((c ushr 8) and 0xFF) / 255f
            val b = (c and 0xFF) / 255f
            val lum = 0.299f * r + 0.587f * g + 0.114f * b
            val inkAlpha = (a * ((0.94f - lum) / 0.72f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
            val next = if (inkAlpha <= 1e-3f) {
                0
            } else {
                // Darken semi-light grey scan fringes slightly so extracted lines stay rich
                val scale = (lum * 0.65f).coerceIn(0f, 1f)
                packArgb(r * scale, g * scale, b * scale, inkAlpha)
            }
            if (next != c) {
                argb[i] = next
                changed = true
            }
        }
        return changed
    }

    /**
     * Adds an outer outline of [radiusPx] in [outlineColor] around opaque paint on the layer.
     */
    fun applyOutline(
        argb: IntArray,
        width: Int,
        height: Int,
        outlineColor: RgbaColor,
        radiusPx: Int = 2,
    ): Boolean {
        if (width <= 0 || height <= 0) return false
        val r = radiusPx.coerceIn(1, 8)
        val snap = argb.copyOf()
        val rSq = (r * r).toFloat()
        var changed = false
        for (y in 0 until height) {
            val rowBase = y * width
            for (x in 0 until width) {
                val cur = snap[rowBase + x]
                val curA = ((cur ushr 24) and 0xFF) / 255f
                if (curA >= 0.98f) continue
                var maxNeighborA = 0f
                val y0 = (y - r).coerceAtLeast(0)
                val y1 = (y + r).coerceAtMost(height - 1)
                val x0 = (x - r).coerceAtLeast(0)
                val x1 = (x + r).coerceAtMost(width - 1)
                for (ny in y0..y1) {
                    val dy = (ny - y).toFloat()
                    val nBase = ny * width
                    for (nx in x0..x1) {
                        val dx = (nx - x).toFloat()
                        if (dx * dx + dy * dy <= rSq) {
                            val na = ((snap[nBase + nx] ushr 24) and 0xFF) / 255f
                            if (na > maxNeighborA) maxNeighborA = na
                        }
                    }
                }
                if (maxNeighborA > 0.1f) {
                    // Place outline BEHIND semi-transparent edge pixels so original paint stays crisp on top
                    val outAlpha = (maxNeighborA * outlineColor.a).coerceIn(0f, 1f)
                    val baseOutline = packArgb(outlineColor.r, outlineColor.g, outlineColor.b, outAlpha)
                    val merged = if (curA <= 1e-4f) {
                        baseOutline
                    } else {
                        val cr = ((cur ushr 16) and 0xFF) / 255f
                        val cg = ((cur ushr 8) and 0xFF) / 255f
                        val cb = (cur and 0xFF) / 255f
                        blendOverArgb(baseOutline, cr, cg, cb, curA)
                    }
                    if (merged != cur) {
                        argb[rowBase + x] = merged
                        changed = true
                    }
                }
            }
        }
        return changed
    }

    /**
     * Posterize ("Hold colours to a few flat steps"): quantizes each RGB channel of non-transparent
     * pixels to [steps] flat discrete levels (`2..16`, default `4`).
     */
    fun applyFlatSteps(argb: IntArray, width: Int, height: Int, steps: Int = 4): Boolean {
        if (width <= 0 || height <= 0) return false
        val levels = steps.coerceIn(2, 16)
        val denom = (levels - 1).toFloat()
        var changed = false
        for (i in 0 until width * height) {
            val c = argb[i]
            val a = (c ushr 24) and 0xFF
            if (a == 0) continue
            val r = ((c ushr 16) and 0xFF) / 255f
            val g = ((c ushr 8) and 0xFF) / 255f
            val b = (c and 0xFF) / 255f
            val qr = (r * denom).roundToInt() / denom
            val qg = (g * denom).roundToInt() / denom
            val qb = (b * denom).roundToInt() / denom
            val next = (a shl 24) or
                (((qr * 255f + 0.5f).toInt().coerceIn(0, 255)) shl 16) or
                (((qg * 255f + 0.5f).toInt().coerceIn(0, 255)) shl 8) or
                ((qb * 255f + 0.5f).toInt().coerceIn(0, 255))
            if (next != c) {
                argb[i] = next
                changed = true
            }
        }
        return changed
    }

    private fun blendOverArgb(dstArgb: Int, srcR: Float, srcG: Float, srcB: Float, srcA: Float): Int {
        val dstA = ((dstArgb ushr 24) and 0xFF) / 255f
        if (dstA <= 1e-4f) return packArgb(srcR, srcG, srcB, srcA)
        val dstR = ((dstArgb ushr 16) and 0xFF) / 255f
        val dstG = ((dstArgb ushr 8) and 0xFF) / 255f
        val dstB = (dstArgb and 0xFF) / 255f
        val outA = (srcA + dstA * (1f - srcA)).coerceIn(0f, 1f)
        if (outA <= 1e-4f) return 0
        val outR = (srcR * srcA + dstR * dstA * (1f - srcA)) / outA
        val outG = (srcG * srcA + dstG * dstA * (1f - srcA)) / outA
        val outB = (srcB * srcA + dstB * dstA * (1f - srcA)) / outA
        return packArgb(outR, outG, outB, outA)
    }

    private fun packArgb(r: Float, g: Float, b: Float, a: Float): Int {
        val ai = (a.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val ri = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val gi = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val bi = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    @Suppress("unused")
    private fun dist(x0: Float, y0: Float, x1: Float, y1: Float): Float = hypot(x1 - x0, y1 - y0)
}
