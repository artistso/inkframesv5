package com.inkframe.core.common

/**
 * Inscribed elliptical paper mask used by circular canvas mode.
 *
 * The mask is the ellipse that fills the document rectangle, matching the GPU
 * present shader: a point is inside when `((x/w-0.5)*2)^2 + ((y/h-0.5)*2)^2 <= 1`.
 * Rectangular scenes never call this helper.
 */
object CircularCanvasMask {
    fun contains(x: Float, y: Float, width: Float, height: Float): Boolean {
        if (width <= 0f || height <= 0f) return false
        if (x < 0f || y < 0f || x > width || y > height) return false
        val nx = (x / width - 0.5f) * 2f
        val ny = (y / height - 0.5f) * 2f
        return nx * nx + ny * ny <= 1f
    }

    /**
     * True when a stroke, fill, or eyedropper sample may edit this canvas point.
     * Rectangular documents accept every in-bounds point. Circular documents also
     * require the point to lie inside the inscribed ellipse.
     */
    fun acceptsInput(x: Float, y: Float, width: Float, height: Float, circular: Boolean): Boolean {
        if (width <= 0f || height <= 0f) return false
        if (x < 0f || y < 0f || x >= width || y >= height) return false
        return !circular || contains(x, y, width, height)
    }

    /**
     * Clears pixels outside the inscribed ellipse to transparent black.
     * The bitmap container stays rectangular so archive and export sizes do not change.
     */
    fun clipArgb(pixels: IntArray, width: Int, height: Int) {
        require(width > 0 && height > 0) { "mask size must be positive" }
        require(pixels.size >= width * height) { "pixel buffer is smaller than ${width}x$height" }
        val cx = (width - 1) * 0.5f
        val cy = (height - 1) * 0.5f
        val rx = width * 0.5f
        val ry = height * 0.5f
        var index = 0
        for (y in 0 until height) {
            val ny = (y - cy) / ry
            val ny2 = ny * ny
            for (x in 0 until width) {
                val nx = (x - cx) / rx
                if (nx * nx + ny2 > 1f) {
                    pixels[index] = 0
                }
                index += 1
            }
        }
    }
}
