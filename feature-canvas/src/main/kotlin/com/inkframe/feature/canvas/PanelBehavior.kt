package com.inkframe.feature.canvas

import kotlin.math.abs

/**
 * Configurable action bound to the stylus side button (Prefs > Pen buttons).
 */
enum class PenButtonAction(val label: String) {
    POPUP_PALETTE("Pop-up palette"),
    EYEDROPPER("Eyedropper"),
    UNDO("Undo"),
    NONE("None"),
}

/**
 * Persistent preferences governing floating, snapping, folding, and docking behavior
 * for studio panels and toolbars.
 */
data class PanelBehaviorPrefs(
    val movablePanels: Boolean = true,
    val layersCanFloat: Boolean = true,
    val brushLibraryCanFloat: Boolean = true,
    val snapToEdgesAndPanels: Boolean = true,
    val snapDistancePt: Float = 16f,
    val panelsFoldToTab: Boolean = true,
    val dockedPanelsMakeRoom: Boolean = false,
    val allPanelsFloat: Boolean = false,
    val penButtonAction: PenButtonAction = PenButtonAction.POPUP_PALETTE,
)

/** Axis-aligned rectangle in workspace pixels for panel edge/sibling snapping. */
data class PanelRect(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
}

/**
 * Pure edge- and sibling-snapping math for floating panels. Snaps within [snapDistancePx]
 * while keeping the panel clamped inside `[marginPx, workspace - size - marginPx]`.
 */
object PanelSnapper {
    fun snap(
        candidateX: Float,
        candidateY: Float,
        panelWidth: Float,
        panelHeight: Float,
        workspaceWidth: Float,
        workspaceHeight: Float,
        snapDistancePx: Float,
        marginPx: Float = 12f,
        siblings: List<PanelRect> = emptyList(),
    ): Pair<Float, Float> {
        val minX = marginPx
        val maxX = (workspaceWidth - panelWidth - marginPx).coerceAtLeast(minX)
        val minY = marginPx
        val maxY = (workspaceHeight - panelHeight - marginPx).coerceAtLeast(minY)

        var x = candidateX.coerceIn(minX, maxX)
        var y = candidateY.coerceIn(minY, maxY)
        val tol = snapDistancePx.coerceAtLeast(0f)
        if (tol == 0f) return x to y

        // 1. Snap to workspace edges
        if (abs(x - minX) <= tol) x = minX
        else if (abs(x - maxX) <= tol) x = maxX

        if (abs(y - minY) <= tol) y = minY
        else if (abs(y - maxY) <= tol) y = maxY

        // 2. Snap to sibling panel edges when adjacent or aligned
        var bestDx = tol + 1f
        var snappedX = x
        var bestDy = tol + 1f
        var snappedY = y
        for (sib in siblings) {
            val xCandidates = floatArrayOf(
                sib.left,                 // align left edges
                sib.right - panelWidth,   // align right edges
                sib.right + marginPx,     // place immediately right of sibling
                sib.left - panelWidth - marginPx, // place immediately left of sibling
            )
            for (targetX in xCandidates) {
                val d = abs(x - targetX)
                if (d <= tol && d < bestDx && targetX in minX..maxX) {
                    bestDx = d
                    snappedX = targetX
                }
            }
            val yCandidates = floatArrayOf(
                sib.top,                   // align top edges
                sib.bottom - panelHeight,  // align bottom edges
                sib.bottom + marginPx,     // place immediately below sibling
                sib.top - panelHeight - marginPx, // place immediately above sibling
            )
            for (targetY in yCandidates) {
                val d = abs(y - targetY)
                if (d <= tol && d < bestDy && targetY in minY..maxY) {
                    bestDy = d
                    snappedY = targetY
                }
            }
        }
        return snappedX to snappedY
    }
}
