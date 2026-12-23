package com.inkframe.core.model

/**
 * Schedules playback ticks against absolute deadlines on a monotonic clock.
 *
 * Sleeping for a whole-millisecond frame duration after every tick accumulates error: 24 fps
 * becomes 41 ms instead of 41.67 ms, and the time spent advancing and rendering is added on
 * top. Here tick `n` is always due at `start + n / fps`, so errors never add up.
 */
class PlaybackClock(fps: Int, private val startNs: Long) {
    private val fps = PlaybackOps.clampFps(fps)
    private var servedTicks = 0L

    private fun dueNs(tick: Long): Long = startNs + tick * NANOS_PER_SECOND / fps

    /** Milliseconds to sleep, rounded up, until the next tick is due (0 when already due). */
    fun delayMs(nowNs: Long): Long =
        ((dueNs(servedTicks + 1) - nowNs + NANOS_PER_MILLI - 1) / NANOS_PER_MILLI).coerceAtLeast(0L)

    /**
     * Returns how many ticks to advance now. More than one means the app fell behind, and the
     * caller should skip those frames to stay in time. After a stall longer than
     * [MAX_CATCH_UP_TICKS] the schedule restarts instead of racing to catch up.
     */
    fun takeDueTicks(nowNs: Long): Int {
        var due = 0
        while (dueNs(servedTicks + 1) <= nowNs) {
            servedTicks++
            due++
            if (due == MAX_CATCH_UP_TICKS) {
                val elapsed = nowNs - startNs
                servedTicks = maxOf(servedTicks, elapsed / NANOS_PER_SECOND * fps + elapsed % NANOS_PER_SECOND * fps / NANOS_PER_SECOND)
                break
            }
        }
        return due
    }

    companion object {
        const val MAX_CATCH_UP_TICKS = 4
        private const val NANOS_PER_SECOND = 1_000_000_000L
        private const val NANOS_PER_MILLI = 1_000_000L
    }
}
