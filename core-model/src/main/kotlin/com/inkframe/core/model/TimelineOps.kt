package com.inkframe.core.model

/**
 * Pure timeline editing operations on the document model — the exposure-sheet edits an
 * animator relies on: clear / move / duplicate / paste cels, insert / remove frames, and
 * explicit per-frame hold timing.
 *
 * Everything here is a referentially-transparent transformation returning new immutable
 * model objects, so it is fully unit-testable without GL. Operations are explicit about
 * GPU surfaces:
 *
 *  - **move** keeps a cel's `surfaceId` (the same pixels relocate on the timeline).
 *  - **duplicate / paste** require a caller-supplied `newSurfaceId` because the result
 *    must be independently editable; the engine clones the source surface's pixels into
 *    that id (see `PaintEngine.cloneSurface`). The model only records the new handle.
 *
 * "Frame" operations act across the whole [Scene] (all layers and hold entries) like a
 * real timeline insert/remove; per-layer cel edits act on a single [Layer].
 */
object TimelineOps {

    // ---- Single-cel edits (per layer) --------------------------------------

    /** The explicit cel drawn *on* [frame] (not a held cel from an earlier frame). */
    fun explicitCel(layer: Layer, frame: Int): Cel? = layer.cels[frame]

    /** Removes the explicit cel at [frame], if any. Frames after it may then re-expose
     * an earlier cel via sparse cel holds, matching exposure-sheet behaviour. */
    fun clearCel(layer: Layer, frame: Int): Layer =
        if (layer.cels.containsKey(frame)) layer.copy(cels = layer.cels - frame) else layer

    /** Places (or replaces) [cel] at [frame]. */
    fun setCel(layer: Layer, frame: Int, cel: Cel): Layer =
        layer.copy(cels = layer.cels + (frame to cel))

    /**
     * Moves the explicit cel at [from] to [to], overwriting any cel already at [to].
     * Keeps the same `surfaceId` (the pixels relocate). No-op if [from] has no cel or
     * [from] == [to].
     */
    fun moveCel(layer: Layer, from: Int, to: Int): Layer {
        val cel = layer.cels[from] ?: return layer
        if (from == to) return layer
        val newCels = layer.cels.toMutableMap()
        newCels.remove(from)
        newCels[to] = cel
        return layer.copy(cels = newCels)
    }

    /**
     * Duplicates the explicit cel at [from] onto [to] as an independent cel using
     * [newSurfaceId] (the engine must copy pixels into it). Returns the unchanged layer
     * if [from] has no explicit cel.
     */
    fun duplicateCel(layer: Layer, from: Int, to: Int, newSurfaceId: Long): Layer {
        val src = layer.cels[from] ?: return layer
        val copy = Cel(surfaceId = newSurfaceId, transform = src.transform)
        return layer.copy(cels = layer.cels + (to to copy))
    }

    /**
     * Pastes [clipboardCel] onto [frame] as an independent cel using [newSurfaceId].
     * The clipboard cel's transform is preserved.
     */
    fun pasteCel(layer: Layer, frame: Int, clipboardCel: Cel, newSurfaceId: Long): Layer {
        val pasted = Cel(surfaceId = newSurfaceId, transform = clipboardCel.transform)
        return layer.copy(cels = layer.cels + (frame to pasted))
    }

    /**
     * Shifts every explicit cel at frame >= [fromFrame] by [delta] frames. Used as the
     * primitive for inserting/removing authored frames. Cels that would move to a negative
     * frame are dropped.
     */
    fun shiftCels(layer: Layer, fromFrame: Int, delta: Int): Layer {
        if (delta == 0) return layer
        val result = HashMap<Int, Cel>()
        for ((k, v) in layer.cels) {
            if (k < fromFrame) {
                result[k] = v
            } else {
                val nk = k + delta
                if (nk >= 0) result[nk] = v
            }
        }
        return layer.copy(cels = result)
    }

    // ---- Frame edits (whole scene) -----------------------------------------

    /**
     * Inserts [count] authored frames before index [at] across all layers. Later cels
     * shift right and new hold entries begin at 1 tick.
     */
    fun insertFrames(scene: Scene, at: Int, count: Int = 1): Scene {
        require(count >= 1) { "count must be >= 1" }
        val clampedAt = at.coerceIn(0, scene.frameCount)
        fun shift(f: Int) = if (f >= clampedAt) f + count else f
        val layers = scene.layers.map { shiftCels(it, clampedAt, count).copy(motion = it.motion.remap(::shift)) }
        val newCount = scene.frameCount + count
        val holds = scene.holds.toMutableList().apply {
            repeat(count) { add(clampedAt, Scene.MIN_HOLD) }
        }
        return scene.copy(
            layers = layers,
            frameCount = newCount,
            camera = scene.camera.remap(::shift),
            holds = holds,
            playbackRange = expandRange(scene.playbackRange, clampedAt, count, newCount),
        )
    }

    /**
     * Removes [count] authored frames starting at [at] across all layers. Explicit cels on
     * removed frames are deleted, later cels shift left, and matching hold entries are
     * removed. A scene always retains one frame with a 1-tick hold.
     */
    fun removeFrames(scene: Scene, at: Int, count: Int = 1): Scene {
        require(count >= 1) { "count must be >= 1" }
        val clampedAt = at.coerceIn(0, scene.frameCount - 1)
        val removable = count.coerceAtMost(scene.frameCount - clampedAt)
        val keepCount = (scene.frameCount - removable).coerceAtLeast(1)
        if (removable <= 0 || keepCount == scene.frameCount) return scene

        fun shift(f: Int): Int? = when {
            f < clampedAt -> f
            f < clampedAt + removable -> null
            else -> f - removable
        }
        val layers = scene.layers.map { layer ->
            val result = HashMap<Int, Cel>()
            for ((k, v) in layer.cels) {
                when {
                    k < clampedAt -> result[k] = v
                    k < clampedAt + removable -> Unit
                    else -> result[k - removable] = v
                }
            }
            layer.copy(cels = result, motion = layer.motion.remap(::shift))
        }

        val holds = scene.holds.toMutableList().apply {
            repeat(removable) {
                if (clampedAt < size) removeAt(clampedAt)
            }
        }.let { remaining ->
            if (remaining.isEmpty()) listOf(Scene.MIN_HOLD) else remaining
        }

        return scene.copy(
            layers = layers,
            frameCount = keepCount,
            camera = scene.camera.remap(::shift),
            holds = holds,
            playbackRange = clampRange(scene.playbackRange, keepCount),
        )
    }

    /** Sets the exposure count for one authored frame, clamped to the supported 1..8 range. */
    fun setHold(scene: Scene, frame: Int, hold: Int): Scene {
        val index = frame.coerceIn(0, scene.frameCount - 1)
        val value = hold.coerceIn(Scene.MIN_HOLD, Scene.MAX_HOLD)
        if (scene.holds[index] == value) return scene
        val holds = scene.holds.toMutableList()
        holds[index] = value
        return scene.copy(holds = holds)
    }

    /** Adds [delta] ticks to one frame's hold, respecting the 1..8 parity range. */
    fun adjustHold(scene: Scene, frame: Int, delta: Int): Scene =
        setHold(scene, frame, scene.holdAt(frame) + delta)

    /**
     * Extends the exposure of the authored frame at [frame] without inserting fake frames.
     * This matches the web model's independent `holds[]` timing array.
     */
    fun extendExposure(scene: Scene, frame: Int, holdFrames: Int = 1): Scene {
        require(holdFrames >= 1) { "holdFrames must be >= 1" }
        return adjustHold(scene, frame, holdFrames)
    }

    /** Sets every frame's hold count to [hold] (clamped to 1..8), e.g. 1 for ones or 2 for twos. */
    fun setAllHolds(scene: Scene, hold: Int): Scene {
        val value = hold.coerceIn(Scene.MIN_HOLD, Scene.MAX_HOLD)
        return scene.copy(holds = List(scene.frameCount) { value })
    }

    /** Reverses frame order, cels across all layers, and per-frame holds. */
    fun reverseFrames(scene: Scene): Scene {
        val n = scene.frameCount
        if (n <= 1) return scene
        val reversedLayers = scene.layers.map { layer ->
            val remapped = HashMap<Int, Cel>(layer.cels.size)
            for ((k, v) in layer.cels) {
                if (k in 0 until n) remapped[n - 1 - k] = v
            }
            layer.copy(cels = remapped, motion = layer.motion.remap { n - 1 - it })
        }
        return scene.copy(
            layers = reversedLayers,
            camera = scene.camera.remap { n - 1 - it },
            holds = scene.holds.reversed(),
        )
    }

    /**
     * Appends mirrored interior frames (`n-2 downTo 1`) to create a seamless ping-pong cycle,
     * capped at [maxFrames].
     */
    fun pingPong(scene: Scene, maxFrames: Int = 120): Scene {
        val n = scene.frameCount
        if (n <= 2) return scene
        val mirrorIndices = (n - 2 downTo 1).take((maxFrames - n).coerceAtLeast(0))
        if (mirrorIndices.isEmpty()) return scene

        val newCount = n + mirrorIndices.size
        val mirroredLayers = scene.layers.map { layer ->
            val remapped = HashMap<Int, Cel>(layer.cels)
            mirrorIndices.forEachIndexed { offset, srcFrame ->
                layer.cels[srcFrame]?.let { cel -> remapped[n + offset] = cel }
            }
            layer.copy(cels = remapped, motion = layer.motion.mirrored(scene, mirrorIndices))
        }
        val mirroredHolds = scene.holds + mirrorIndices.map { scene.holdAt(it) }
        return scene.copy(
            layers = mirroredLayers,
            camera = scene.camera.mirrored(scene, mirrorIndices),
            frameCount = newCount,
            holds = mirroredHolds,
            playbackRange = 0 until newCount,
        )
    }

    /** Reorders authored frame [from] to index [to] across all layers and hold entries. */
    fun moveFrame(scene: Scene, from: Int, to: Int): Scene {
        val n = scene.frameCount
        if (n <= 1) return scene
        val src = from.coerceIn(0, n - 1)
        val dst = to.coerceIn(0, n - 1)
        if (src == dst) return scene

        val order = (0 until n).toMutableList()
        val moved = order.removeAt(src)
        order.add(dst, moved)
        // oldIndex -> newIndex map
        val newIndexOf = IntArray(n)
        order.forEachIndexed { newIdx, oldIdx -> newIndexOf[oldIdx] = newIdx }

        val remappedLayers = scene.layers.map { layer ->
            val remapped = HashMap<Int, Cel>(layer.cels.size)
            for ((k, v) in layer.cels) {
                if (k in 0 until n) remapped[newIndexOf[k]] = v
            }
            layer.copy(cels = remapped, motion = layer.motion.remap { newIndexOf[it] })
        }
        val remappedHolds = order.map { oldIdx -> scene.holdAt(oldIdx) }
        return scene.copy(
            layers = remappedLayers,
            camera = scene.camera.remap { newIndexOf[it] },
            holds = remappedHolds,
        )
    }

    // ---- Range helpers ------------------------------------------------------

    private fun expandRange(range: IntRange, at: Int, count: Int, newFrameCount: Int): IntRange {
        val first = if (range.first >= at) range.first + count else range.first
        val last = if (range.last >= at) range.last + count else range.last
        return first.coerceIn(0, newFrameCount - 1)..last.coerceIn(0, newFrameCount - 1)
    }

    private fun clampRange(range: IntRange, newFrameCount: Int): IntRange {
        val last = newFrameCount - 1
        val a = range.first.coerceIn(0, last)
        val b = range.last.coerceIn(a, last)
        return a..b
    }
}
