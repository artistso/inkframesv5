package com.inkframe.core.common

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A straight guide segment in canvas pixel space. */
data class GuideSegment(val a: Vec2, val b: Vec2)

/** Which drawing-guide family the overlay shows; [NONE] hides guides entirely. */
enum class GuideKind {
    NONE,
    SQUARE,
    ISOMETRIC,

    /** One-point perspective fan toward a centre vanishing point. */
    PERSPECTIVE,

    /** Concentric fisheye arcs plus radial spokes. */
    FISHEYE,
}

/**
 * Pure geometry for the studio drawing guides: square grid, isometric grid,
 * perspective fans from vanishing points, and curvilinear (fisheye) arcs/rings.
 * Everything returns plain segments/polylines in canvas coordinates; the GL layer
 * renders them as an overlay and never bakes them into artwork. No allocation in
 * the stroke path — guides are recomputed only when their parameters change.
 */
object Guides {

    /** Vertical + horizontal lines every [spacing] pixels, strictly inside the canvas. */
    fun squareGrid(width: Int, height: Int, spacing: Int): List<GuideSegment> {
        if (spacing < 1 || width < 2 || height < 2) return emptyList()
        val out = ArrayList<GuideSegment>()
        var x = spacing
        while (x < width) {
            out += GuideSegment(Vec2(x.toFloat(), 0f), Vec2(x.toFloat(), height.toFloat()))
            x += spacing
        }
        var y = spacing
        while (y < height) {
            out += GuideSegment(Vec2(0f, y.toFloat()), Vec2(width.toFloat(), y.toFloat()))
            y += spacing
        }
        return out
    }

    /**
     * Isometric grid: verticals plus the two ±30° families, line spacing [spacing]
     * measured perpendicular to each family. Lines are generated across the canvas
     * diagonal and clipped to the canvas rectangle.
     */
    fun isometric(width: Int, height: Int, spacing: Int): List<GuideSegment> {
        if (spacing < 1 || width < 2 || height < 2) return emptyList()
        val w = width.toFloat()
        val h = height.toFloat()
        val center = Vec2(w / 2f, h / 2f)
        val diagonal = hypot(w, h)
        val out = ArrayList<GuideSegment>()
        // Family directions: vertical, +30° and -30° from horizontal.
        val families = listOf(
            Vec2(0f, 1f),
            Vec2(cos(PI / 6.0).toFloat(), sin(PI / 6.0).toFloat()),
            Vec2(cos(PI / 6.0).toFloat(), -sin(PI / 6.0).toFloat()),
        )
        for (dir in families) {
            val normal = Vec2(-dir.y, dir.x)
            var offset = -diagonal
            while (offset <= diagonal) {
                val base = Vec2(center.x + normal.x * offset, center.y + normal.y * offset)
                val p = Vec2(base.x - dir.x * diagonal, base.y - dir.y * diagonal)
                val q = Vec2(base.x + dir.x * diagonal, base.y + dir.y * diagonal)
                clipSegmentToRect(p, q, w, h)?.let { out += it }
                offset += spacing
            }
        }
        return out
    }

    /** Rays from a vanishing point to each target (1-point perspective fan). */
    fun raysFrom(vanishingPoint: Vec2, targets: List<Vec2>): List<GuideSegment> =
        targets.map { GuideSegment(vanishingPoint, it) }

    /**
     * [count] rays from [vanishingPoint] to points spread evenly along the bottom
     * edge of a [width] x [height] canvas — the classic 1-point perspective fan.
     * The middle ray hits the bottom-centre when [count] is odd.
     */
    fun perspectiveFan(vanishingPoint: Vec2, width: Int, height: Int, count: Int): List<GuideSegment> {
        val n = count.coerceIn(1, 256)
        if (width < 2 || height < 2) return emptyList()
        val targets = List(n) { i ->
            val t = if (n == 1) 0.5f else i.toFloat() / (n - 1).toFloat()
            Vec2(t * width.toFloat(), height.toFloat())
        }
        return raysFrom(vanishingPoint, targets)
    }

    /** The horizon line through two vanishing points (2- and 3-point perspective). */
    fun horizonLine(vp1: Vec2, vp2: Vec2): GuideSegment = GuideSegment(vp1, vp2)

    /**
     * Concentric circular arcs for curvilinear/fisheye perspective: one polyline per
     * radius in [radii], sampled every 360/[segmentsPerArc] degrees starting at angle 0
     * (canvas space, y-down). Points lie exactly on their circle.
     */
    fun fisheyeArcs(center: Vec2, radii: List<Float>, segmentsPerArc: Int = 48): List<List<Vec2>> {
        val segments = segmentsPerArc.coerceIn(8, 720)
        return radii.filter { it > 0f }.map { radius ->
            List(segments + 1) { i ->
                val angle = (2.0 * PI * i / segments).toFloat()
                Vec2(center.x + radius * cos(angle), center.y + radius * sin(angle))
            }
        }
    }

    /** Radial spokes for a fisheye guide, from [center] out to each radius. */
    fun fisheyeSpokes(center: Vec2, radii: List<Float>, spokeCount: Int = 12): List<GuideSegment> {
        val valid = radii.filter { it > 0f }
        if (valid.isEmpty()) return emptyList()
        val maxR = valid.max()
        val spokes = spokeCount.coerceIn(2, 128)
        return List(spokes) { i ->
            val angle = (2.0 * PI * i / spokes).toFloat()
            GuideSegment(
                center,
                Vec2(center.x + maxR * cos(angle), center.y + maxR * sin(angle)),
            )
        }
    }

    /**
     * Clips segment [a]→[b] to the rectangle [0,width]×[0,height] (slab method).
     * Returns null when the segment lies entirely outside.
     */
    fun clipSegmentToRect(a: Vec2, b: Vec2, width: Float, height: Float): GuideSegment? {
        if (width <= 0f || height <= 0f) return null
        val dx = b.x - a.x
        val dy = b.y - a.y
        var tMin = 0f
        var tMax = 1f
        if (abs(dx) < 1e-9f) {
            if (a.x < 0f || a.x > width) return null
        } else {
            var t1 = -a.x / dx
            var t2 = (width - a.x) / dx
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return null
        }
        if (abs(dy) < 1e-9f) {
            if (a.y < 0f || a.y > height) return null
        } else {
            var t1 = -a.y / dy
            var t2 = (height - a.y) / dy
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return null
        }
        return GuideSegment(
            Vec2(a.x + dx * tMin, a.y + dy * tMin),
            Vec2(a.x + dx * tMax, a.y + dy * tMax),
        )
    }

    private fun abs(v: Float): Float = if (v < 0f) -v else v
}
