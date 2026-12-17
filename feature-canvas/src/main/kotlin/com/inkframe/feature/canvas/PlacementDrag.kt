package com.inkframe.feature.canvas

import com.inkframe.core.common.IntRect
import com.inkframe.core.common.Vec2
import com.inkframe.engine.gl.CelPlacement
import kotlin.math.*

internal enum class Grip { MOVE, SCALE, ROTATE, BOX }

/** Always resolve from the original grab. Missing/coalesced move events cannot add drift. */
internal class PlacementDrag(
    val pointer: Int,
    val start: Vec2,
    val original: CelPlacement,
    val grip: Grip,
) {
    fun at(point: Vec2): CelPlacement {
        val delta = point - start
        val a = start - original.center
        val b = point - original.center
        return when (grip) {
            Grip.MOVE -> original.translated(original.dx + delta.x, original.dy + delta.y)
            Grip.SCALE -> {
                val distance = hypot(a.x, a.y)
                if (distance < .001f) original else original.copy(
                    scale = (original.scale * hypot(b.x, b.y) / distance).coerceIn(.01f, 64f),
                )
            }
            Grip.ROTATE -> {
                val angle = original.angle + atan2(a.x * b.y - a.y * b.x, a.x * b.x + a.y * b.y)
                val quarter = (PI / 2).toFloat()
                val near = round(angle / quarter) * quarter
                original.copy(angle = if (abs(near - angle) < .035f) near else angle)
            }
            Grip.BOX -> original
        }
    }

    fun rectangle(point: Vec2, width: Int, height: Int): IntRect? {
        val left = floor(min(start.x, point.x)).toInt().coerceIn(0, width)
        val top = floor(min(start.y, point.y)).toInt().coerceIn(0, height)
        val right = ceil(max(start.x, point.x)).toInt().coerceIn(0, width)
        val bottom = ceil(max(start.y, point.y)).toInt().coerceIn(0, height)
        return if (right > left && bottom > top) IntRect(left, top, right - left, bottom - top) else null
    }
}

internal fun CelPlacement.rotationGrip(gap: Float) =
    position(.5f, -gap / (source.h * scale))

internal fun CelPlacement.gripAt(point: Vec2, dp: Float): Grip {
    if (point.distanceTo(rotationGrip(30 * dp)) < 16 * dp) return Grip.ROTATE
    // Very small selections need a usable center. The scale and rotate buttons still work.
    if (point.distanceTo(center) < 12 * dp) return Grip.MOVE
    if (corners().any { it.distanceTo(point) < 15 * dp }) return Grip.SCALE
    return Grip.MOVE
}
