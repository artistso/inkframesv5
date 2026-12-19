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

    /**
     * Maps a pointer on the scrub rail onto the slot under that x position.
     *
     * The rail can show more slots than frames (the all-rings board keeps a blank tail).
     * Hits follow those displayed slots, including the gap between them. A slot below
     * [frameCount] selects that frame, the next slot inserts a frame, and the blank tail
     * does not seek.
     */
    fun scrubHit(
        xPx: Float,
        widthPx: Float,
        slotCount: Int,
        gapPx: Float,
        frameCount: Int,
    ): ScrubHit {
        if (slotCount <= 0 || widthPx <= 0f || frameCount <= 0) {
            return ScrubHit(ScrubTarget.NONE, 0)
        }
        val gap = gapPx.coerceAtLeast(0f)
        val gaps = gap * (slotCount - 1).coerceAtLeast(0)
        val slotWidth = ((widthPx - gaps) / slotCount).coerceAtLeast(1f)
        val stride = slotWidth + gap
        val x = xPx.coerceIn(0f, (widthPx - 0.001f).coerceAtLeast(0f))
        val slot = (x / stride).toInt().coerceIn(0, slotCount - 1)
        return when {
            slot < frameCount -> ScrubHit(ScrubTarget.FRAME, slot)
            slot == frameCount -> ScrubHit(ScrubTarget.INSERT, frameCount)
            else -> ScrubHit(ScrubTarget.NONE, slot)
        }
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

    /**
     * Compact always-on studio readout for the Glass Horizon chrome.
     * Kept free of Android types so JVM tests can lock the wording.
     */
    fun studioHud(
        brushName: String,
        layerName: String,
        opacity: Float,
        blendName: String,
        hold: Int,
        frameIndex: Int,
        frameCount: Int,
        circular: Boolean,
        statusMessage: String? = null,
    ): String {
        val shape = if (circular) "CIRCLE" else "RECT"
        val core = buildString {
            append("TOOL ")
            append(brushName.uppercase())
            append("  ·  LAYER ")
            append(layerName.uppercase())
            append("  ·  ")
            append(opacityLabel(opacity))
            append("  ·  ")
            append(blendName.uppercase())
            append("  ·  HOLD ")
            append(hold.coerceAtLeast(1))
            append("  ·  ")
            append(frameIndex + 1)
            append('/')
            append(frameCount.coerceAtLeast(1))
            append("  ·  ")
            append(shape)
        }
        val status = statusMessage?.trim().orEmpty()
        return if (status.isEmpty()) core else "$core  ·  $status"
    }
}

/**
 * Applies one timeline mutation and then asks the GL surface to redraw exactly once.
 *
 * [GLSurfaceView] in `RENDERMODE_WHEN_DIRTY` does not repaint when Compose state
 * changes on its own. Frame seek and frame insert must both go through this gate.
 */
enum class ScrubTarget {
    FRAME,
    INSERT,
    NONE,
}

data class ScrubHit(val target: ScrubTarget, val index: Int)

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
