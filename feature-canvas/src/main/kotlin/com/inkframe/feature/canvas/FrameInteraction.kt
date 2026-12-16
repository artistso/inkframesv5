package com.inkframe.feature.canvas

/** Fixed pages keep targets still when selection changes within the visible set. */
internal fun firstVisibleFrame(current: Int, capacity: Int): Int {
    require(capacity > 0)
    return current.coerceAtLeast(0) / capacity * capacity
}

internal data class FramePoint(val x: Float, val y: Float)

/** Ignore empty slots, the add button and releases in the middle of the artwork. */
internal fun frameTarget(
    points: List<FramePoint>, existing: Int, x: Float, y: Float, radius: Float,
): Int {
    var best = -1
    var distance = radius * radius
    for (i in 0 until minOf(existing, points.size)) {
        val dx = x - points[i].x
        val dy = y - points[i].y
        val squared = dx * dx + dy * dy
        if (squared <= distance) {
            distance = squared
            best = i
        }
    }
    return best
}

internal class FrameTrack(holds: List<Int>) {
    private val edges = IntArray(holds.size + 1)
    init {
        require(holds.isNotEmpty())
        for (i in holds.indices) edges[i + 1] = edges[i] + holds[i].coerceAtLeast(1)
    }

    fun fraction(edge: Int): Float = edges[edge].toFloat() / edges.last()

    fun frameAt(x: Float, width: Float): Int {
        val position = (x / width.coerceAtLeast(1f)).coerceIn(0f, 1f)
        var lo = 0
        var hi = edges.lastIndex
        while (lo + 1 < hi) {
            val mid = (lo + hi) / 2
            if (position < fraction(mid)) hi = mid else lo = mid
        }
        return lo
    }
}
