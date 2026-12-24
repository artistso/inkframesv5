package com.inkframe.core.model

/**
 * Paints one frame from that frame's own layer stack.
 *
 * Live view, onion skin, and export all call [liveFrame] or [exportFrame]. A layer
 * contributes only its own cel for that frame (or the exposure-sheet hold when the
 * layer asks for it). Invisible layers and zero opacity are omitted. Blend modes the
 * GL compositor does not implement fail closed.
 */
object FrameLocalCompositor {
    class UnsupportedBlendException(message: String) : IllegalArgumentException(message)

    data class LayerSource(
        val visible: Boolean,
        val opacity: Float,
        val blendMode: BlendMode,
        val holdPrevious: Boolean,
        val surfaces: Map<Int, Long>,
    )

    data class Cel(
        val surfaceId: Long,
        val opacity: Float,
        val blendMode: BlendMode,
        val tint: RgbaColor = RgbaColor.BLACK,
        val tintStrength: Float = 0f,
    )

    fun sourcesOf(scene: Scene): List<LayerSource> = scene.layers.map { layer ->
        LayerSource(
            visible = layer.visible,
            opacity = layer.opacity,
            blendMode = layer.blendMode,
            holdPrevious = layer.holdPrevious,
            surfaces = layer.cels.mapValues { (_, cel) -> cel.surfaceId },
        )
    }

    fun exportFrame(layers: List<LayerSource>, frame: Int): List<Cel> = stackAt(layers, frame)

    fun liveFrame(
        layers: List<LayerSource>,
        frameCount: Int,
        currentFrame: Int,
        onion: OnionSkinSettings,
    ): List<Cel> {
        val result = ArrayList<Cel>()
        for (ghost in OnionSkinPlanner.ghostFrames(currentFrame, frameCount, onion)) {
            for (cel in stackAt(layers, ghost.frame)) {
                result += cel.copy(
                    opacity = (cel.opacity * ghost.opacity).coerceIn(0f, 1f),
                    tint = ghost.tint,
                    tintStrength = ghost.tintStrength.coerceIn(0f, 1f),
                )
            }
        }
        result += stackAt(layers, currentFrame)
        return result
    }

    fun stackAt(layers: List<LayerSource>, frame: Int): List<Cel> {
        val stack = ArrayList<Cel>()
        for (layer in layers) {
            if (!layer.visible) continue
            if (layer.opacity.isNaN() || layer.opacity < 0f || layer.opacity > 1f) {
                throw IllegalArgumentException("Layer opacity must be 0..1")
            }
            if (layer.opacity == 0f) continue
            requireSupported(layer.blendMode)
            val surface = surfaceAt(layer, frame) ?: continue
            stack += Cel(
                surfaceId = surface,
                opacity = layer.opacity,
                blendMode = layer.blendMode,
            )
        }
        return stack
    }

    fun requireSupported(mode: BlendMode) {
        if (mode.ordinal !in SUPPORTED_ORDINALS) {
            throw UnsupportedBlendException("Blend ${mode.name} is not supported by the compositor")
        }
    }

    fun requireSupportedKey(key: String): BlendMode {
        val native = WEB_TO_NATIVE[key]
            ?: throw UnsupportedBlendException("Blend $key has no native compositor equivalent")
        requireSupported(native)
        return native
    }

    private fun surfaceAt(layer: LayerSource, frame: Int): Long? {
        layer.surfaces[frame]?.let { return it }
        if (!layer.holdPrevious) return null
        var bestKey = Int.MIN_VALUE
        var best: Long? = null
        for ((key, surface) in layer.surfaces) {
            if (key <= frame && key > bestKey) {
                bestKey = key
                best = surface
            }
        }
        return best
    }

    private val SUPPORTED_ORDINALS = BlendMode.entries.map { it.ordinal }.toSet()

    private val WEB_TO_NATIVE = mapOf(
        "source-over" to BlendMode.NORMAL,
        "multiply" to BlendMode.MULTIPLY,
        "screen" to BlendMode.SCREEN,
        "overlay" to BlendMode.OVERLAY,
        "darken" to BlendMode.DARKEN,
        "lighten" to BlendMode.LIGHTEN,
        "difference" to BlendMode.DIFFERENCE,
        "color-dodge" to BlendMode.COLOR_DODGE,
        "color-burn" to BlendMode.COLOR_BURN,
        "hard-light" to BlendMode.HARD_LIGHT,
        "soft-light" to BlendMode.SOFT_LIGHT,
        "linear-burn" to BlendMode.LINEAR_BURN,
        "linear-dodge" to BlendMode.ADD,
        "vivid-light" to BlendMode.VIVID_LIGHT,
        "exclusion" to BlendMode.EXCLUSION,
        "hue" to BlendMode.HUE,
        "saturation" to BlendMode.SATURATION,
        "color" to BlendMode.COLOR,
        "luminosity" to BlendMode.LUMINOSITY,
    )
}
