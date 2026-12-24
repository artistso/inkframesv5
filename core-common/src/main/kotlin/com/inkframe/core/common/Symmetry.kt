package com.inkframe.core.common

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Assisted-drawing symmetry modes enforced by the stroke emitter. */
enum class SymmetryMode {
    /** No symmetry: one copy (the stroke itself). */
    NONE,

    /** Mirror across the vertical axis through the centre. */
    VERTICAL,

    /** Mirror across the horizontal axis through the centre. */
    HORIZONTAL,

    /** Mirror across both axes (4-way kaleidoscope). */
    QUAD,

    /** Rotational copies around the centre; see [Symmetry.transformedPoints]. */
    RADIAL,
}

/**
 * Pure point-transform math for assisted drawing (mirror / radial symmetry).
 *
 * The native stroke emitter applies these transforms to every dab so all copies of
 * a stroke land in the same frame; keeping the math here means the behaviour is
 * unit-tested without GL and shared verbatim with the C++20 mirror in
 * `native/engine/src/symmetry.cpp` (same rotation direction, same clamps).
 */
object Symmetry {

    /** Largest radial copy count (beyond this the copies are sub-pixel at any size). */
    const val MAX_RADIAL_COPIES = 36

    /**
     * Returns one transformed copy of [points] per symmetry image, original first.
     *
     * - [SymmetryMode.VERTICAL]/[SymmetryMode.HORIZONTAL]: 2 copies.
     * - [SymmetryMode.QUAD]: 4 copies (original, vertical, horizontal, both).
     * - [SymmetryMode.RADIAL]: [radialCopies] copies rotated evenly about [center]
     *   (clamped to 2..[MAX_RADIAL_COPIES]); copy k is rotated by k*360°/copies,
     *   counter-clockwise in canvas space (y-down), matching the C++ mirror.
     */
    fun transformedPoints(
        points: List<Vec2>,
        mode: SymmetryMode,
        center: Vec2,
        radialCopies: Int = 8,
    ): List<List<Vec2>> = when (mode) {
        SymmetryMode.NONE -> listOf(points)

        SymmetryMode.VERTICAL -> listOf(
            points,
            points.map { Vec2(2f * center.x - it.x, it.y) },
        )

        SymmetryMode.HORIZONTAL -> listOf(
            points,
            points.map { Vec2(it.x, 2f * center.y - it.y) },
        )

        SymmetryMode.QUAD -> listOf(
            points,
            points.map { Vec2(2f * center.x - it.x, it.y) },
            points.map { Vec2(it.x, 2f * center.y - it.y) },
            points.map { Vec2(2f * center.x - it.x, 2f * center.y - it.y) },
        )

        SymmetryMode.RADIAL -> {
            val copies = radialCopies.coerceIn(2, MAX_RADIAL_COPIES)
            List(copies) { k ->
                if (k == 0) points else points.map { rotate(it, center, (2.0 * PI * k / copies).toFloat()) }
            }
        }
    }

    /** Rotates [p] about [center] by [angleRad] (canvas space, y-down = clockwise on screen). */
    fun rotate(p: Vec2, center: Vec2, angleRad: Float): Vec2 {
        val dx = p.x - center.x
        val dy = p.y - center.y
        val cos = cos(angleRad)
        val sin = sin(angleRad)
        return Vec2(center.x + dx * cos - dy * sin, center.y + dx * sin + dy * cos)
    }

    /** Snaps [angleDeg] to the nearest multiple of [snapDeg] when within [toleranceDeg]. */
    fun snapAngleDeg(angleDeg: Float, snapDeg: Float = 15f, toleranceDeg: Float = 7.5f): Float {
        if (snapDeg <= 0f) return angleDeg
        val snapped = kotlin.math.round(angleDeg / snapDeg) * snapDeg
        return if (absDiff(angleDeg, snapped) <= toleranceDeg) snapped else angleDeg
    }

    private fun absDiff(a: Float, b: Float): Float {
        var d = kotlin.math.abs(a - b) % 360f
        if (d > 180f) d = 360f - d
        return d
    }
}
