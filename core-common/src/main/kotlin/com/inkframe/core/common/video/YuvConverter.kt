package com.inkframe.core.common.video

/**
 * Converts top-down ARGB pixels into the YUV 4:2:0 byte layouts that hardware H.264
 * encoders consume. Pure Kotlin — no Android deps — so the (error-prone) colour math is
 * unit-tested on the JVM.
 *
 * Uses BT.601 **limited/studio range** coefficients (the de-facto standard for SD/HD
 * H.264), in the integer form popularised by libyuv:
 *
 * ```
 *   Y =  ( 66R + 129G +  25B + 128) >> 8 +  16     // 16..235
 *   U =  (-38R -  74G + 112B + 128) >> 8 + 128     // 16..240
 *   V =  (112R -  94G -  18B + 128) >> 8 + 128     // 16..240
 * ```
 *
 * Chroma is 2×2 subsampled by averaging each block's RGB before conversion. Because video
 * has no alpha, source pixels are composited over a solid [backgroundArgb] first.
 *
 * Both outputs require **even** width and height (a hard requirement of YUV 4:2:0).
 */
object YuvConverter {

    /** Plane order for the encoder's input colour format. */
    enum class Layout {
        /** I420 / YUV420Planar: Y plane, then full U plane, then full V plane. */
        I420,
        /** NV12 / YUV420SemiPlanar: Y plane, then interleaved U,V,U,V… */
        NV12,
    }

    /** Bytes needed for a [width]×[height] YUV 4:2:0 frame (any layout). */
    fun bufferSize(width: Int, height: Int): Int {
        require(width > 0 && height > 0 && width % 2 == 0 && height % 2 == 0) {
            "YUV420 needs positive even dimensions"
        }
        val pixels = width.toLong() * height
        require(pixels + pixels / 2 <= Int.MAX_VALUE) { "Video frame exceeds buffer limits" }
        return (pixels + pixels / 2).toInt()
    }

    /** Smallest supported multiple of both the codec alignment and the chroma block. */
    fun paddedDimension(pixels: Int, alignment: Int, minimum: Int, maximum: Int): Int {
        require(pixels > 0 && alignment > 0 && minimum in 1..maximum)
        val step = if (alignment % 2 == 0) alignment.toLong() else 2L * alignment
        val size = ((maxOf(pixels, minimum) + step - 1) / step) * step
        require(size <= maximum) { "Padded video dimension $size exceeds device limit $maximum" }
        return size.toInt()
    }

    /**
     * Converts [argb] (top-down, row-major, size sourceWidth*sourceHeight) into [out].
     * The [width] by [height] output uses [layout] and pads only on the right and bottom.
     * Transparent pixels are composited over [backgroundArgb] (alpha ignored on it).
     */
    fun convert(
        argb: IntArray,
        width: Int,
        height: Int,
        layout: Layout,
        out: ByteArray,
        backgroundArgb: Int = 0xFFFFFFFF.toInt(),
        sourceWidth: Int = width,
        sourceHeight: Int = height,
    ) {
        require(out.size >= bufferSize(width, height)) { "Output buffer too small" }
        require(sourceWidth in 1..width && sourceHeight in 1..height &&
            argb.size.toLong() == sourceWidth.toLong() * sourceHeight) { "Invalid source image dimensions" }

        val bgR = (backgroundArgb shr 16) and 255
        val bgG = (backgroundArgb shr 8) and 255
        val bgB = backgroundArgb and 255
        val frameSize = width * height
        val chromaW = width / 2
        val uStart = frameSize
        val vStart = frameSize + frameSize / 4

        // Keep the source at (0,0). Pad only the right and bottom with the same opaque
        // matte as transparent pixels. A 2x2 block needs no full-size RGB scratch arrays.
        var cy = 0
        while (cy < height / 2) {
            var cx = 0
            while (cx < chromaW) {
                var red = 0
                var green = 0
                var blue = 0
                for (i in 0..3) {
                    val x = cx * 2 + (i and 1)
                    val y = cy * 2 + (i shr 1)
                    val color = if (x < sourceWidth && y < sourceHeight) argb[y * sourceWidth + x] else 0
                    val alpha = color ushr 24
                    val r = (((color shr 16) and 255) * alpha + bgR * (255 - alpha)) / 255
                    val g = (((color shr 8) and 255) * alpha + bgG * (255 - alpha)) / 255
                    val b = ((color and 255) * alpha + bgB * (255 - alpha)) / 255
                    out[y * width + x] = clampByte(((66 * r + 129 * g + 25 * b + 128) shr 8) + 16)
                    red += r
                    green += g
                    blue += b
                }
                val r = red shr 2
                val g = green shr 2
                val b = blue shr 2
                val u = clampByte(((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128)
                val v = clampByte(((112 * r - 94 * g - 18 * b + 128) shr 8) + 128)
                when (layout) {
                    Layout.I420 -> {
                        val ci = cy * chromaW + cx
                        out[uStart + ci] = u
                        out[vStart + ci] = v
                    }
                    Layout.NV12 -> {
                        val ci = frameSize + (cy * chromaW + cx) * 2
                        out[ci] = u
                        out[ci + 1] = v
                    }
                }
                cx++
            }
            cy++
        }
    }

    private fun clampByte(v: Int): Byte = when {
        v < 0 -> 0
        v > 255 -> 255
        else -> v
    }.toByte()
}
