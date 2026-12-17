package com.inkframe.feature.canvas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.inkframe.core.common.ViewportTransform

internal data class StageSize(val width: Float, val height: Float)

internal data class StageLimits(val min: StageSize, val max: StageSize) {
    fun clamp(size: StageSize) = StageSize(
        size.width.coerceIn(min.width, max.width), size.height.coerceIn(min.height, max.height),
    )
}

internal enum class StageGrip(val horizontal: Int, val vertical: Int) {
    NW(-1, -1), NE(1, -1), SW(-1, 1), SE(1, 1),
    N(0, -1), S(0, 1), W(-1, 0), E(1, 0),
}

/** All arguments are in dp, in a fixed root coordinate system. No accumulated event deltas. */
internal class StageResize(
    private val start: StageSize, private val limits: StageLimits, private val circular: Boolean = false,
) {
    var active by mutableStateOf<StageGrip?>(null)
        private set
    var preview by mutableStateOf(start)
        private set
    private var zoom = 1f
    private var x0 = 0f
    private var y0 = 0f

    fun begin(grip: StageGrip, x: Float, y: Float, displayZoom: Float = 1f): Boolean {
        if (active != null) return false
        zoom = displayZoom
        x0 = x
        y0 = y
        active = grip
        return true
    }

    fun update(x: Float, y: Float) {
        val grip = active ?: return
        val (w, h) = start
        val dw = (x - x0) * grip.horizontal * 2f / zoom
        val dh = (y - y0) * grip.vertical * 2f / zoom
        preview = if (grip.horizontal == 0 || grip.vertical == 0) {
            if (circular) {
                val d = (minOf(w, h) + dw + dh).coerceIn(
                    maxOf(limits.min.width, limits.min.height), minOf(limits.max.width, limits.max.height))
                StageSize(d, d)
            } else limits.clamp(StageSize(w + dw, h + dh))
        } else {
            // Project onto the original diagonal, then clamp one shared scale. Switching
            // dominant axes per event made the same drag depend on input batching.
            val scale = 1f + (dw * w + dh * h) / (w * w + h * h)
            val bounded = scale.coerceIn(
                maxOf(limits.min.width / w, limits.min.height / h),
                minOf(limits.max.width / w, limits.max.height / h),
            )
            limits.clamp(StageSize(w * bounded, h * bounded))
        }
    }

    fun finish(x: Float, y: Float): StageSize? {
        if (active == null) return null
        update(x, y)
        val result = preview
        cancel()
        return result.takeUnless { it == start }
    }

    fun cancel() {
        active = null
        preview = start
    }
}

/** Keep the document point under the center fixed as the preview becomes a real surface. */
internal fun ViewportTransform.resizedPaper(oldW: Float, oldH: Float, w: Float, h: Float): ViewportTransform {
    val k = minOf(w / oldW, h / oldH)
    return preCompose(k, 0f, (w - oldW * k) / 2f, (h - oldH * k) / 2f)
}
