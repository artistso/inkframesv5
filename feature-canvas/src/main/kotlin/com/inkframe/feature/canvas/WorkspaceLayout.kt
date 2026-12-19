package com.inkframe.feature.canvas

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Distances are in dp. A parent position is the centre of its 56 dp button. */
internal object WorkspaceLayout {
    data class Point(val x: Float, val y: Float)

    /** Preserve placement as a fraction of the available travel, including at either edge. */
    class Travel(val start: Float, end: Float) {
        private val span = (end - start).coerceAtLeast(0f)
        fun fraction(position: Float): Float =
            if (span == 0f) 0f else ((position - start) / span).coerceIn(0f, 1f)
        fun restore(fraction: Float): Float = start + span * fraction.coerceIn(0f, 1f)
    }

    /** Short landscape windows use two staggered columns instead of piling up at the bottom. */
    fun home(width: Float, height: Float, right: Boolean, index: Int, count: Int): Point {
        val top = if (height < 520f) 62f else 92f
        val available = (height - 58f - top).coerceAtLeast(0f)
        val rows = (1 + (available / 74f).toInt()).coerceIn(1, count)
        val column = index / rows
        val x = 48f + column * 72f
        val step = (available / (rows - 1).coerceAtLeast(1)).coerceAtMost(104f)
        return Point(if (right) width - x else x, top + (index % rows) * step)
    }

    /** Seek an inward fan first, then use any safe space for very small windows.
     * Keep label space in both axes. Clamping each button separately causes stacks. */
    fun fan(width: Float, height: Float, parent: Point, count: Int): List<Point> {
        val places = ArrayList<Point>(count)
        val heading = atan2((height * .5f - parent.y).toDouble(), (width * .5f - parent.x).toDouble())
        fun offer(x: Float, y: Float, margin: Float): Boolean {
            if (x < margin || x > width - margin || y < 32f || y > height - 46f) return false
            if (abs(x - parent.x) < 68f && abs(y - parent.y) < 72f) return false
            if (places.any { abs(x - it.x) < 70f && abs(y - it.y) < 66f }) return false
            places.add(Point(x, y))
            return places.size == count
        }
        if (count == 0) return places
        for (margin in listOf(118f, 38f)) {
            for (radius in 98..410 step 78) {
                // Alternate sides of the centreline to balance small action sets.
                for (i in 0..35) {
                    val angle = heading + ((i + 1) / 2) * (if (i % 2 == 0) 1 else -1) * PI / 18
                    val x = parent.x + (radius * cos(angle)).toFloat()
                    val y = parent.y + (radius * sin(angle)).toFloat()
                    if (margin > 40f && y < 116f) continue
                    if (offer(x, y, margin)) return places
                }
            }
        }
        // Repack a tight layout rather than leaving one or two commands off screen.
        val fallback = mutableListOf<Point>()
        for (y in 32..(height.toInt() - 46) step 66) {
            for (x in 38..(width.toInt() - 38) step 70) {
                if (abs(x - parent.x) < 68f && abs(y - parent.y) < 72f) continue
                fallback.add(Point(x.toFloat(), y.toFloat()))
                if (fallback.size == count) return fallback
            }
        }
        return places
    }
}
