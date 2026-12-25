package com.inkframe.core.model

import kotlin.math.cos
import kotlin.math.sin

/** Normalized translation, uniform scale and clockwise degrees in artwork space.
 * The outgoing cubic has x controls at 1/3 and 2/3, so x(t) = t exactly. */
data class MotionKey(
    val frame: Int,
    val x: Float = 0f,
    val y: Float = 0f,
    val scale: Float = 1f,
    val degrees: Float = 0f,
    val depth: Float = 0f,
    val out: Float = 0f,
    val into: Float = 1f,
    val jaw: Float = 1f,
) {
    fun progress(t: Float): Float {
        val u = 1f - t
        return 3f * u * u * t * out + 3f * u * t * t * into + t * t * t
    }
}

data class MotionTrack(
    val keys: List<MotionKey> = emptyList(),
    val pivotX: Float = 0.5f,
    val pivotY: Float = 0.5f,
    val parent: String? = null,
    val weights: WeightGrid? = null,
) {
    init { require((1 until keys.size).all { keys[it - 1].frame < keys[it].frame }) }

    fun put(key: MotionKey): MotionTrack =
        copy(keys = (keys.filterNot { it.frame == key.frame } + key).sortedBy { it.frame })

    fun remove(frame: Int) = copy(keys = keys.filterNot { it.frame == frame })

    fun remap(index: (Int) -> Int?): MotionTrack {
        if (keys.isEmpty()) return this
        return copy(keys = keys.mapNotNull { k -> index(k.frame)?.let { k.copy(frame = it) } }.sortedBy { it.frame })
    }

    fun sample(scene: Scene, frame: Int): MotionKey {
        if (keys.isEmpty()) return MotionKey(frame)
        val found = keys.binarySearchBy(frame) { it.frame }
        if (found >= 0) return keys[found]
        val right = -found - 1
        if (right == 0) return keys.first().copy(frame = frame)
        if (right == keys.size) return keys.last().copy(frame = frame)
        val a = keys[right - 1]
        val b = keys[right]
        val ticks = scene.motionTicks
        val t = a.progress((ticks[frame] - ticks[a.frame]).toFloat() / (ticks[b.frame] - ticks[a.frame]))
        fun mix(from: Float, to: Float) = from + t * (to - from)
        return MotionKey(frame, mix(a.x, b.x), mix(a.y, b.y), mix(a.scale, b.scale),
            mix(a.degrees, b.degrees), mix(a.depth, b.depth), a.out, a.into, mix(a.jaw, b.jaw))
    }

    fun mirrored(scene: Scene, frames: List<Int>): MotionTrack {
        if (keys.isEmpty()) return this
        // Materialize the return leg, including partial cycles cut by the frame cap.
        val turn = scene.frameCount - 1
        return put(sample(scene, turn)).let { forward ->
            forward.copy(keys = forward.keys + frames.mapIndexed { i, f ->
                sample(scene, f).copy(frame = scene.frameCount + i)
            })
        }
    }
}

/** Inverse sampling map in OpenGL UV coordinates, precomputed off the GL thread. */
data class MotionUv(
    val xx: Float, val xy: Float, val tx: Float,
    val yx: Float, val yy: Float, val ty: Float,
    val skin: MeshSkin? = null,
) {
    companion object { val Identity = MotionUv(1f, 0f, 0f, 0f, 1f, 0f) }
}

object MotionRig {
    fun canParent(scene: Scene, child: String, parent: String?): Boolean {
        var current = parent
        var remaining = scene.layers.size
        while (current != null) {
            if (current == child || remaining-- <= 0) return false
            val layer = scene.layerById(current) ?: return false
            current = layer.motion.parent
        }
        return true
    }

    /** Compose child → ancestors → camera in pixels, then invert and flip the UV y axis. */
    fun uv(scene: Scene, canvas: CanvasSpec, layer: Layer, frame: Int): MotionUv {
        val rigid = rigidUv(scene, canvas, layer, frame)
        val weights = layer.motion.weights ?: return rigid
        val base = rigidUv(scene, canvas, layer.copy(motion = layer.motion.copy(keys = emptyList())), frame)
        return if (base == rigid) rigid else rigid.copy(skin = MeshSkin(base, weights))
    }

    private fun rigidUv(scene: Scene, canvas: CanvasSpec, layer: Layer, frame: Int): MotionUv {
        if (scene.camera.keys.isEmpty() && layer.motion.parent == null && layer.motion.keys.isEmpty()) {
            return MotionUv.Identity
        }
        val w = canvas.widthPx.toDouble()
        val h = canvas.heightPx.toDouble()
        var a = 1.0
        var b = 0.0
        var x = 0.0
        var y = 0.0
        fun apply(track: MotionTrack, camera: Boolean) {
            if (track.keys.isEmpty()) return
            val pose = track.sample(scene, frame)
            val angle = Math.toRadians(pose.degrees.toDouble())
            val c = cos(angle) * pose.scale
            val s = sin(angle) * pose.scale
            val px = w * track.pivotX
            val py = h * track.pivotY
            val factor = if (camera) 1.0 - layer.depthGroup.parallaxFactor * pose.depth else 1.0
            val dx = x - px
            val dy = y - py
            x = c * dx - s * dy + px + pose.x * w * factor
            y = s * dx + c * dy + py + pose.y * h * factor
            val oldA = a
            a = c * a - s * b
            b = s * oldA + c * b
        }
        var part: Layer? = layer
        var remaining = scene.layers.size
        while (part != null && remaining-- > 0) {
            apply(part.motion, false)
            part = part.motion.parent?.let { scene.layerById(it) }
        }
        apply(scene.camera, true)
        val det = a * a + b * b
        if (!det.isFinite() || det < 1e-20) return MotionUv.Identity
        val u = a / det
        val v = b / det
        // Mouth aperture is local to this layer and does not stretch attached parts.
        val jaw = if (layer.motion.keys.isEmpty()) 1f else layer.motion.sample(scene, frame).jaw
        val anchor = 1.0 - layer.motion.pivotY
        return MotionUv(u.toFloat(), if (v == 0.0) 0f else (-v * h / w).toFloat(), ((v * (h - y) - u * x) / w).toFloat(),
            (v * w / h / jaw).toFloat(), (u / jaw).toFloat(),
            (anchor + (1 - (v * x + u * (h - y)) / h - anchor) / jaw).toFloat())
    }
}
