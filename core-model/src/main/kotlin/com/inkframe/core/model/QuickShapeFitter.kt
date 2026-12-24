package com.inkframe.core.model

import com.inkframe.core.common.Vec2
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A clean analytical shape fitted to a freehand stroke by [QuickShapeFitter]. */
sealed interface QuickShape {

    data class Line(val a: Vec2, val b: Vec2) : QuickShape

    /** Douglas-Peucker simplification of the stroke (the freehand fallback). */
    data class Polyline(val points: List<Vec2>) : QuickShape

    /**
     * Circular arc from [startAngleRad] to [endAngleRad] about [center]; the sweep
     * direction is encoded by the raw angles (end may be less than start).
     */
    data class Arc(
        val center: Vec2,
        val radius: Float,
        val startAngleRad: Float,
        val endAngleRad: Float,
    ) : QuickShape

    data class Ellipse(val center: Vec2, val radiusX: Float, val radiusY: Float) : QuickShape

    data class Rect(val origin: Vec2, val width: Float, val height: Float) : QuickShape

    data class Triangle(val a: Vec2, val b: Vec2, val c: Vec2) : QuickShape
}

/** Result of [QuickShapeFitter.recognize]: the shape plus its RMS fit error in pixels. */
data class QuickShapeFit(val shape: QuickShape, val rmsErrorPx: Float)

/**
 * Pause-at-stroke-end shape recognition ("QuickShape"): fits clean analytical
 * geometry (line, arc/circle, ellipse, rectangle, triangle, simplified polyline)
 * to the raw stylus samples of a finished stroke.
 *
 * Strategy: build every candidate, score each by RMS distance from the samples to
 * the fitted geometry, and return the simplest candidate whose error is within the
 * caller's tolerance — preference order Line, Ellipse, Rect, Arc, Triangle, then
 * Polyline (always available, so recognition never fails on scribbles: it degrades
 * to the simplified freehand stroke). Pure math over [Vec2] lists; the engine owns
 * the pause timer and swaps the stroke's dabs for the fitted shape's outline.
 */
object QuickShapeFitter {

    /**
     * Recognizes [points] (at least 2). [tolerancePx] is the RMS error budget a
     * candidate must fit within to be accepted; the polyline fallback uses a
     * Douglas-Peucker epsilon of half the tolerance.
     */
    fun recognize(points: List<Vec2>, tolerancePx: Float = 4f): QuickShapeFit {
        val tolerance = tolerancePx.coerceAtLeast(0.25f)
        if (points.size < 2) return QuickShapeFit(QuickShape.Polyline(points), 0f)
        if (points.size == 2) {
            return QuickShapeFit(QuickShape.Line(points[0], points[1]), 0f)
        }

        val candidates = ArrayList<QuickShapeFit>()
        fitLine(points)?.let { candidates += it }
        fitEllipse(points)?.let { candidates += it }
        fitRect(points)?.let { candidates += it }
        fitArc(points)?.let { candidates += it }
        fitTriangle(points)?.let { candidates += it }

        val accepted = candidates.filter { it.rmsErrorPx <= tolerance }
        if (accepted.isNotEmpty()) {
            // Near-ties resolve by simplicity preference, not raw error: a circular
            // stroke fits the ellipse candidate with ~zero error too, but Arc is
            // the semantically right shape there (and a straight stroke must never
            // become an arc). Candidates within a small margin of the best error
            // are considered tied.
            val bestRms = accepted.minOf { it.rmsErrorPx }
            val nearBest = accepted.filter { it.rmsErrorPx <= bestRms * 1.5f + 0.5f }
            fun preference(fit: QuickShapeFit): Int = when (fit.shape) {
                is QuickShape.Line -> 0
                is QuickShape.Arc -> 1
                is QuickShape.Ellipse -> 2
                is QuickShape.Rect -> 3
                is QuickShape.Triangle -> 4
                is QuickShape.Polyline -> 5
            }
            return nearBest.minWithOrNull(compareBy({ preference(it) }, { it.rmsErrorPx }))!!
        }

        val simplified = simplify(points, tolerance * 0.5f)
        return QuickShapeFit(
            QuickShape.Polyline(simplified),
            rmsToPolyline(points, simplified),
        )
    }

    // ---- Candidates -------------------------------------------------------------------

    /** PCA line through the centroid; endpoints at the extreme projections. */
    private fun fitLine(points: List<Vec2>): QuickShapeFit? {
        val centroid = centroid(points)
        var sxx = 0.0; var sxy = 0.0; var syy = 0.0
        for (p in points) {
            val dx = (p.x - centroid.x).toDouble()
            val dy = (p.y - centroid.y).toDouble()
            sxx += dx * dx; sxy += dx * dy; syy += dy * dy
        }
        if (sxx + syy < 1e-9) return null
        val theta = 0.5 * atan2(2.0 * sxy, sxx - syy)
        val dir = Vec2(cos(theta).toFloat(), sin(theta).toFloat())
        var tMin = Float.POSITIVE_INFINITY
        var tMax = Float.NEGATIVE_INFINITY
        var errSq = 0.0
        for (p in points) {
            val rel = Vec2(p.x - centroid.x, p.y - centroid.y)
            val t = rel.x * dir.x + rel.y * dir.y
            val perp = -rel.x * dir.y + rel.y * dir.x
            errSq += (perp * perp).toDouble()
            if (t < tMin) tMin = t
            if (t > tMax) tMax = t
        }
        if (tMax - tMin < 1f) return null
        val a = Vec2(centroid.x + dir.x * tMin, centroid.y + dir.y * tMin)
        val b = Vec2(centroid.x + dir.x * tMax, centroid.y + dir.y * tMax)
        return QuickShapeFit(QuickShape.Line(a, b), sqrt(errSq / points.size).toFloat())
    }

    /** Axis-aligned ellipse from the bounding box (the recognizer's ellipse model). */
    private fun fitEllipse(points: List<Vec2>): QuickShapeFit? {
        if (points.size < 8) return null
        val box = boundingBox(points)
        val rx = box.width / 2f
        val ry = box.height / 2f
        if (rx < 2f || ry < 2f) return null
        val center = Vec2(box.origin.x + rx, box.origin.y + ry)
        var errSq = 0.0
        for (p in points) {
            val nx = (p.x - center.x) / rx
            val ny = (p.y - center.y) / ry
            val radial = abs(hypot(nx, ny) - 1f) * min(rx, ry)
            errSq += (radial * radial).toDouble()
        }
        return QuickShapeFit(
            QuickShape.Ellipse(center, rx, ry),
            sqrt(errSq / points.size).toFloat(),
        )
    }

    /** Axis-aligned rectangle from the bounding box; error is distance to its perimeter. */
    private fun fitRect(points: List<Vec2>): QuickShapeFit? {
        if (points.size < 8) return null
        val box = boundingBox(points)
        if (box.width < 2f || box.height < 2f) return null
        val corners = listOf(
            box.origin,
            Vec2(box.origin.x + box.width, box.origin.y),
            Vec2(box.origin.x + box.width, box.origin.y + box.height),
            Vec2(box.origin.x, box.origin.y + box.height),
        )
        val perimeter = listOf(
            corners[0] to corners[1],
            corners[1] to corners[2],
            corners[2] to corners[3],
            corners[3] to corners[0],
        )
        val rms = rmsToSegments(points, perimeter)
        return QuickShapeFit(QuickShape.Rect(box.origin, box.width, box.height), rms)
    }

    /**
     * Algebraic (Kasa) circle fit; accepted as an arc with first/last-point angles.
     * Requires a reasonable angular span so collinear noise cannot invent a circle.
     */
    private fun fitArc(points: List<Vec2>): QuickShapeFit? {
        if (points.size < 5) return null
        val circle = fitCircleKasa(points) ?: return null
        val (center, radius) = circle
        if (radius < 2f || radius > 1e6f) return null
        var errSq = 0.0
        var angleSum = 0f
        var span = 0f
        var prevAngle = atan2(points[0].y - center.y, points[0].x - center.x)
        for (p in points) {
            val d = hypot(p.x - center.x, p.y - center.y)
            val radial = d - radius
            errSq += (radial * radial).toDouble()
            val angle = atan2(p.y - center.y, p.x - center.x)
            var delta = angle - prevAngle
            while (delta > PI.toFloat()) delta -= (2.0 * PI).toFloat()
            while (delta < -PI.toFloat()) delta += (2.0 * PI).toFloat()
            angleSum += delta
            span = max(span, abs(angleSum))
            prevAngle = angle
        }
        if (span < 0.7f) return null // under ~40° of arc: a line explains it better
        val start = atan2(points.first().y - center.y, points.first().x - center.x)
        val end = start + angleSum
        return QuickShapeFit(
            QuickShape.Arc(center, radius, start, end),
            sqrt(errSq / points.size).toFloat(),
        )
    }

    /**
     * Triangle from the convex hull: repeatedly remove the hull vertex whose removal
     * costs the least perimeter area (Visvalingam) until three vertices remain.
     */
    private fun fitTriangle(points: List<Vec2>): QuickShapeFit? {
        if (points.size < 6) return null
        val hull = convexHull(points).toMutableList()
        if (hull.size < 3) return null
        while (hull.size > 3) {
            var bestIndex = 0
            var bestArea = Double.POSITIVE_INFINITY
            for (i in hull.indices) {
                val prev = hull[(i - 1 + hull.size) % hull.size]
                val cur = hull[i]
                val next = hull[(i + 1) % hull.size]
                val area = abs(
                    (cur.x - prev.x).toDouble() * (next.y - prev.y).toDouble() -
                        (next.x - prev.x).toDouble() * (cur.y - prev.y).toDouble(),
                )
                if (area < bestArea) {
                    bestArea = area
                    bestIndex = i
                }
            }
            hull.removeAt(bestIndex)
        }
        val perimeter = listOf(
            hull[0] to hull[1],
            hull[1] to hull[2],
            hull[2] to hull[0],
        )
        return QuickShapeFit(
            QuickShape.Triangle(hull[0], hull[1], hull[2]),
            rmsToSegments(points, perimeter),
        )
    }

    // ---- Geometry helpers ---------------------------------------------------------------

    private fun centroid(points: List<Vec2>): Vec2 {
        var sx = 0f; var sy = 0f
        for (p in points) { sx += p.x; sy += p.y }
        return Vec2(sx / points.size, sy / points.size)
    }

    private fun boundingBox(points: List<Vec2>): QuickShape.Rect {
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
        for (p in points) {
            minX = min(minX, p.x); minY = min(minY, p.y)
            maxX = max(maxX, p.x); maxY = max(maxY, p.y)
        }
        return QuickShape.Rect(Vec2(minX, minY), maxX - minX, maxY - minY)
    }

    /** Kasa algebraic circle fit. Returns centre and radius, or null when degenerate. */
    private fun fitCircleKasa(points: List<Vec2>): Pair<Vec2, Float>? {
        var sx = 0.0; var sy = 0.0; var sxx = 0.0; var syy = 0.0; var sxy = 0.0
        var sxz = 0.0; var syz = 0.0; var sz = 0.0
        for (p in points) {
            val x = p.x.toDouble(); val y = p.y.toDouble()
            val z = x * x + y * y
            sx += x; sy += y; sxx += x * x; syy += y * y; sxy += x * y
            sxz += x * z; syz += y * z; sz += z
        }
        val n = points.size.toDouble()
        // Normal equations for x^2 + y^2 + D*x + E*y + F = 0 (Gaussian elimination, 3x3).
        // Minimising sum((z + D*x + E*y + F)^2) puts the negated sums on the RHS.
        val a = arrayOf(
            doubleArrayOf(sxx, sxy, sx, -sxz),
            doubleArrayOf(sxy, syy, sy, -syz),
            doubleArrayOf(sx, sy, n, -sz),
        )
        for (col in 0 until 3) {
            var pivot = col
            for (row in col + 1 until 3) {
                if (abs(a[row][col]) > abs(a[pivot][col])) pivot = row
            }
            if (abs(a[pivot][col]) < 1e-12) return null
            if (pivot != col) {
                val tmp = a[col]; a[col] = a[pivot]; a[pivot] = tmp
            }
            for (row in col + 1 until 3) {
                val factor = a[row][col] / a[col][col]
                for (k in col until 4) a[row][k] -= factor * a[col][k]
            }
        }
        val sol = DoubleArray(3)
        for (row in 2 downTo 0) {
            var sum = a[row][3]
            for (k in row + 1 until 3) sum -= a[row][k] * sol[k]
            if (abs(a[row][row]) < 1e-12) return null
            sol[row] = sum / a[row][row]
        }
        val d = sol[0]; val e = sol[1]; val f = sol[2]
        val radiusSq = (d * d + e * e) / 4.0 - f
        if (radiusSq <= 0.0) return null
        return Vec2((-d / 2.0).toFloat(), (-e / 2.0).toFloat()) to sqrt(radiusSq).toFloat()
    }

    /** Andrew's monotone-chain convex hull (counter-clockwise, no repeated start). */
    private fun convexHull(points: List<Vec2>): List<Vec2> {
        val sorted = points.distinct().sortedWith(compareBy({ it.x }, { it.y }))
        if (sorted.size < 3) return sorted
        fun cross(o: Vec2, a: Vec2, b: Vec2): Float =
            (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val lower = ArrayList<Vec2>()
        for (p in sorted) {
            while (lower.size >= 2 &&
                cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f
            ) {
                lower.removeAt(lower.size - 1)
            }
            lower.add(p)
        }
        val upper = ArrayList<Vec2>()
        for (i in sorted.indices.reversed()) {
            val p = sorted[i]
            while (upper.size >= 2 &&
                cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f
            ) {
                upper.removeAt(upper.size - 1)
            }
            upper.add(p)
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        return lower + upper
    }

    /** Douglas-Peucker simplification with perpendicular tolerance [epsilonPx]. */
    fun simplify(points: List<Vec2>, epsilonPx: Float): List<Vec2> {
        if (points.size < 3) return points
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.size - 1] = true
        fun split(start: Int, end: Int) {
            var bestIndex = -1
            var bestDist = epsilonPx
            val a = points[start]
            val b = points[end]
            for (i in start + 1 until end) {
                val d = distancePointToSegment(points[i], a, b)
                if (d > bestDist) {
                    bestDist = d
                    bestIndex = i
                }
            }
            if (bestIndex >= 0) {
                keep[bestIndex] = true
                split(start, bestIndex)
                split(bestIndex, end)
            }
        }
        split(0, points.size - 1)
        return points.filterIndexed { index, _ -> keep[index] }
    }

    private fun rmsToPolyline(points: List<Vec2>, polyline: List<Vec2>): Float {
        if (polyline.size < 2) return Float.POSITIVE_INFINITY
        val segments = polyline.zipWithNext()
        return rmsToSegments(points, segments)
    }

    private fun rmsToSegments(points: List<Vec2>, segments: List<Pair<Vec2, Vec2>>): Float {
        if (segments.isEmpty()) return Float.POSITIVE_INFINITY
        var errSq = 0.0
        for (p in points) {
            var best = Double.POSITIVE_INFINITY
            for ((a, b) in segments) {
                val d = distancePointToSegment(p, a, b).toDouble()
                if (d < best) best = d
            }
            errSq += best * best
        }
        return sqrt(errSq / points.size).toFloat()
    }

    private fun distancePointToSegment(p: Vec2, a: Vec2, b: Vec2): Float {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val lengthSq = abx * abx + aby * aby
        if (lengthSq <= 1e-12f) return hypot(p.x - a.x, p.y - a.y)
        val t = (((p.x - a.x) * abx + (p.y - a.y) * aby) / lengthSq).coerceIn(0f, 1f)
        val projX = a.x + abx * t
        val projY = a.y + aby * t
        return hypot(p.x - projX, p.y - projY)
    }

    /** Point on a fitted shape at parameter t in 0..1 (engine re-stamps along this). */
    fun pointOnShape(shape: QuickShape, t: Float): Vec2 {
        val clamped = t.coerceIn(0f, 1f)
        return when (shape) {
            is QuickShape.Line -> Vec2(
                shape.a.x + (shape.b.x - shape.a.x) * clamped,
                shape.a.y + (shape.b.y - shape.a.y) * clamped,
            )
            is QuickShape.Polyline -> {
                if (shape.points.isEmpty()) return Vec2(0f, 0f)
                if (shape.points.size == 1) return shape.points[0]
                val scaled = clamped * (shape.points.size - 1)
                val index = min(scaled.toInt(), shape.points.size - 2)
                val frac = scaled - index
                val a = shape.points[index]
                val b = shape.points[index + 1]
                Vec2(a.x + (b.x - a.x) * frac, a.y + (b.y - a.y) * frac)
            }
            is QuickShape.Arc -> {
                val angle = shape.startAngleRad + (shape.endAngleRad - shape.startAngleRad) * clamped
                Vec2(
                    shape.center.x + shape.radius * cos(angle),
                    shape.center.y + shape.radius * sin(angle),
                )
            }
            is QuickShape.Ellipse -> {
                val angle = (2.0 * PI * clamped).toFloat()
                Vec2(
                    shape.center.x + shape.radiusX * cos(angle),
                    shape.center.y + shape.radiusY * sin(angle),
                )
            }
            is QuickShape.Rect -> {
                val perimeter = 2f * (shape.width + shape.height)
                var remaining = clamped * perimeter
                val sides = listOf(
                    Triple(shape.origin, Vec2(shape.origin.x + shape.width, shape.origin.y), shape.width),
                    Triple(
                        Vec2(shape.origin.x + shape.width, shape.origin.y),
                        Vec2(shape.origin.x + shape.width, shape.origin.y + shape.height),
                        shape.height,
                    ),
                    Triple(
                        Vec2(shape.origin.x + shape.width, shape.origin.y + shape.height),
                        Vec2(shape.origin.x, shape.origin.y + shape.height),
                        shape.width,
                    ),
                    Triple(
                        Vec2(shape.origin.x, shape.origin.y + shape.height),
                        shape.origin,
                        shape.height,
                    ),
                )
                for ((from, to, length) in sides) {
                    if (remaining <= length || length == perimeter) {
                        val frac = if (length <= 0f) 0f else (remaining / length).coerceIn(0f, 1f)
                        return Vec2(from.x + (to.x - from.x) * frac, from.y + (to.y - from.y) * frac)
                    }
                    remaining -= length
                }
                shape.origin
            }
            is QuickShape.Triangle -> {
                val ab = hypot(shape.b.x - shape.a.x, shape.b.y - shape.a.y)
                val bc = hypot(shape.c.x - shape.b.x, shape.c.y - shape.b.y)
                val ca = hypot(shape.a.x - shape.c.x, shape.a.y - shape.c.y)
                val perimeter = ab + bc + ca
                var remaining = clamped * perimeter
                if (remaining <= ab) {
                    val frac = if (ab <= 0f) 0f else remaining / ab
                    return Vec2(shape.a.x + (shape.b.x - shape.a.x) * frac, shape.a.y + (shape.b.y - shape.a.y) * frac)
                }
                remaining -= ab
                if (remaining <= bc) {
                    val frac = if (bc <= 0f) 0f else remaining / bc
                    return Vec2(shape.b.x + (shape.c.x - shape.b.x) * frac, shape.b.y + (shape.c.y - shape.b.y) * frac)
                }
                remaining -= bc
                val frac = if (ca <= 0f) 0f else (remaining / ca).coerceIn(0f, 1f)
                Vec2(shape.c.x + (shape.a.x - shape.c.x) * frac, shape.c.y + (shape.a.y - shape.c.y) * frac)
            }
        }
    }
}
