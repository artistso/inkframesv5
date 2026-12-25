package com.inkframe.core.model

import kotlin.math.sqrt

/** Streaming level analysis, one energy bucket per authored exposure, no PCM retained. */
class VoiceEnvelope(private val scene: Scene, private val fps: Int) {
    private val squares = DoubleArray(scene.frameCount)
    private val counts = LongArray(scene.frameCount)
    private var cursor = 0
    private val boundaries = scene.motionTicks.map { it * 1_000_000L / fps }

    fun add(timeUs: Long, amplitude: Float) {
        if (timeUs < 0 || !amplitude.isFinite()) return
        while (cursor > 0 && timeUs < boundaries[cursor]) cursor--
        while (cursor < scene.frameCount && timeUs >= boundaries[cursor + 1]) cursor++
        if (cursor == scene.frameCount) return
        val level = amplitude.coerceIn(-1f, 1f).toDouble()
        squares[cursor] += level * level
        counts[cursor]++
    }

    fun apertures(): List<Float> {
        val rms = squares.indices.map { sqrt(squares[it] / counts[it].coerceAtLeast(1)).toFloat() }
        val peak = (rms.maxOrNull() ?: 0f).coerceAtLeast(0.04f)
        return rms.map {
            val strength = ((it / peak - 0.08f) / 0.92f).coerceIn(0f, 1f)
            0.08f + 0.92f * sqrt(strength)
        }
    }

    /** Only overwrite the requested range. Keep neighboring poses from extrapolating a mouth key. */
    fun bake(track: MotionTrack): MotionTrack {
        val range = PlaybackOps.clampRange(scene.playbackRange, scene.frameCount)
        val levels = apertures()
        val byFrame = track.keys.associateBy { it.frame }.toMutableMap()
        for (frame in listOf(range.first - 1, range.last + 1)) {
            if (frame in 0 until scene.frameCount && frame !in byFrame) byFrame[frame] = track.sample(scene, frame)
        }
        for (frame in range) byFrame[frame] = track.sample(scene, frame).copy(jaw = levels[frame])
        return track.copy(keys = byFrame.values.sortedBy { it.frame })
    }
}
