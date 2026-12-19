package com.inkframe.feature.canvas

/** Use the displayed bounds for every step so reversing at a limit responds immediately. */
internal class StageBounds(maxWidth: Float, maxHeight: Float) {
    private val right = maxWidth.coerceAtLeast(1f)
    private val bottom = maxHeight.coerceAtLeast(1f)
    private val left = minOf(200f, right)
    private val top = minOf(150f, bottom)

    fun width(value: Float) = value.coerceIn(left, right)
    fun height(value: Float) = value.coerceIn(top, bottom)

    /** Project a corner drag onto the current diagonal, then limit both axes together. */
    fun resize(w: Float, h: Float, dx: Float, dy: Float, corner: Boolean): Pair<Float, Float> {
        if (!corner) return width(w + dx) to height(h + dy)
        val scale = (1f + (dx * w + dy * h) / (w * w + h * h))
            .coerceIn(maxOf(left / w, top / h), minOf(right / w, bottom / h))
        return width(w * scale) to height(h * scale)
    }
}

/** Retain the free pointer position even past a boundary. Only the displayed offset clamps. */
internal class DragAxis(initial: Float, private val low: Float, high: Float) {
    private val upper = high.coerceAtLeast(low)
    val anchor = initial.coerceIn(low, upper)
    private var displacement = 0f

    fun move(delta: Float): Float {
        displacement += delta
        return (anchor + displacement).coerceIn(low, upper)
    }

    fun reset() { displacement = 0f }
}
