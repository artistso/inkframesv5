package com.inkframe.core.model

/**
 * Tick offsets on the full scene clock. Loop points restrict playback without
 * moving the origin of the sound track. Round only after accumulating holds.
 */
class ExposureSheet(holds: List<Int>) {
    private val offsets = LongArray(holds.size + 1).also { ticks ->
        holds.forEachIndexed { index, hold -> ticks[index + 1] = ticks[index] + hold }
    }

    val totalTicks: Long get() = offsets.last()

    fun startTick(frame: Int): Long = offsets[frame]

    fun startMillis(frame: Int, fps: Int): Long =
        startTick(frame) * 1000L / PlaybackOps.clampFps(fps)

    fun durationTicks(range: IntRange): Long =
        if (range.isEmpty()) 0 else offsets[range.last + 1] - offsets[range.first]
}

/** Index sparse keys once per layer, without walking the cel map for every visible row. */
class ExposureColumn(layer: Layer) {
    private val keys = layer.cels.keys.toIntArray().apply { sort() }
    private val carry = layer.holdPrevious

    fun sourceFrame(frame: Int): Int? {
        val index = keys.binarySearch(frame)
        return when {
            index >= 0 -> frame
            carry -> keys.getOrNull(-index - 2)
            else -> null
        }
    }
}
