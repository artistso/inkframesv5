package com.inkframe.core.common

/**
 * Trailing debounce with a ceiling: each request moves the deadline [quietMs] later, but
 * never beyond [maxWaitMs] after the first unserved request.
 *
 * A plain debounce never fires while requests keep arriving, so an artist who draws without
 * a pause would never be autosaved. All times are milliseconds from one monotonic clock.
 */
class DebounceDeadline(private val quietMs: Long, private val maxWaitMs: Long) {
    init {
        require(quietMs >= 0L) { "quietMs must be >= 0" }
        require(maxWaitMs >= quietMs) { "maxWaitMs must be >= quietMs" }
    }

    private var firstRequestMs: Long? = null

    /** Registers a request at [nowMs] and returns how long to wait before running. */
    fun request(nowMs: Long): Long {
        val first = firstRequestMs ?: nowMs.also { firstRequestMs = it }
        return minOf(quietMs, first + maxWaitMs - nowMs).coerceAtLeast(0L)
    }

    /** Marks pending requests as served, so the next request starts a new window. */
    fun served() {
        firstRequestMs = null
    }
}
