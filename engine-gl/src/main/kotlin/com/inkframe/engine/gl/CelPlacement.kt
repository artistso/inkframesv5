package com.inkframe.engine.gl

import com.inkframe.core.common.IntRect
import com.inkframe.core.common.Vec2
import kotlin.math.*

/** Canvas coordinates are top-left pixel edges. All handles and the shader share this pivot. */
data class CelPlacement(
    val surfaceId: Long,
    val source: IntRect,
    val dx: Float = 0f,
    val dy: Float = 0f,
    val scale: Float = 1f,
    val angle: Float = 0f,
    val pixel: Boolean = true,
) {
    init {
        require(source.w > 0 && source.h > 0)
        require(dx.isFinite() && dy.isFinite() && angle.isFinite() && scale in .01f..64f)
    }

    val origin = Vec2(source.x + source.w / 2f, source.y + source.h / 2f)
    val center = origin + Vec2(dx, dy)
    val changed get() = dx != 0f || dy != 0f || scale != 1f || angle != 0f

    fun position(u: Float, v: Float): Vec2 {
        val x = (u - .5f) * source.w * scale
        val y = (v - .5f) * source.h * scale
        return center + Vec2(x * cos(angle) - y * sin(angle), y * cos(angle) + x * sin(angle))
    }

    fun corners() = listOf(position(0f, 0f), position(1f, 0f), position(1f, 1f), position(0f, 1f))

    fun translated(x: Float, y: Float) = copy(
        dx = if (pixel) round(x) else x, dy = if (pixel) round(y) else y,
    )

    /** Both the cut and the destination must be restored by Undo. */
    fun dirtyRect(width: Int, height: Int): IntRect {
        val pts = corners()
        val x = max(0, min(source.x, floor(pts.minOf { it.x }).toInt()))
        val y = max(0, min(source.y, floor(pts.minOf { it.y }).toInt()))
        val r = min(width, max(source.right, ceil(pts.maxOf { it.x }).toInt()))
        val b = min(height, max(source.bottom, ceil(pts.maxOf { it.y }).toInt()))
        return IntRect(x, y, r - x, b - y)
    }

    fun clips(width: Int, height: Int) = corners().any {
        it.x < -.001f || it.y < -.001f || it.x > width + .001f || it.y > height + .001f
    }
}
