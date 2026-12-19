package com.inkframe.core.model

/**
 * Hit-test for the working paper.
 *
 * Rectangular scenes accept every point inside the canvas bounds. Circular scenes
 * accept the ellipse inscribed in those same bounds, matching the OpenGL present
 * mask. The stored document stays rectangular either way, so archive round-trips
 * keep width, height, and the circular flag.
 */
object CanvasMask {
    fun contains(
        x: Float,
        y: Float,
        widthPx: Float,
        heightPx: Float,
        circular: Boolean,
    ): Boolean {
        if (widthPx <= 0f || heightPx <= 0f) return false
        if (x < 0f || y < 0f || x > widthPx || y > heightPx) return false
        if (!circular) return true
        val nx = (x / widthPx - 0.5f) * 2f
        val ny = (y / heightPx - 0.5f) * 2f
        return nx * nx + ny * ny <= 1f
    }
}
