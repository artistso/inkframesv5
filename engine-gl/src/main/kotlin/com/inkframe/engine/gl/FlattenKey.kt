package com.inkframe.engine.gl

import com.inkframe.core.model.MotionUv

/**
 * Remembers what the compositor last flattened so it can tell whether the next request
 * needs no work, one damaged rectangle, or a full pass. Reuses its arrays between frames.
 *
 * Usage per frame: [begin], one [add] per drawn layer, then [end].
 */
internal class FlattenKey {
    enum class Change { NONE, ONE_SURFACE, FULL }

    private var skins = arrayOfNulls<com.inkframe.core.model.MeshSkin>(16)
    private var stamps = LongArray(16)
    private var textures = IntArray(16)
    private var params = FloatArray(16 * PARAMS)
    private var storedCount = -1

    private var index = 0
    private var structureChanged = false
    private var changedSurfaces = 0

    /** Valid after [end] returned [Change.ONE_SURFACE]. */
    var changedTexture = 0
        private set
    var changedPreviousStamp = 0L
        private set

    /** Forces the next request to do a full pass, for example after targets are cleared. */
    fun invalidate() {
        storedCount = -1
    }

    fun begin() {
        index = 0
        structureChanged = false
        changedSurfaces = 0
    }

    fun add(
        texture: Int,
        stamp: Long,
        opacity: Float,
        blend: Int,
        tintR: Float,
        tintG: Float,
        tintB: Float,
        tintStrength: Float,
        offsetX: Float = 0f,
        offsetY: Float = 0f,
        motion: MotionUv = MotionUv.Identity,
    ) {
        val i = index++
        if (i == stamps.size) {
            skins = skins.copyOf(i * 2)
            stamps = stamps.copyOf(i * 2)
            textures = textures.copyOf(i * 2)
            params = params.copyOf(i * 2 * PARAMS)
        }
        if (skins[i] != motion.skin) structureChanged = true
        skins[i] = motion.skin
        if (i >= storedCount || textures[i] != texture) structureChanged = true
        if (stamps[i] != stamp) {
            changedSurfaces++
            changedTexture = texture
            changedPreviousStamp = stamps[i]
        }
        stamps[i] = stamp
        textures[i] = texture
        val p = i * PARAMS
        param(p, opacity)
        param(p + 1, blend.toFloat())
        param(p + 2, tintR)
        param(p + 3, tintG)
        param(p + 4, tintB)
        param(p + 5, tintStrength)
        param(p + 6, offsetX)
        param(p + 7, offsetY)
        param(p + 8, motion.xx)
        param(p + 9, motion.xy)
        param(p + 10, motion.tx)
        param(p + 11, motion.yx)
        param(p + 12, motion.yy)
        param(p + 13, motion.ty)
    }

    private fun param(at: Int, value: Float) {
        if (params[at] != value) {
            params[at] = value
            structureChanged = true
        }
    }

    fun end(): Change {
        val full = structureChanged || index != storedCount
        storedCount = index
        return when {
            full || changedSurfaces > 1 -> Change.FULL
            changedSurfaces == 1 -> Change.ONE_SURFACE
            else -> Change.NONE
        }
    }

    private companion object {
        const val PARAMS = 14
    }
}
