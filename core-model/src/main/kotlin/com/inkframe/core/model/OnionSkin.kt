package com.inkframe.core.model

/**
 * Settings for multi-frame onion skinning: how many neighbouring drawings to ghost on
 * each side, how strongly they fade with distance, and the tint colours that distinguish
 * past from future frames (classic red = before, blue = after).
 */
data class OnionSkinSettings(
    val enabled: Boolean = true,
    val framesBefore: Int = 1,
    val framesAfter: Int = 1,
    /** Opacity of the nearest ghost frame. */
    val nearOpacity: Float = 0.35f,
    /** Opacity of the farthest ghost frame (linear falloff between near and far). */
    val farOpacity: Float = 0.10f,
    val beforeTint: RgbaColor = RgbaColor(0.95f, 0.25f, 0.25f), // red-ish (past)
    val afterTint: RgbaColor = RgbaColor(0.25f, 0.55f, 0.95f),  // blue-ish (future)
    /** How strongly the tint colour replaces the ghost's own colour, 0..1. */
    val tintStrength: Float = 0.6f,
    /**
     * Loop-around onion skinning: ghost offsets wrap around the timeline ends, so
     * frame 0 ghosts the closing frames as "past" and the last frame ghosts frame 0
     * as "future" — essential when a loop is being drawn. Requires the planner to
     * know the frame count (see [OnionSkinPlanner.ghostFrames]); without it, ghosts
     * simply stop at the ends as before.
     */
    val loopAround: Boolean = false,
) {
    init {
        require(framesBefore in 0..MAX_RANGE) { "framesBefore out of range" }
        require(framesAfter in 0..MAX_RANGE) { "framesAfter out of range" }
    }

    companion object {
        const val MAX_RANGE = 8
    }
}

/** A neighbouring frame whose full layer stack should be ghosted. */
data class GhostFrame(
    val frame: Int,
    val opacity: Float,
    val tint: RgbaColor,
    val tintStrength: Float,
    val offset: Int,
)

/** One onion-skin ghost to composite below the current frame. */
data class OnionGhost(
    val surfaceId: Long,
    val opacity: Float,
    val tint: RgbaColor,
    val tintStrength: Float,
    /** Signed frame offset from the current frame (negative = before, positive = after). */
    val offset: Int,
)

/**
 * Pure planner that turns [OnionSkinSettings] into a list of [OnionGhost]s for a given
 * current frame. It is decoupled from the document type via [surfaceAt], a lookup of the
 * explicit drawing at a frame (`null` if that frame has no drawing), so the
 * frame-selection and opacity-falloff math is unit-tested without GL or Android.
 *
 * Ghosts are ordered farthest → nearest so that, when composited bottom-up, nearer
 * frames sit on top of farther ones.
 */
object OnionSkinPlanner {

    fun plan(
        currentFrame: Int,
        settings: OnionSkinSettings,
        surfaceAt: (frame: Int) -> Long?,
    ): List<OnionGhost> = plan(currentFrame, settings, surfaceAt(currentFrame), surfaceAt = surfaceAt)

    fun plan(
        currentFrame: Int,
        settings: OnionSkinSettings,
        currentSurfaceId: Long?,
        frameCount: Int = 0,
        surfaceAt: (frame: Int) -> Long?,
    ): List<OnionGhost> {
        if (!settings.enabled) return emptyList()
        val ghosts = ArrayList<OnionGhost>()
        val wraps = settings.loopAround && frameCount > 1

        // Collect both sides, then sort farthest-first for correct stacking.
        for (d in settings.framesBefore downTo 1) {
            val beforeFrame = if (wraps) wrapFrame(currentFrame - d, frameCount) else currentFrame - d
            if (beforeFrame == currentFrame) continue
            val sid = surfaceAt(beforeFrame) ?: continue
            ghosts += OnionGhost(
                surfaceId = sid,
                opacity = opacityForDistance(d, settings.framesBefore, settings),
                tint = settings.beforeTint,
                tintStrength = settings.tintStrength,
                offset = -d,
            )
        }
        for (d in settings.framesAfter downTo 1) {
            val frame = if (wraps) wrapFrame(currentFrame + d, frameCount) else currentFrame + d
            if (frame == currentFrame) continue
            val sid = surfaceAt(frame) ?: continue
            ghosts += OnionGhost(
                surfaceId = sid,
                opacity = opacityForDistance(d, settings.framesAfter, settings),
                tint = settings.afterTint,
                tintStrength = settings.tintStrength,
                offset = d,
            )
        }

        // Held or repeated cels can share the current surface. Keep the nearest ghost of
        // each surface, and never ghost the drawing already on screen.
        return ghosts.filter { it.surfaceId != currentSurfaceId }
            .sortedBy { kotlin.math.abs(it.offset) }
            .distinctBy { it.surfaceId }
            .sortedByDescending { kotlin.math.abs(it.offset) }
    }

    /**
     * Neighbouring frames to ghost, farthest first. The compositor paints each
     * frame's own layer stack at the returned opacity and tint.
     */
    fun ghostFrames(currentFrame: Int, frameCount: Int, settings: OnionSkinSettings): List<GhostFrame> {
        if (!settings.enabled || frameCount <= 0) return emptyList()
        val ghosts = ArrayList<GhostFrame>()
        val wraps = settings.loopAround && frameCount > 1
        for (distance in settings.framesBefore downTo 1) {
            val frame = if (wraps) wrapFrame(currentFrame - distance, frameCount) else currentFrame - distance
            if (frame == currentFrame || frame !in 0 until frameCount) continue
            ghosts += GhostFrame(
                frame = frame,
                opacity = opacityForDistance(distance, settings.framesBefore, settings),
                tint = settings.beforeTint,
                tintStrength = settings.tintStrength,
                offset = -distance,
            )
        }
        for (distance in settings.framesAfter downTo 1) {
            val frame = if (wraps) wrapFrame(currentFrame + distance, frameCount) else currentFrame + distance
            if (frame == currentFrame || frame !in 0 until frameCount) continue
            ghosts += GhostFrame(
                frame = frame,
                opacity = opacityForDistance(distance, settings.framesAfter, settings),
                tint = settings.afterTint,
                tintStrength = settings.tintStrength,
                offset = distance,
            )
        }
        return ghosts.sortedByDescending { kotlin.math.abs(it.offset) }
    }

    /** Wraps any frame index into `0 until frameCount` (loop playback ring). */
    private fun wrapFrame(frame: Int, frameCount: Int): Int {
        if (frameCount <= 0) return frame
        val r = frame % frameCount
        return if (r < 0) r + frameCount else r
    }

    /**
     * Linear opacity falloff: distance 1 → nearOpacity, distance [count] → farOpacity.
     * With a single frame on that side, uses nearOpacity.
     */
    private fun opacityForDistance(distance: Int, count: Int, s: OnionSkinSettings): Float {
        if (count <= 1) return s.nearOpacity
        val t = (distance - 1).toFloat() / (count - 1).toFloat() // 0 at nearest, 1 at farthest
        return s.nearOpacity + (s.farOpacity - s.nearOpacity) * t
    }
}
