package com.inkframe.core.common

/**
 * Fixed-size ring of recent durations with nearest-rank percentiles, after the per-stroke
 * lag summary in ProCraft's `stroke_lag.rs`.
 *
 * [add] never allocates, so it is safe in a render loop. [percentile] copies and sorts, so
 * call it only when a report is requested. Safe for one writer and any number of readers.
 */
class SampleWindow(capacity: Int = 512) {
    init {
        require(capacity >= 1) { "capacity must be >= 1" }
    }

    private val samples = LongArray(capacity)
    private var next = 0
    private var filled = 0

    val count: Int @Synchronized get() = filled

    @Synchronized
    fun add(value: Long) {
        samples[next] = value
        next = (next + 1) % samples.size
        if (filled < samples.size) filled++
    }

    /** Nearest-rank percentile of the window, or 0 when it is empty. [p] is 1..100. */
    @Synchronized
    fun percentile(p: Int): Long {
        require(p in 1..100) { "percentile must be 1..100" }
        if (filled == 0) return 0L
        val sorted = samples.copyOf(filled)
        sorted.sort()
        val rank = (p * filled + 99) / 100
        return sorted[rank - 1]
    }
}
