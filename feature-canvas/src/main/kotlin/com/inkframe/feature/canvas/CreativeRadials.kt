package com.inkframe.feature.canvas

import com.inkframe.core.model.BrushAdjustments
import com.inkframe.core.model.BrushLabPreset
import com.inkframe.core.model.BrushLabPresets

/** Keep IDs independent of displayed values, so pinned leaves survive page and brush changes. */
internal fun List<BetaAction>.radialLeaves(): List<BetaAction> = flatMap {
    if (it.children.isEmpty()) listOf(it) else it.children.radialLeaves()
}

internal fun radialPage(
    roots: List<BetaAction>, route: List<String>, navigate: (List<String>) -> Unit,
): List<BetaAction> {
    var level = roots
    for (id in route) {
        level = level.first { it.id == id }.children
    }
    return buildList {
        if (route.isNotEmpty()) add(BetaAction("_back", "BACK", "↶", navigation = true) { navigate(route.dropLast(1)) })
        level.forEach { action ->
            if (action.children.isEmpty()) add(action)
            else add(BetaAction(action.id, "${action.label} ›", action.glyph, selected = true, navigation = true) {
                navigate(route + action.id)
            })
        }
    }
}

internal fun branch(id: String, glyph: String, items: List<BetaAction>) =
    BetaAction(id, id.uppercase(), glyph, children = items)

internal fun brushBranch(state: StudioState) = branch("brush", "BR", listOf(
    BetaAction("lab", "LAB", "BL") { state.showBrushSettings = true },
    branch("feel", "FE", BrushLabPreset.entries.map { preset ->
        val tuning = BrushLabPresets.tuning(preset)
        BetaAction("feel_$preset", preset.name, preset.name.take(2),
            selected = state.brush.spacing == tuning.spacing && state.brush.smoothing == tuning.smoothing) {
            state.updateBrush { BrushLabPresets.apply(it, preset) }
            state.statusMessage = "Stroke · ${preset.displayName}"
        }
    }),
    branch("pen", "SP", listOf(
        BetaAction("pressure_size", "P SIZE", "SZ", state.brush.pressureToSize) {
            state.updateBrush { it.copy(pressureToSize = !it.pressureToSize) }
        },
        BetaAction("pressure_alpha", "P ALPHA", "OP", state.brush.pressureToOpacity) {
            state.updateBrush { it.copy(pressureToOpacity = !it.pressureToOpacity) }
        },
        BetaAction("buildup", "BUILD", "BU", state.brush.buildUp) {
            state.updateBrush { it.copy(buildUp = !it.buildUp) }
        },
    )),
    branch("flow", "FL", listOf(10, 25, 50, 75, 100).map { pct ->
        BetaAction("flow_$pct", "$pct%", "$pct", state.brush.flow == pct / 100f) {
            state.updateBrush { BrushAdjustments.withFlow(it, pct / 100f) }
        }
    }),
    BetaAction("reset_brush", "RESET", "RS") { state.updateBrush { BrushAdjustments.resetToDefault(it) } },
))

internal fun timingBranch(state: StudioState, openStudio: () -> Unit) = branch("timing", "TM", listOf(
    BetaAction("preview", "STUDIO", "▶") { state.stop(); openStudio() },
    branch("fps", "${state.project.canvas.fps}", listOf(6, 8, 12, 15, 24, 30).map { fps ->
        BetaAction("fps_$fps", "$fps FPS", "$fps", state.project.canvas.fps == fps) {
            state.stop()
            state.setFps(fps)
            state.statusMessage = "Playback · $fps fps"
        }
    }),
    branch("hold", "×${state.currentHold}", listOf(1, 2, 3, 4, 6, 8).map { hold ->
        BetaAction("hold_$hold", "HOLD $hold", "×$hold", state.currentHold == hold) {
            state.stop()
            state.setCurrentHold(hold)
        }
    }),
    branch("range", "IO", listOf(
        BetaAction("range_in", "SET IN", "[") { state.stop(); state.setInPointToCurrent() },
        BetaAction("range_out", "SET OUT", "]") { state.stop(); state.setOutPointToCurrent() },
        BetaAction("range_all", "FULL", "↔") { state.stop(); state.clearPlaybackRange() },
        BetaAction("loop", "LOOP", "∞", state.scene.loop) { state.toggleLoop() },
    )),
    branch("cycle", "↔", listOf(
        BetaAction("twos", "TWOS", "×2") { state.stop(); state.applyAllHolds(2) },
        BetaAction("ones", "ONES", "×1") { state.stop(); state.applyAllHolds(1) },
        BetaAction("reverse", "REVERSE", "↶") { state.stop(); state.reverseScene() },
        BetaAction("bounce", "BOUNCE", "↔") { state.stop(); state.pingPongScene() },
    )),
    BetaAction("trail", "TRAIL", "GT", state.ghostTrail.enabled) {
        state.updateGhostTrail { it.copy(enabled = !it.enabled) }
    },
))
