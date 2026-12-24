package com.inkframe.core.common

/**
 * Prepares a flattened, straight-alpha ARGB frame for one export format so the file matches
 * the canvas: circular documents are clipped, and formats without partial alpha are blended
 * over the document's paper colour instead of an arbitrary white.
 *
 * Every mode edits the array in place.
 */
object ExportMatte {

    enum class Mode {
        /** Keep the full alpha channel (PNG sequence). */
        KEEP_ALPHA,

        /**
         * One-bit alpha (GIF). Clear pixels stay clear. Soft edges are blended over paper,
         * which keeps them smooth instead of turning them into solid jagged ink.
         */
        BINARY_ALPHA,

        /** No alpha (video). Everything is blended over paper; outside a circle is black. */
        OPAQUE,
    }

    private const val OPAQUE_BLACK = 0xFF000000.toInt()

    /** Padding is outside the document. Continue the video mask instead of adding a paper stripe. */
    fun videoPadding(paperArgb: Int, circular: Boolean): Int = if (circular) OPAQUE_BLACK else paperArgb

    /** Alpha at or below this is treated as clear by [Mode.BINARY_ALPHA]. */
    const val CLEAR_ALPHA_MAX = 8

    fun apply(argb: IntArray, width: Int, height: Int, mode: Mode, paperArgb: Int, circular: Boolean) {
        require(width > 0 && height > 0) { "frame size must be positive" }
        require(argb.size >= width * height) { "argb too small for ${width}x$height" }

        if (mode != Mode.KEEP_ALPHA) {
            for (i in 0 until width * height) {
                val alpha = argb[i] ushr 24
                if (alpha == 255) continue
                argb[i] = if (mode == Mode.BINARY_ALPHA && alpha <= CLEAR_ALPHA_MAX) 0 else over(argb[i], alpha, paperArgb)
            }
        }
        if (circular) {
            CircularCanvasMask.clipArgb(argb, width, height)
            if (mode == Mode.OPAQUE) {
                for (i in 0 until width * height) if (argb[i] == 0) argb[i] = OPAQUE_BLACK
            }
        }
    }

    private fun over(c: Int, alpha: Int, paper: Int): Int {
        val inv = 255 - alpha
        fun mix(shift: Int) = (((c shr shift) and 0xFF) * alpha + ((paper shr shift) and 0xFF) * inv + 127) / 255
        return OPAQUE_BLACK or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }
}
