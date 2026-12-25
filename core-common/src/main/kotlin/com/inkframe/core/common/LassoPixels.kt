package com.inkframe.core.common

import kotlin.math.*

/** Ordered TL, TR, BR, BL in document space. Reject crossings and nearly collapsed edges. */
data class WarpQuad(val tl: Vec2, val tr: Vec2, val br: Vec2, val bl: Vec2) {
    val points get() = listOf(tl, tr, br, bl)
    private fun turn(p: Vec2, q: Vec2, r: Vec2) =
        (q.x - p.x) * (r.y - p.y) - (q.y - p.y) * (r.x - p.x)

    fun valid(width: Int, height: Int): Boolean {
        val p = points
        return p.all { it.x in 0f..width.toFloat() && it.y in 0f..height.toFloat() } &&
            p.indices.all { i ->
                val a = p[i]
                val b = p[(i + 1) % 4]
                val length = a.distanceTo(b)
                length >= 1f && turn(a, b, p[(i + 2) % 4]) >= length * .5f
            }
    }

    fun contains(point: Vec2): Boolean {
        val p = points
        return p.indices.all { turn(p[it], p[(it + 1) % 4], point) >= 0f }
    }

    fun drag(corner: Int, delta: Vec2, width: Int, height: Int): WarpQuad {
        val p = points.toMutableList()
        if (corner == -1) {
            val d = Vec2(delta.x.roundToInt().toFloat().coerceIn(-p.minOf { it.x }, width - p.maxOf { it.x }),
                delta.y.roundToInt().toFloat().coerceIn(-p.minOf { it.y }, height - p.maxOf { it.y }))
            for (i in p.indices) p[i] = p[i] + d
        } else {
            val next = p[corner] + delta
            p[corner] = Vec2(next.x.coerceIn(0f, width.toFloat()), next.y.coerceIn(0f, height.toFloat()))
        }
        return WarpQuad(p[0], p[1], p[2], p[3])
    }
}

/** Projective map from a unit square to a convex quad, with its inverse up to scale.
 * Local coordinates relative to TL keep the inverse well conditioned near large offsets. */
class QuadMapping(quad: WarpQuad) {
    private val origin = quad.tl
    private val x1 = (quad.tr.x - origin.x).toDouble()
    private val x2 = (quad.br.x - origin.x).toDouble()
    private val x3 = (quad.bl.x - origin.x).toDouble()
    private val y1 = (quad.tr.y - origin.y).toDouble()
    private val y2 = (quad.br.y - origin.y).toDouble()
    private val y3 = (quad.bl.y - origin.y).toDouble()
    private val det = (x1 - x2) * (y3 - y2) - (x3 - x2) * (y1 - y2)
    private val g = ((x2 - x1 - x3) * (y3 - y2) - (x3 - x2) * (y2 - y1 - y3)) / det
    private val h = ((x1 - x2) * (y2 - y1 - y3) - (x2 - x1 - x3) * (y1 - y2)) / det
    private val a = x1 * (1 + g)
    private val b = x3 * (1 + h)
    private val d = y1 * (1 + g)
    private val e = y3 * (1 + h)
    private val k = a * e - b * d

    init { require(det.isFinite() && det != 0.0 && k.isFinite() && k > 0) }

    fun map(u: Float, v: Float): Vec2 {
        val w = 1 + g * u + h * v
        return Vec2((origin.x + (a * u + b * v) / w).toFloat(), (origin.y + (d * u + e * v) / w).toFloat())
    }

    /** Inverse-map destination centres and use nearest-neighbour sampling for pixel art. */
    internal fun source(x: Int, y: Int, rect: IntRect, stride: Int): Int {
        val dx = x + .5 - origin.x
        val dy = y + .5 - origin.y
        val u = e * dx - b * dy
        val v = a * dy - d * dx
        val w = k - g * u - h * v
        if (u < 0 || v < 0 || u >= w || v >= w) return -1
        val sx = (rect.w * (u / w)).toInt().coerceAtMost(rect.w - 1)
        val sy = (rect.h * (v / w)).toInt().coerceAtMost(rect.h - 1)
        return (rect.y + sy) * stride + rect.x + sx
    }
}

/** Immutable input cel and even-odd selection. All arrays are top-down straight ARGB. */
class LassoPixels(
    private val width: Int, private val height: Int, private val original: IntArray,
    points: List<Vec2>, private val circular: Boolean = false,
) {
    private val mask: BooleanArray
    val bounds: IntRect
    val home: WarpQuad
    init {
        require(width > 0 && height > 0 && width.toLong() * height == original.size.toLong())
        require(points.size in 3..4096 && points.all {
            it.x in 0f..width.toFloat() && it.y in 0f..height.toFloat()
        }) { "Trace a closed area on the sheet" }
        mask = BooleanArray(original.size)
        val l = floor(points.minOf { it.x }).toInt()
        val r = ceil(points.maxOf { it.x }).toInt()
        val t = floor(points.minOf { it.y }).toInt()
        val b = ceil(points.maxOf { it.y }).toInt()
        bounds = IntRect(l, t, r - l, b - t)
        home = WarpQuad(Vec2(l.toFloat(), t.toFloat()), Vec2(r.toFloat(), t.toFloat()),
            Vec2(r.toFloat(), b.toFloat()), Vec2(l.toFloat(), b.toFloat()))
        require(home.valid(width, height) && fillPolygon(points)) { "Trace around visible pixels on this cel" }
    }

    // Adapted from Arena PR #196 SelectionMask.fillPolygon. Scan at pixel centres,
    // pair crossings and exclude hidden corners of circular paper from the source.
    private fun fillPolygon(points: List<Vec2>): Boolean {
        val crossings = FloatArray(points.size)
        var hasInk = false
        for (y in bounds.y until bounds.bottom) {
            val yc = y + .5f
            var count = 0
            for (i in points.indices) {
                val p = points[i]
                val q = points[(i + 1) % points.size]
                if ((p.y <= yc) != (q.y <= yc)) {
                    crossings[count++] = p.x + (yc - p.y) * (q.x - p.x) / (q.y - p.y)
                }
            }
            crossings.sort(0, count)
            for (i in 0 until count - 1 step 2) {
                val start = max(bounds.x, ceil(crossings[i] - .5f).toInt())
                val end = min(bounds.right - 1, floor(crossings[i + 1] - .5f).toInt())
                for (x in start..end) {
                    if (!onPaper(x, y)) continue
                    val index = y * width + x
                    mask[index] = true
                    if (original[index] ushr 24 != 0) hasInk = true
                }
            }
        }
        return hasInk
    }

    private fun onPaper(x: Int, y: Int): Boolean {
        if (!circular) return true
        val dx = x + .5f - width * .5f
        val dy = y + .5f - height * .5f
        val radius = min(width, height) * .5f
        return dx * dx + dy * dy <= radius * radius
    }

    fun render(quad: WarpQuad, out: IntArray): Boolean {
        require(out !== original && out.size == original.size && quad.valid(width, height))
        original.copyInto(out)
        if (quad == home) return false
        val map = QuadMapping(quad)
        for (y in bounds.y until bounds.bottom) for (x in bounds.x until bounds.right) {
            val i = y * width + x
            if (mask[i] && original[i] ushr 24 != 0) out[i] = 0
        }
        val p = quad.points
        val x0 = floor(p.minOf { it.x }).toInt()
        val x1 = ceil(p.maxOf { it.x }).toInt()
        var painted = false
        for (y in floor(p.minOf { it.y }).toInt() until ceil(p.maxOf { it.y }).toInt()) {
            for (x in x0 until x1) {
                val from = map.source(x, y, bounds, width)
                if (from < 0 || !mask[from]) continue
                val pixel = original[from]
                if (pixel ushr 24 == 0) continue
                require(onPaper(x, y)) { "Move the drawing back inside the circle" }
                painted = true
                val to = y * width + x
                out[to] = over(pixel, out[to])
            }
        }
        require(painted) { "Selection is too small to keep visible pixels" }
        return !out.contentEquals(original)
    }

    private fun over(src: Int, dst: Int): Int {
        val a = src ushr 24
        val b = dst ushr 24
        if (a == 255 || b == 0) return src
        val coverage = a * 255 + b * (255 - a)
        fun mix(shift: Int) = (((src ushr shift and 255) * a * 255 +
            (dst ushr shift and 255) * b * (255 - a) + coverage / 2) / coverage) shl shift
        return (((coverage + 127) / 255) shl 24) or mix(16) or mix(8) or mix(0)
    }
}
