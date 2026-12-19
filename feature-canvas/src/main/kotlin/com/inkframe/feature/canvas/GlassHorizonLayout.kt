package com.inkframe.feature.canvas

import kotlin.math.max
import kotlin.math.min

/**
 * Deterministic Glass Horizon workspace geometry in density-independent pixels.
 *
 * Compose converts these values at the call site. JVM tests use the same numbers
 * for the 14.6-inch Tab S12 Ultra landscape canvas and smaller tablet sizes.
 */
internal object GlassHorizonLayout {
    const val TITLE_TOP_DP = 14f
    const val TITLE_BLOCK_DP = 52f
    const val PILL_HEIGHT_DP = 48f
    const val PILL_GAP_DP = 8f
    const val HUD_HEIGHT_DP = 28f
    const val NODE_SIZE_DP = 58f
    const val NODE_LABEL_DP = 16f
    const val NODE_HIT_DP = 58f
    const val FRAME_PADDING_DP = 14f
    const val FRAME_RADIUS_DP = 30f
    const val PAPER_RADIUS_DP = 16f
    const val RAIL_HEIGHT_DP = 56f
    const val EDGE_DP = 16f
    const val CANVAS_GAP_DP = 12f
    const val MIN_TOUCH_DP = 48f
    const val TAB_S12_ULTRA_LANDSCAPE_WIDTH_DP = 1480f
    const val TAB_S12_ULTRA_LANDSCAPE_HEIGHT_DP = 924f

    data class Rect(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    ) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
        val centerX: Float get() = (left + right) * 0.5f
        val centerY: Float get() = (top + bottom) * 0.5f

        fun overlaps(other: Rect, gap: Float = 0f): Boolean =
            left < other.right + gap &&
                right + gap > other.left &&
                top < other.bottom + gap &&
                bottom + gap > other.top

        fun contains(other: Rect): Boolean =
            other.left >= left && other.top >= top && other.right <= right && other.bottom <= bottom
    }

    data class NodeAnchor(
        val name: String,
        val x: Float,
        val y: Float,
        val region: RadialDockRegion,
    ) {
        val rect: Rect
            get() = Rect(x, y, x + NODE_SIZE_DP, y + NODE_SIZE_DP + NODE_LABEL_DP)
    }

    data class Result(
        val widthDp: Float,
        val heightDp: Float,
        val titleTop: Float,
        val clusterTop: Float,
        val clusterHeight: Float,
        val hudTop: Float,
        val canvas: Rect,
        val frame: Rect,
        val rail: Rect?,
        val nodes: List<NodeAnchor>,
        val compactCluster: Boolean,
    ) {
        val stageClearOfChrome: Boolean
            get() {
                val railClear = rail == null || frame.bottom + CANVAS_GAP_DP <= rail.top + 0.01f
                val hudClear = frame.top + 0.01f >= hudTop + HUD_HEIGHT_DP
                val nodesClear = nodes.none { it.rect.overlaps(frame, CANVAS_GAP_DP * 0.25f) }
                return railClear && hudClear && nodesClear
            }
    }

    fun compute(
        widthDp: Float,
        heightDp: Float,
        documentAspect: Float,
        zenMode: Boolean = false,
        timingOpen: Boolean = false,
        scrubVisible: Boolean = true,
    ): Result {
        require(widthDp > 0f && heightDp > 0f)
        val aspect = documentAspect.coerceAtLeast(0.2f)
        val compactCluster = widthDp < 980f
        val clusterRows = when {
            zenMode -> 0
            timingOpen && compactCluster -> 3
            timingOpen || compactCluster -> 2
            else -> 1
        }
        val clusterHeight = if (clusterRows == 0) {
            0f
        } else {
            clusterRows * PILL_HEIGHT_DP + (clusterRows - 1) * PILL_GAP_DP
        }
        val titleTop = if (zenMode) 0f else TITLE_TOP_DP
        val clusterTop = if (zenMode) 0f else titleTop + TITLE_BLOCK_DP
        val hudTop = if (zenMode) EDGE_DP else clusterTop + clusterHeight + 8f
        val chromeBottom = if (zenMode) EDGE_DP else hudTop + HUD_HEIGHT_DP + 8f

        val railVisible = scrubVisible && !zenMode
        val bottomNodeBand = if (zenMode) EDGE_DP else NODE_SIZE_DP + NODE_LABEL_DP + 10f
        val railBand = if (railVisible) RAIL_HEIGHT_DP + 10f else 0f
        val reservedBottom = bottomNodeBand + railBand + EDGE_DP
        val sideGutter = if (zenMode) EDGE_DP else EDGE_DP + NODE_SIZE_DP + 18f

        val maxCanvasWidth = min(widthDp * if (zenMode) 0.88f else 0.62f, widthDp - sideGutter * 2f)
        val availableFrameHeight = (heightDp - chromeBottom - reservedBottom).coerceAtLeast(120f)
        val maxCanvasHeight = min(
            heightDp * if (zenMode) 0.86f else 0.62f,
            (availableFrameHeight - FRAME_PADDING_DP * 2f).coerceAtLeast(112f),
        )
        var canvasWidth = min(maxCanvasWidth, maxCanvasHeight * aspect).coerceAtLeast(140f)
        var canvasHeight = canvasWidth / aspect
        if (canvasHeight > maxCanvasHeight) {
            canvasHeight = maxCanvasHeight
            canvasWidth = canvasHeight * aspect
        }
        if (canvasWidth > maxCanvasWidth) {
            canvasWidth = maxCanvasWidth
            canvasHeight = canvasWidth / aspect
        }

        val frameWidth = canvasWidth + FRAME_PADDING_DP * 2f
        val frameHeight = canvasHeight + FRAME_PADDING_DP * 2f
        val frameLeft = (widthDp - frameWidth) * 0.5f
        val availableTop = chromeBottom
        val availableBottom = heightDp - reservedBottom
        val centeredTop = availableTop + ((availableBottom - availableTop) - frameHeight) * 0.5f
        val frameTop = max(centeredTop, availableTop)
        val frame = Rect(frameLeft, frameTop, frameLeft + frameWidth, frameTop + frameHeight)
        val canvas = Rect(
            frame.left + FRAME_PADDING_DP,
            frame.top + FRAME_PADDING_DP,
            frame.right - FRAME_PADDING_DP,
            frame.bottom - FRAME_PADDING_DP,
        )

        val rail = if (railVisible) {
            val railWidth = min(widthDp * 0.72f, 760f).coerceAtLeast(320f).coerceAtMost(widthDp - EDGE_DP * 2f)
            val railLeft = (widthDp - railWidth) * 0.5f
            val railTop = heightDp - EDGE_DP - RAIL_HEIGHT_DP
            Rect(railLeft, railTop, railLeft + railWidth, railTop + RAIL_HEIGHT_DP)
        } else {
            null
        }

        val nodes = if (zenMode) {
            emptyList()
        } else {
            placeNodes(widthDp, heightDp, frame, rail)
        }

        return Result(
            widthDp = widthDp,
            heightDp = heightDp,
            titleTop = titleTop,
            clusterTop = clusterTop,
            clusterHeight = clusterHeight,
            hudTop = hudTop,
            canvas = canvas,
            frame = frame,
            rail = rail,
            nodes = nodes,
            compactCluster = compactCluster,
        )
    }

    fun nodesOverlap(nodes: List<NodeAnchor>, gap: Float = 6f): Boolean {
        for (i in nodes.indices) {
            for (j in i + 1 until nodes.size) {
                if (nodes[i].rect.overlaps(nodes[j].rect, gap)) return true
            }
        }
        return false
    }

    private fun placeNodes(
        widthDp: Float,
        heightDp: Float,
        frame: Rect,
        rail: Rect?,
    ): List<NodeAnchor> {
        val leftX = EDGE_DP
        val rightX = widthDp - EDGE_DP - NODE_SIZE_DP
        val bottomY = if (rail != null) {
            rail.top - NODE_SIZE_DP - NODE_LABEL_DP - 8f
        } else {
            heightDp - EDGE_DP - NODE_SIZE_DP - NODE_LABEL_DP
        }
        val minStep = NODE_SIZE_DP + NODE_LABEL_DP + 6f
        var leftTop = max(frame.top + 8f, TITLE_TOP_DP + TITLE_BLOCK_DP)
        val leftBottom = bottomY - NODE_SIZE_DP - NODE_LABEL_DP - 10f
        var leftSpan = (leftBottom - leftTop).coerceAtLeast(NODE_SIZE_DP)
        if (leftSpan < minStep) {
            leftTop = (leftBottom - minStep).coerceAtLeast(EDGE_DP)
            leftSpan = (leftBottom - leftTop).coerceAtLeast(minStep)
        }
        val leftStep = leftSpan

        var rightTop = leftTop
        var rightStep = max(leftSpan / 2f, minStep)
        if (rightTop + rightStep * 2f > leftBottom) {
            rightTop = (leftBottom - rightStep * 2f).coerceAtLeast(EDGE_DP)
        }
        val bottomNames = listOf("STUDIO", "GALLERY", "FRAMES", "LAYERS", "SELECT", "REPORT")
        val bottomCount = bottomNames.size
        val usable = (widthDp - EDGE_DP * 2f - NODE_SIZE_DP).coerceAtLeast(NODE_SIZE_DP)
        val bottomStep = usable / (bottomCount - 1).coerceAtLeast(1)

        return buildList {
            add(NodeAnchor("TOOLS", leftX, leftTop, RadialDockRegion.LEFT))
            add(NodeAnchor("LINE", leftX, leftTop + leftStep, RadialDockRegion.LEFT))
            add(NodeAnchor("COLOR", rightX, rightTop, RadialDockRegion.RIGHT))
            add(NodeAnchor("FX", rightX, rightTop + rightStep, RadialDockRegion.RIGHT))
            add(NodeAnchor("THEMES", rightX, rightTop + rightStep * 2f, RadialDockRegion.RIGHT))
            bottomNames.forEachIndexed { index, name ->
                add(
                    NodeAnchor(
                        name = name,
                        x = EDGE_DP + bottomStep * index,
                        y = bottomY,
                        region = RadialDockRegion.BOTTOM,
                    ),
                )
            }
        }
    }
}
