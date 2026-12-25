package com.inkframe.core.model

import kotlin.math.*

/** Top-left origin. One weight per vertex, shared by every frame in a layer. */
class WeightGrid private constructor(val values: FloatArray) {
    companion object {
        const val SIDE = 13
        const val COUNT = SIDE * SIDE
        fun uniform(value: Float) = WeightGrid(FloatArray(COUNT) { value.coerceIn(0f, 1f) })
        fun decode(values: List<Float>): WeightGrid? =
            if (values.size == COUNT && values.all { it in 0f..1f }) WeightGrid(values.toFloatArray()) else null
    }

    fun paint(x: Float, y: Float, radius: Float, strength: Float, aspect: Float): WeightGrid {
        val next = values.copyOf()
        for (i in next.indices) {
            val dx = (i % SIDE / (SIDE - 1f) - x) * aspect
            val dy = i / SIDE / (SIDE - 1f) - y
            val falloff = (1f - hypot(dx, dy) / radius.coerceAtLeast(0.001f)).coerceAtLeast(0f)
            next[i] = (next[i] + strength * falloff).coerceIn(0f, 1f)
        }
        return WeightGrid(next)
    }

    override fun equals(other: Any?) = this === other || other is WeightGrid && values.contentEquals(other.values)
    override fun hashCode() = values.contentHashCode()
}

/** The second influence is the same artwork with only its own joint disabled. */
data class MeshSkin(val base: MotionUv, val weights: WeightGrid)

object JointSolver {
    /** Solve in the upper layer's parent space, before camera and ancestor motion.
     * Tip is an artwork-space landmark. Translation and uniform scale stay keyed as authored. */
    fun pose(scene: Scene, canvas: CanvasSpec, childId: String, frame: Int,
             tipX: Float, tipY: Float, targetX: Float, targetY: Float, flip: Boolean): Scene? {
        val child = scene.layerById(childId) ?: return null
        val upper = scene.layerById(child.motion.parent ?: return null) ?: return null
        if (child.locked || upper.locked || frame !in 0 until scene.frameCount) return null
        val p = upper.motion
        val q = child.motion
        val a = p.sample(scene, frame)
        val b = q.sample(scene, frame)
        val w = canvas.widthPx.toDouble()
        val h = canvas.heightPx.toDouble()
        val ax = (q.pivotX + b.x - p.pivotX) * w
        val ay = (q.pivotY + b.y - p.pivotY) * h
        val bx = (tipX - q.pivotX) * w
        val by = (tipY - q.pivotY) * h
        val l1 = hypot(ax, ay) * a.scale
        val l2 = hypot(bx, by) * a.scale * b.scale
        if (min(l1, l2) < 0.001) return null
        val dx = (targetX - p.pivotX - a.x) * w
        val dy = (targetY - p.pivotY - a.y) * h
        val d = hypot(dx, dy).coerceIn(abs(l1 - l2), l1 + l2)
        val elbow = acos(((d*d - l1*l1 - l2*l2) / (2*l1*l2)).coerceIn(-1.0, 1.0)) *
            (if (flip) -1 else 1)
        val shoulder = atan2(dy, dx) - atan2(l2 * sin(elbow), l1 + l2 * cos(elbow))
        fun nearest(rad: Double, prior: Float): Float {
            val angle = Math.toDegrees(rad)
            val near = angle + 360 * round((prior - angle) / 360)
            return (if (near in -360.0..360.0) near else Math.IEEEremainder(near, 360.0)).toFloat()
        }
        val angleA = nearest(shoulder - atan2(ay, ax), a.degrees)
        val angleB = nearest(elbow + atan2(ay, ax) - atan2(by, bx), b.degrees)
        return scene.copy(layers = scene.layers.map { part ->
            when (part.id) {
                upper.id -> part.copy(motion = p.put(a.copy(degrees = angleA)))
                child.id -> part.copy(motion = q.put(b.copy(degrees = angleB)))
                else -> part
            }
        })
    }
}
