package com.inkframe.core.model

/** Commands whose effect on the active cel, layer or scene needs an explicit safety decision. */
enum class ArtworkEdit {
    CLEAR_CEL, CUT_CEL, DELETE_FRAME, DELETE_LAYER, DUPLICATE_CEL, PASTE_CEL,
}

sealed interface ArtworkEditDecision {
    object Ready : ArtworkEditDecision
    data class Blocked(val reason: String) : ArtworkEditDecision
    data class Confirm(val description: String, val actionLabel: String) : ArtworkEditDecision
}

/**
 * Pure command preflight. Locks protect pixel/cel edits, and a whole-frame deletion cannot
 * discard an authored cel from a locked layer. Copy, visibility, layer ordering and ordinary
 * scene timing remain available separately from destructive edits.
 */
object ArtworkEditPolicy {
    fun decide(
        kind: ArtworkEdit,
        scene: Scene,
        layerId: String,
        frame: Int,
        canPaste: Boolean,
    ): ArtworkEditDecision {
        if (frame !in 0 until scene.frameCount) return ArtworkEditDecision.Blocked("Select a valid frame.")
        val layer = scene.layerById(layerId)
            ?: return ArtworkEditDecision.Blocked("Select a valid layer.")
        val cel = layer.cels[frame]
        if (kind == ArtworkEdit.DELETE_LAYER) {
            if (scene.layers.size <= 1) return ArtworkEditDecision.Blocked("Keep at least one layer.")
            if (layer.locked) return ArtworkEditDecision.Blocked("Unlock the layer before deleting it.")
            return ArtworkEditDecision.Confirm(
                "Delete ${layer.name} and all of its ${layer.cels.size} authored cels?",
                "DELETE LAYER",
            )
        }
        if (kind == ArtworkEdit.DELETE_FRAME) {
            if (scene.frameCount <= 1) return ArtworkEditDecision.Blocked("Keep at least one frame.")
            val protected = scene.layers.firstOrNull { it.locked && it.cels.containsKey(frame) }
            if (protected != null) return ArtworkEditDecision.Blocked("Unlock ${protected.name} before deleting this frame.")
            val count = scene.layers.count { it.cels.containsKey(frame) }
            return ArtworkEditDecision.Confirm(
                "Delete frame ${frame + 1} across every layer, including $count authored cels and its hold?",
                "DELETE FRAME",
            )
        }
        if (layer.locked) return ArtworkEditDecision.Blocked("Unlock ${layer.name} to edit it.")
        if (!layer.visible) return ArtworkEditDecision.Blocked("Show ${layer.name} to edit it.")
        return when (kind) {
            ArtworkEdit.CUT_CEL -> if (cel == null) {
                ArtworkEditDecision.Blocked("Only an authored cel can be cut.")
            } else {
                ArtworkEditDecision.Confirm(
                    "Cut the drawing from ${layer.name}, frame ${frame + 1}? An earlier held drawing may appear.",
                    "CUT CEL",
                )
            }
            ArtworkEdit.CLEAR_CEL -> if (cel == null) {
                ArtworkEditDecision.Blocked("There is no authored cel on this frame.")
            } else {
                ArtworkEditDecision.Confirm(
                    "Remove the cel on ${layer.name}, frame ${frame + 1}? An earlier held drawing may become visible.",
                    "CLEAR CEL",
                )
            }
            ArtworkEdit.DUPLICATE_CEL -> when {
                layer.celAt(frame) == null -> ArtworkEditDecision.Blocked("There is no drawing to duplicate.")
                layer.cels.containsKey(frame + 1) -> ArtworkEditDecision.Confirm(
                    "Replace the authored cel on frame ${frame + 2} of ${layer.name}?",
                    "REPLACE CEL",
                )
                else -> ArtworkEditDecision.Ready
            }
            ArtworkEdit.PASTE_CEL -> when {
                !canPaste -> ArtworkEditDecision.Blocked("Copy a cel first.")
                cel != null -> ArtworkEditDecision.Confirm(
                    "Replace the authored cel on ${layer.name}, frame ${frame + 1}?",
                    "REPLACE CEL",
                )
                else -> ArtworkEditDecision.Ready
            }
            ArtworkEdit.DELETE_FRAME, ArtworkEdit.DELETE_LAYER -> error("Handled above")
        }
    }
}
