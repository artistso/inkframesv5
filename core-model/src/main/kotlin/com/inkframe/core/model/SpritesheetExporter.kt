package com.inkframe.core.model

import com.inkframe.core.common.JsonValue

/** Where one source frame landed in a packed spritesheet atlas. */
data class SpriteRect(
    val frameIndex: Int,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
)

/**
 * A packed spritesheet: one top-down ARGB atlas image plus the [SpriteRect] plan
 * that maps each source frame to its atlas rectangle.
 */
class Spritesheet(
    val width: Int,
    val height: Int,
    /** Top-down ARGB atlas pixels, row-major, `width * height` entries. */
    val argb: IntArray,
    val rects: List<SpriteRect>,
) {
    init {
        require(width >= 1 && height >= 1) { "spritesheet dimensions must be positive" }
        require(argb.size == width * height) { "atlas pixel array does not match dimensions" }
    }
}

/**
 * Packs same-size animation frames into a single spritesheet atlas (shelf packing,
 * frames in order) and emits the JSON metadata game engines consume.
 *
 * Frames are top-down ARGB arrays of `frameWidth * frameHeight`. Packing is a pure
 * function of the inputs (no GL), so the atlas layout is unit-tested exactly; the
 * engine blits the plan into a texture and the exporter writes PNG + this JSON via
 * the app's existing file pathways.
 */
object SpritesheetExporter {

    /**
     * Packs [frames] into shelves at most [maxAtlasWidth] pixels wide.
     * [padding] inserts transparent gutter pixels between frames (and shelves) so
     * neighbouring sprites never bleed under linear filtering at small scales.
     */
    fun pack(
        frames: List<IntArray>,
        frameWidth: Int,
        frameHeight: Int,
        maxAtlasWidth: Int = 4096,
        padding: Int = 0,
    ): Spritesheet {
        require(frameWidth >= 1 && frameHeight >= 1) { "frame dimensions must be positive" }
        require(maxAtlasWidth >= frameWidth) { "maxAtlasWidth must fit at least one frame" }
        val pad = padding.coerceAtLeast(0)
        for ((index, frame) in frames.withIndex()) {
            require(frame.size >= frameWidth * frameHeight) {
                "frame $index too small for ${frameWidth}x$frameHeight"
            }
        }

        val rects = ArrayList<SpriteRect>(frames.size)
        var x = 0
        var y = 0
        var shelfHeight = 0
        var usedWidth = 0
        for ((index, _) in frames.withIndex()) {
            if (x + frameWidth > maxAtlasWidth && x > 0) {
                x = 0
                y += shelfHeight + pad
                shelfHeight = 0
            }
            rects += SpriteRect(index, x, y, frameWidth, frameHeight)
            x += frameWidth + pad
            if (x - pad > usedWidth) usedWidth = x - pad
            if (frameHeight > shelfHeight) shelfHeight = frameHeight
        }
        val atlasWidth = maxOf(1, usedWidth)
        val atlasHeight = maxOf(1, y + shelfHeight)
        val atlas = IntArray(atlasWidth * atlasHeight)
        for ((index, frame) in frames.withIndex()) {
            val rect = rects[index]
            for (row in 0 until frameHeight) {
                val srcBase = row * frameWidth
                val dstBase = (rect.y + row) * atlasWidth + rect.x
                for (col in 0 until frameWidth) {
                    atlas[dstBase + col] = frame[srcBase + col]
                }
            }
        }
        return Spritesheet(atlasWidth, atlasHeight, atlas, rects)
    }

    /**
     * JSON metadata for [sheet]: atlas size plus one entry per frame with its
     * rectangle and display duration. [frameDurationsMs] (optional) must align with
     * the frame order; missing entries fall back to [defaultFrameDurationMs].
     */
    fun metadataJson(
        sheet: Spritesheet,
        imageName: String = "spritesheet.png",
        frameDurationsMs: List<Int> = emptyList(),
        defaultFrameDurationMs: Int = 83,
    ): String {
        val frames = sheet.rects.map { rect ->
            val duration = frameDurationsMs.getOrElse(rect.frameIndex) { defaultFrameDurationMs }
            JsonValue.obj(
                "index" to JsonValue.of(rect.frameIndex),
                "x" to JsonValue.of(rect.x),
                "y" to JsonValue.of(rect.y),
                "width" to JsonValue.of(rect.width),
                "height" to JsonValue.of(rect.height),
                "durationMs" to JsonValue.of(duration.coerceAtLeast(1)),
            )
        }
        return JsonValue.obj(
            "image" to JsonValue.of(imageName),
            "width" to JsonValue.of(sheet.width),
            "height" to JsonValue.of(sheet.height),
            "frameCount" to JsonValue.of(sheet.rects.size),
            "frames" to JsonValue.arr(frames),
        ).toJsonString(pretty = true)
    }
}
