package com.inkframe.feature.canvas

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * One open request, from optional background conversion through the GL/UI handoff.
 * Only GL waits. Cancellation and timeout close the gate to a late main-thread post.
 * Once the UI has claimed it, the GL thread must observe the actual publication result.
 */
internal class ArchiveHandoff(val owner: Any?) {
    private val done = CountDownLatch(1)
    private var outcome: Result<Unit>? = null

    @Synchronized private fun complete(block: () -> Unit) {
        if (outcome != null) return
        outcome = runCatching(block)
        done.countDown()
    }

    fun cancel() = complete { error("Open interrupted or superseded") }

    fun publish(dispatch: (() -> Unit) -> Boolean, install: () -> Unit) {
        if (!dispatch { complete(install) }) cancel()
        try {
            if (!done.await(2, TimeUnit.SECONDS)) cancel()
        } catch (_: InterruptedException) {
            cancel()
            Thread.currentThread().interrupt()
        }
        synchronized(this) { checkNotNull(outcome).getOrThrow() }
    }
}
