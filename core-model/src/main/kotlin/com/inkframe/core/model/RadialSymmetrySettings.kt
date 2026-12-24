package com.inkframe.core.model

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure configuration and geometry helper for user-configurable N-segment radial symmetry
 * (supports any segment count in [MIN_SEGMENTS]..[MAX_SEGMENTS], not only 8).
 */
data class RadialSymmetrySettings(
    val enabled: Boolean = false,
    val segments: Int = DEFAULT_SEGMENTS,
) {
    val clampedSegments: Int
        get() = segments.coerceIn(MIN_SEGMENTS, MAX_SEGMENTS)

    fun withSegments(count: Int): RadialSymmetrySettings =
        copy(segments = count.coerceIn(MIN_SEGMENTS, MAX_SEGMENTS))

    companion object {
        const val MIN_SEGMENTS = 2
        const val MAX_SEGMENTS = 32
        const val DEFAULT_SEGMENTS = 8

        /**
         * Returns the [segments] radially rotated copies of ([x], [y]) about ([centerX], [centerY]).
         * Index 0 is always the original point.
         */
        fun radialPoints(
            centerX: Float,
            centerY: Float,
            x: Float,
            y: Float,
            segments: Int,
        ): List<Pair<Float, Float>> {
            val n = segments.coerceIn(MIN_SEGMENTS, MAX_SEGMENTS)
            val dx = x - centerX
            val dy = y - centerY
            val step = (2.0 * PI) / n
            return List(n) { i ->
                if (i == 0) {
                    x to y
                } else {
                    val angle = step * i
                    val c = cos(angle).toFloat()
                    val s = sin(angle).toFloat()
                    (centerX + dx * c - dy * s) to (centerY + dx * s + dy * c)
                }
            }
        }
    }
}
