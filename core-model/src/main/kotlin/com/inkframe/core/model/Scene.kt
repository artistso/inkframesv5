package com.inkframe.core.model

import java.util.UUID

/**
 * A scene owns a timeline (measured in authored frames) and an ordered stack of layers.
 * Layer index 0 is the BOTTOM of the stack; the last entry is composited on top.
 *
 * [holds] stores the exposure count for each authored frame. A hold of 1 displays the
 * frame for one project tick; a hold of 2 displays it on twos, and so on up to 8. This
 * is intentionally separate from sparse layer cels: a layer may still carry its previous
 * cel into an authored frame that has no explicit cel, while the scene-level hold controls
 * how long that complete frame composition remains on screen.
 */
data class Scene(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val frameCount: Int,
    val layers: List<Layer> = emptyList(),
    val playbackRange: IntRange = 0 until frameCount,
    val loop: Boolean = true,
    val holds: List<Int> = List(frameCount) { 1 },
) {
    init {
        require(frameCount >= 1) { "A scene needs at least one frame" }
        require(holds.size == frameCount) {
            "holds size ${holds.size} must match frameCount $frameCount"
        }
        require(holds.all { it in MIN_HOLD..MAX_HOLD }) {
            "frame holds must be in $MIN_HOLD..$MAX_HOLD"
        }
    }

    fun layerById(id: String): Layer? = layers.firstOrNull { it.id == id }

    /** Returns the validated exposure count for [frame]. */
    fun holdAt(frame: Int): Int = holds[frame.coerceIn(0, frameCount - 1)]

    companion object {
        const val MIN_HOLD = 1
        const val MAX_HOLD = 8
    }
}

/**
 * Blend modes supported by the compositor. The ordinal is passed straight to the GL
 * compositor shader (`uBlend` in `composite.frag`), the CPU mirror in [BlendMath], and
 * the native Vulkan compute shader — all three dispatch on these exact ordinals, so
 * entries must only ever be APPENDED, never reordered or renamed (the ordinal is also
 * the persisted order is NOT relied on: archives store [name], see ProjectCodec).
 *
 * The first eight entries keep their historic ordinals and labels. [ADD] is the W3C
 * "linear-dodge" equation; it is labelled "Linear Dodge" but keeps the `ADD` name so
 * existing archives keep decoding. The appended entries complete the 19-mode studio
 * set (Normal through Luminosity) with the standard W3C compositing equations.
 */
enum class BlendMode(val displayName: String) {
    NORMAL("Normal"),
    MULTIPLY("Multiply"),
    SCREEN("Screen"),
    OVERLAY("Overlay"),
    ADD("Linear Dodge"),
    DARKEN("Darken"),
    LIGHTEN("Lighten"),
    DIFFERENCE("Difference"),
    COLOR_BURN("Color Burn"),
    LINEAR_BURN("Linear Burn"),
    COLOR_DODGE("Color Dodge"),
    SOFT_LIGHT("Soft Light"),
    HARD_LIGHT("Hard Light"),
    VIVID_LIGHT("Vivid Light"),
    EXCLUSION("Exclusion"),
    HUE("Hue"),
    SATURATION("Saturation"),
    COLOR("Color"),
    LUMINOSITY("Luminosity");

    companion object {
        fun fromOrdinalSafe(v: Int): BlendMode = entries.getOrElse(v) { NORMAL }
    }
}

data class Layer(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val opacity: Float = 1.0f,
    val visible: Boolean = true,
    val locked: Boolean = false,
    val blendMode: BlendMode = BlendMode.NORMAL,
    /**
     * When true, a frame without its own cel keeps showing the latest earlier cel.
     * Frame-local imports set this false so a blank frame does not reveal another
     * frame's artwork.
     */
    val holdPrevious: Boolean = true,
    /**
     * Sparse map of timeline frame index -> Cel (a drawn image held by the engine).
     * Frames without an entry "hold" the most recent earlier cel when [holdPrevious]
     * is true. An empty map means the layer is blank across the whole timeline.
     */
    val cels: Map<Int, Cel> = emptyMap(),
    /**
     * Reference (ink) layer: its pixels define flood-fill boundaries and colour-range
     * picks for layers below it, so clean line art on this layer guides flat colour
     * on separate paint layers without the fill leaking through anti-aliased gaps
     * (see `FloodFill` reference targeting + gap closing, and `PaintEngine.floodFill`'s
     * `referenceSurfaceId`). Purely a boundary source; it still composites normally.
     */
    val isReference: Boolean = false,
    /**
     * Alpha lock: stroke/fill edits are confined to pixels that already have alpha,
     * so painting can never grow the layer's silhouette. Enforced at stroke-commit
     * and flood-fill time by `PaintEngine` (destination-alpha factor), and honoured
     * by adjustments through the same per-pixel constraint.
     */
    val alphaLock: Boolean = false,
    /**
     * Clipping mask: this layer composites only where the clipping-group base
     * layer below it has alpha (the standard "clip to below" shading-layer setup).
     * Enforced in the GL compositor (`uClip` alpha modulation in composite.frag)
     * and exported to PSD as the clipping byte.
     */
    val clippingMask: Boolean = false,
) {
    init {
        require(opacity in 0f..1f) { "opacity must be 0..1" }
    }

    /** Resolves which cel is exposed at [frame], honouring sparse cel holds. */
    fun celAt(frame: Int): Cel? {
        cels[frame]?.let { return it }
        if (!holdPrevious) return null
        var best: Cel? = null
        var bestKey = Int.MIN_VALUE
        for ((k, v) in cels) {
            if (k <= frame && k > bestKey) {
                bestKey = k; best = v
            }
        }
        return best
    }
}

/**
 * A Cel references a bitmap surface owned by the rendering engine (by id) plus the
 * transform applied when compositing it. Pixels live on the GPU; the model only holds
 * the lightweight handle so document state stays cheap to copy for undo.
 */
data class Cel(
    val id: String = UUID.randomUUID().toString(),
    val surfaceId: Long,
    val transform: CelTransform = CelTransform(),
)

data class CelTransform(
    val tx: Float = 0f,
    val ty: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val rotationDeg: Float = 0f,
)
