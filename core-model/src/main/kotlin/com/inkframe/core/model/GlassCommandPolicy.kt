package com.inkframe.core.model

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure command policy for the Glass Horizon studio controls.
 *
 * Compose screens call these helpers so timeline scrubbing, ring visibility,
 * layer-opacity steps, hold indicators, and the offline status report stay
 * deterministic without an Android runtime.
 */
object GlassCommandPolicy {
    val opacitySteps: FloatArray = floatArrayOf(1f, 0.75f, 0.5f, 0.25f)

    fun nextOpacity(current: Float): Float {
        val index = opacitySteps.indexOfFirst { abs(it - current) < 0.02f }
        val next = if (index < 0) 0 else index + 1
        return opacitySteps[next % opacitySteps.size]
    }

    fun opacityLabel(opacity: Float): String =
        "OP ${(opacity.coerceIn(0f, 1f) * 100f).roundToInt()}"

    /** Maps a horizontal fraction of the scrub rail onto an existing frame index. */
    fun scrubIndex(fraction: Float, frameCount: Int): Int {
        if (frameCount <= 0) return 0
        val clamped = fraction.coerceIn(0f, 0.999999f)
        return (clamped * frameCount).toInt().coerceIn(0, frameCount - 1)
    }

    /**
     * Slot count for the perimeter board and scrub rail.
     *
     * All-rings mode keeps the expanded board (at least [minimumWhenExpanded] slots,
     * capped by [capacity]). Focusing the current ring shows only existing frames
     * plus the next empty slot.
     */
    fun visibleSlots(
        frameCount: Int,
        minimumWhenExpanded: Int,
        capacity: Int,
        showAllRings: Boolean,
    ): Int {
        val safeCapacity = capacity.coerceAtLeast(1)
        val withAdd = (frameCount.coerceAtLeast(0) + 1).coerceAtMost(safeCapacity)
        return if (showAllRings) {
            maxOf(withAdd, minimumWhenExpanded.coerceAtLeast(1)).coerceAtMost(safeCapacity)
        } else {
            withAdd
        }
    }

    fun holdIndicatorVisible(hold: Int): Boolean = hold > Scene.MIN_HOLD

    fun offlineReport(
        projectName: String,
        widthPx: Int,
        heightPx: Int,
        fps: Int,
        frameIndex: Int,
        frameCount: Int,
        hold: Int,
        layerName: String,
        layerCount: Int,
        brushName: String,
        brushSizePx: Int,
    ): String = buildString {
        appendLine("InkFrame Studio")
        appendLine("The Glass Horizon")
        appendLine("Project: $projectName")
        appendLine("Canvas: ${widthPx}x${heightPx} @ ${fps}fps")
        appendLine("Frame: ${frameIndex + 1} / $frameCount  hold $hold")
        appendLine("Layer: $layerName ($layerCount)")
        append("Brush: $brushName ${brushSizePx}px")
    }
}

/**
 * Applies one timeline mutation and then asks the GL surface to redraw exactly once.
 *
 * [GLSurfaceView] in `RENDERMODE_WHEN_DIRTY` does not repaint when Compose state
 * changes on its own. Frame seek and frame insert must both go through this gate.
 */
class RenderedFrameNavigation(
    private val selectFrame: (Int) -> Unit,
    private val insertFrame: () -> Unit,
    private val requestRender: () -> Unit,
) {
    fun select(frame: Int) {
        selectFrame(frame)
        requestRender()
    }

    fun insert() {
        insertFrame()
        requestRender()
    }
}
