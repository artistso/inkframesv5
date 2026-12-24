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
        require(width > 0 && height > 0 && width % 2 == 0 && height % 2 == 0)
        val pixels = width.toLong() * height
        require(pixels + pixels / 2 <= Int.MAX_VALUE) { "Video frame exceeds buffer limits" }
        return (pixels + pixels / 2).toInt()
    }

    /** Smallest device-supported multiple of both chroma block size and codec alignment. */
    fun paddedDimension(pixels: Int, alignment: Int, min: Int, max: Int): Int {
        require(pixels > 0 && alignment > 0 && min in 1..max)
        val step = if (alignment % 2 == 0) alignment.toLong() else 2L * alignment
        val result = ((maxOf(pixels, min) + step - 1L) / step) * step
        require(result <= max) { "Padded dimension exceeds encoder limit" }
        return result.toInt()
    }

    /**
     * Converts a top-down [sourceWidth] by [sourceHeight] image, padding right and bottom with paper.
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
        require(out.size >= bufferSize(width, height)) { "Video buffer too small" }
        require(sourceWidth in 1..width && sourceHeight in 1..height &&
            argb.size.toLong() == sourceWidth.toLong() * sourceHeight) { "Invalid source dimensions" }

        val bgR = (backgroundArgb shr 16) and 0xFF
        val bgG = (backgroundArgb shr 8) and 0xFF
        val bgB = backgroundArgb and 0xFF

        val frameSize = width * height
        val chromaW = width / 2
        val vStart = frameSize + chromaW * (height / 2)
        val interleaved = layout == Layout.NV12

        // One pass over 2x2 blocks: write the four luma samples, then average the block's
        // composited RGB for chroma. No per-frame scratch arrays are needed.
        var y = 0
        while (y < height) {
            val chromaRow = (y shr 1) * chromaW
            var x = 0
            while (x < width) {
                var rSum = 0; var gSum = 0; var bSum = 0
                for (k in 0 until 4) {
                    val px = x + (k and 1)
                    val py = y + (k shr 1)
                    val p = py * width + px
                    // Apply the document mask before padding. Alpha zero resolves to paper below.
                    val c = if (px < sourceWidth && py < sourceHeight) argb[py * sourceWidth + px] else 0
                    val a = c ushr 24
                    var r = (c shr 16) and 0xFF
                    var g = (c shr 8) and 0xFF
                    var b = c and 0xFF
                    if (a != 255) {
                        // out = (src*a + bg*(255-a)) / 255
                        r = (r * a + bgR * (255 - a)) / 255
                        g = (g * a + bgG * (255 - a)) / 255
                        b = (b * a + bgB * (255 - a)) / 255
                    }
                    rSum += r; gSum += g; bSum += b
                    out[p] = clampByte(((66 * r + 129 * g + 25 * b + 128) shr 8) + 16)
                }
                val r = rSum shr 2
                val g = gSum shr 2
                val b = bSum shr 2
                val u = clampByte(((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128)
                val v = clampByte(((112 * r - 94 * g - 18 * b + 128) shr 8) + 128)
                val ci = chromaRow + (x shr 1)
                if (interleaved) {
                    out[frameSize + ci * 2] = u
                    out[frameSize + ci * 2 + 1] = v
                } else {
                    out[frameSize + ci] = u
                    out[vStart + ci] = v
                }
                x += 2
            }
            y += 2
        }
    }

    private fun clampByte(v: Int): Byte = when {
        v < 0 -> 0
        v > 255 -> 255
        else -> v
    }.toByte()
}
