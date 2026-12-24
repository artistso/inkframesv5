package com.inkframe.core.model

/** Preview-only afterimages. No cloned cels, document writes or export entries. */
data class GhostTrail(
    val enabled: Boolean = false,
    val depth: Int = 3,
    val strength: Float = .42f,
    val duringPlayback: Boolean = true,
) {
    init {
        require(depth in 1..8 && strength in .05f..1f)
    }

    fun plan(
        layer: Layer, frame: Int, current: Long?, range: IntRange, wrap: Boolean,
    ): List<OnionGhost> {
        if (!enabled || frame !in range) return emptyList()
        val result = ArrayList<OnionGhost>(depth)
        val count = range.last - range.first + 1
        for (distance in 1..minOf(depth, count - 1)) {
            var previous = frame - distance
            if (previous < range.first) {
                if (!wrap) break
                previous += count
            }
            val id = layer.celAt(previous)?.surfaceId ?: continue
            if (id == current || result.any { it.surfaceId == id }) continue
            val fade = (depth + 1 - distance) / depth.toFloat()
            result += OnionGhost(id, strength * fade, RgbaColor(.25f, .85f, 1f), .7f, -distance)
        }
        result.reverse()
        return result
    }
}
