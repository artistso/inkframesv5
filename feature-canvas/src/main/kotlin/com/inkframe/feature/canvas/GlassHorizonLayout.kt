package com.inkframe.feature.canvas

import kotlin.math.max
import kotlin.math.min

/**
 * Landscape studio geometry for Glass Horizon.
 *
 * Sizes are density-independent pixels. The 14.6-inch landscape reference used by
 * the layout tests is 1480 × 924 dp; smaller landscape tablets keep the same
 * reserved chrome so nodes, the command cluster, and the scrub rail stay off the
 * OpenGL stage.
 */
internal data class GlassStageFit(
    val canvasWidthDp: Float,
    val canvasHeightDp: Float,
    val frameWidthDp: Float,
    val frameHeightDp: Float,
    val frameLeftDp: Float,
    val frameTopDp: Float,
    val scrubTopDp: Float,
    val scrubWidthDp: Float,
    val nodeLeftDp: Float,
    val nodeRightDp: Float,
    val nodeTopDp: Float,
    val nodeBottomDp: Float,
)

internal data class GlassRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    fun overlaps(other: GlassRect): Boolean =
        left < other.right && right > other.left && top < other.bottom && bottom > other.top
}

internal object GlassHorizonLayout {
    const val FRAME_PADDING_DP = 14f
    const val NODE_SIZE_DP = 58f
    const val CHILD_SIZE_DP = 48f
    const val MIN_TOUCH_DP = 48f
    const val PILL_HEIGHT_DP = 48f
    const val SCRUB_HEIGHT_DP = 56f
    const val SIDE_INSET_DP = 18f

    fun topChromeDp(zen: Boolean, timingOpen: Boolean): Float = when {
        zen -> 16f
        timingOpen -> 196f
        else -> 136f
    }

    fun bottomReserveDp(zen: Boolean, scrubVisible: Boolean): Float =
        if (zen || !scrubVisible) 16f else SCRUB_HEIGHT_DP + 20f

    fun sideGutterDp(maxWidthDp: Float, zen: Boolean): Float {
        if (zen) return 16f
        return min(96f, max(76f, maxWidthDp * 0.08f))
    }

    fun fitStage(
        maxWidthDp: Float,
        maxHeightDp: Float,
        aspect: Float,
        zen: Boolean,
        timingOpen: Boolean,
        scrubVisible: Boolean,
        widthDeltaDp: Float = 0f,
        heightDeltaDp: Float = 0f,
    ): GlassStageFit {
        val safeAspect = aspect.coerceAtLeast(0.2f)
        val top = topChromeDp(zen, timingOpen)
        val bottom = bottomReserveDp(zen, scrubVisible)
        val side = sideGutterDp(maxWidthDp, zen)
        val availW = (maxWidthDp - side * 2f).coerceAtLeast(200f)
        val availH = (maxHeightDp - top - bottom).coerceAtLeast(150f)
        val capW = min(availW, maxWidthDp * if (zen) 0.88f else 0.64f)
        val capH = min(availH, maxHeightDp * if (zen) 0.86f else 0.64f)
        val baseW = min(capW, capH * safeAspect)
        val baseH = baseW / safeAspect
        val maxCanvasW = (availW - FRAME_PADDING_DP * 2f).coerceAtLeast(200f)
        val maxCanvasH = (availH - FRAME_PADDING_DP * 2f).coerceAtLeast(150f)
        var canvasW = (baseW + widthDeltaDp).coerceIn(200f, maxCanvasW)
        var canvasH = (baseH + heightDeltaDp).coerceIn(150f, maxCanvasH)
        if (widthDeltaDp == 0f && heightDeltaDp == 0f && canvasH > 0f) {
            val fittedAspect = canvasW / canvasH
            if (kotlin.math.abs(fittedAspect - safeAspect) > 0.02f) {
                canvasW = min(canvasW, canvasH * safeAspect)
                canvasH = canvasW / safeAspect
            }
        }
        val frameW = canvasW + FRAME_PADDING_DP * 2f
        val frameH = canvasH + FRAME_PADDING_DP * 2f
        val frameLeft = ((maxWidthDp - frameW) / 2f).coerceAtLeast(0f)
        val centeredTop = (maxHeightDp - frameH) / 2f + if (zen) 0f else 8f
        val maxTop = (maxHeightDp - bottom - frameH).coerceAtLeast(8f)
        val frameTop = max(centeredTop, top).coerceAtMost(maxTop).coerceAtLeast(8f)
        val scrubWidth = min(maxWidthDp - 32f, max(320f, maxWidthDp * 0.62f))
        val scrubTop = (maxHeightDp - SCRUB_HEIGHT_DP - 12f).coerceAtLeast(top)
        val nodeTop = top
        val nodeBottom = (maxHeightDp - bottom - NODE_SIZE_DP - 18f).coerceAtLeast(nodeTop)
        return GlassStageFit(
            canvasWidthDp = canvasW,
            canvasHeightDp = canvasH,
            frameWidthDp = frameW,
            frameHeightDp = frameH,
            frameLeftDp = frameLeft,
            frameTopDp = frameTop,
            scrubTopDp = scrubTop,
            scrubWidthDp = scrubWidth,
            nodeLeftDp = SIDE_INSET_DP,
            nodeRightDp = (maxWidthDp - SIDE_INSET_DP - NODE_SIZE_DP).coerceAtLeast(SIDE_INSET_DP),
            nodeTopDp = nodeTop,
            nodeBottomDp = nodeBottom,
        )
    }

    fun nodeYs(count: Int, topDp: Float, bottomDp: Float): FloatArray {
        if (count <= 0) return FloatArray(0)
        if (count == 1) return floatArrayOf(topDp)
        val span = (bottomDp - topDp).coerceAtLeast(0f)
        val step = span / (count - 1)
        return FloatArray(count) { index -> topDp + step * index }
    }

    fun stageRect(fit: GlassStageFit): GlassRect = GlassRect(
        left = fit.frameLeftDp,
        top = fit.frameTopDp,
        right = fit.frameLeftDp + fit.frameWidthDp,
        bottom = fit.frameTopDp + fit.frameHeightDp,
    )

    fun nodeRect(xDp: Float, yDp: Float): GlassRect = GlassRect(
        left = xDp,
        top = yDp,
        right = xDp + NODE_SIZE_DP,
        bottom = yDp + NODE_SIZE_DP + 16f,
    )

    fun scrubRect(fit: GlassStageFit, maxWidthDp: Float): GlassRect {
        val left = (maxWidthDp - fit.scrubWidthDp) / 2f
        return GlassRect(
            left = left,
            top = fit.scrubTopDp,
            right = left + fit.scrubWidthDp,
            bottom = fit.scrubTopDp + SCRUB_HEIGHT_DP,
        )
    }
}
