package com.inkframe.feature.canvas

import kotlin.math.hypot

/**
 * Pure detector for quick two-finger Undo and three-finger Redo taps on the canvas.
 *
 * A gesture qualifies only when 2 or 3 pointers touch down and all release within
 * [maxDurationMs] while moving less than [maxDriftPx], preventing accidental triggers
 * during pinch-zoom or pan navigation.
 */
internal class MultiFingerTapDetector(
    private val maxDurationMs: Long = 280L,
    private val maxDriftPx: Float = 28f,
) {
    enum class TapAction { NONE, UNDO, REDO }

    private var active = false
    private var startTimeMs = 0L
    private var maxPointers = 0
    private var exceededDrift = false
    private val downPositions = HashMap<Int, Pair<Float, Float>>()

    val movedBeyondTap: Boolean get() = active && exceededDrift

    /** Only an established navigation gesture may hand off to the remaining finger. */
    val canContinuePan: Boolean get() = active && exceededDrift && maxPointers >= 2

    fun reset() {
        active = false
        startTimeMs = 0L
        maxPointers = 0
        exceededDrift = false
        downPositions.clear()
    }

    fun onPointerDown(pointerId: Int, x: Float, y: Float, pointerCount: Int, timeMs: Long) {
        if (!active) {
            active = true
            startTimeMs = timeMs
            maxPointers = pointerCount
            exceededDrift = false
            downPositions.clear()
        } else {
            if (pointerCount > maxPointers) maxPointers = pointerCount
        }
        downPositions[pointerId] = x to y
    }

    fun onPointerMove(pointerId: Int, x: Float, y: Float) {
        if (!active || exceededDrift) return
        val start = downPositions[pointerId] ?: return
        if (hypot((x - start.first).toDouble(), (y - start.second).toDouble()) > maxDriftPx) {
            exceededDrift = true
        }
    }

    /** Two small opposing movements can form a deliberate pinch or rotation,
     * even though neither finger individually crossed the device touch slop. */
    fun onSpanChange(dx: Float, dy: Float) {
        if (active && maxPointers >= 2 && dx * dx + dy * dy > maxDriftPx * maxDriftPx) {
            exceededDrift = true
        }
    }

    fun onAllPointersUp(timeMs: Long): TapAction {
        if (!active) return TapAction.NONE
        val elapsed = timeMs - startTimeMs
        val result = if (!exceededDrift && elapsed in 0L..maxDurationMs) {
            when (maxPointers) {
                2 -> TapAction.UNDO
                3 -> TapAction.REDO
                else -> TapAction.NONE
            }
        } else {
            TapAction.NONE
        }
        reset()
        return result
    }
}
