package com.inkframe.core.common

/**
 * Pure scanline flood fill over a top-down ARGB int array. No GL / Android — the
 * engine supplies pixels read back from a cel surface, runs this, and writes the result
 * back. Fully unit-tested.
 *
 * Uses the classic span-based (scanline) algorithm: for each seed, fill the contiguous
 * horizontal run, then queue the rows above and below. This is far cheaper than a
 * naive 4-way recursion and won't overflow the stack on large regions.
 *
 * Matching uses a per-channel tolerance against the *original* colour at the seed, so
 * anti-aliased edges can be included by raising [tolerance]. Already-target pixels are
 * treated as a no-op to avoid infinite loops when fill == target.
 */
object FloodFill {

    /** Result of a fill: which pixels changed (as a dirty rect) and how many. */
    data class FillResult(
        val changed: Boolean,
        val minX: Int,
        val minY: Int,
        val maxX: Int,
        val maxY: Int,
        val pixelsFilled: Int,
    ) {
        /** Inclusive dirty rectangle as an [IntRect], or null if nothing changed. */
        fun dirtyRect(): IntRect? =
            if (!changed) null else IntRect(minX, minY, maxX - minX + 1, maxY - minY + 1)
    }

    /**
     * Flood-fills [argb] (modified in place) starting at ([seedX], [seedY]) with
     * [fillArgb], replacing the connected region whose colour matches the seed's within
     * [tolerance] (0..255 per channel, including alpha).
     *
     * @param referenceArgb optional reference-layer pixels. Matching (and the seed's
     *   target colour) are read from the reference instead of [argb], while [fillArgb]
     *   is still written into [argb] — the classic "fill under clean line art" setup,
     *   where a dedicated ink layer defines the boundaries and a paint layer below
     *   receives the colour. The reference is never modified.
     * @param gapClosing 0 (strict) or 1..16 pixels. When > 0, breaks in the barrier
     *   (non-matching pixels, e.g. anti-aliased line art) narrower than this many
     *   pixels are bridged by morphologically closing the barrier mask, so the fill
     *   stays inside a leaky outline instead of escaping. Bridged gap pixels remain
     *   barrier (unpainted), which preserves the line art. Ignored on canvases over
     *   [MAX_GAP_PIXELS] pixels, where
     *   the transient mask would cost more than a byte per pixel of heap.
     * @return a [FillResult] describing the affected area.
     */
    fun fill(
        argb: IntArray,
        width: Int,
        height: Int,
        seedX: Int,
        seedY: Int,
        fillArgb: Int,
        tolerance: Int = 0,
        referenceArgb: IntArray? = null,
        gapClosing: Int = 0,
        selectionMask: SelectionMask? = null,
    ): FillResult {
        require(argb.size >= width * height) { "argb too small for ${width}x$height" }
        if (referenceArgb != null) {
            require(referenceArgb.size >= width * height) { "referenceArgb too small for ${width}x$height" }
        }
        if (seedX < 0 || seedY < 0 || seedX >= width || seedY >= height) {
            return FillResult(false, 0, 0, 0, 0, 0)
        }

        // Matching is decided on the reference layer when one is supplied; the
        // no-op fast path only applies when filling a layer against itself.
        val source = referenceArgb ?: argb
        val target = source[seedY * width + seedX]
        if (target == fillArgb && referenceArgb == null) return FillResult(false, 0, 0, 0, 0, 0)

        val tol = tolerance.coerceIn(0, 255)
        fun matchesSource(c: Int): Boolean {
            if (tol == 0) return c == target
            val da = kotlin.math.abs(((c ushr 24) and 0xFF) - ((target ushr 24) and 0xFF))
            val dr = kotlin.math.abs(((c ushr 16) and 0xFF) - ((target ushr 16) and 0xFF))
            val dg = kotlin.math.abs(((c ushr 8) and 0xFF) - ((target ushr 8) and 0xFF))
            val db = kotlin.math.abs((c and 0xFF) - (target and 0xFF))
            return da <= tol && dr <= tol && dg <= tol && db <= tol
        }

        val gap = gapClosing.coerceIn(0, MAX_GAP_CLOSING)
        val closedBarrier: ByteArray? =
            if (gap > 0 && width.toLong() * height.toLong() <= MAX_GAP_PIXELS) {
                closedBarrierMask(width, height, gap) { index ->
                    argb[index] == fillArgb || matchesSource(source[index])
                }
            } else {
                null
            }

        val mask = selectionMask?.takeIf { it.width == width && it.height == height }
        if (mask != null && mask[seedX, seedY] < 128) return FillResult(false, 0, 0, 0, 0, 0)

        fun passable(index: Int): Boolean {
            if (argb[index] == fillArgb) return false // already filled this pass
            if (mask != null && mask.alpha[index].toInt() and 0xFF < 128) return false
            // With gap closing active the closed barrier decides passability
            // outright: a matching-colour pixel inside the bridged barrier (the
            // white gap in black line art) must stay blocked, or the fill leaks
            // straight through it. Matching pixels in open regions have a zero
            // closed barrier, so plain fills are unaffected.
            val barrier = closedBarrier
            return if (barrier != null) barrier[index] == 0.toByte()
            else matchesSource(source[index])
        }

        var minX = seedX; var minY = seedY; var maxX = seedX; var maxY = seedY
        var filled = 0

        // Stack of seed pixel indices; each expands into a horizontal span. A primitive
        // array avoids boxing two Integers per seed on large fills.
        val stack = SeedStack()
        stack.push(seedY * width + seedX)

        while (stack.size > 0) {
            val seed = stack.pop()
            val py = seed / width
            val px = seed - py * width
            val rowBase = py * width

            // Skip if this pixel was already handled.
            if (!passable(rowBase + px)) continue

            // Expand left and right to find the span bounds.
            var left = px
            while (left - 1 >= 0 && passable(rowBase + left - 1)) left--
            var right = px
            while (right + 1 < width && passable(rowBase + right + 1)) right++

            // Fill the span and record dirty bounds.
            for (x in left..right) {
                argb[rowBase + x] = fillArgb
                filled++
            }
            if (left < minX) minX = left
            if (right > maxX) maxX = right
            if (py < minY) minY = py
            if (py > maxY) maxY = py

            // Queue spans above and below: add a seed wherever the neighbour row matches.
            if (py > 0) queueRow(width, left, right, py - 1, { passable(it) }, stack)
            if (py < height - 1) queueRow(width, left, right, py + 1, { passable(it) }, stack)
        }

        return FillResult(filled > 0, minX, minY, maxX, maxY, filled)
    }

    /** Adds one seed per contiguous passable run in row [y] within [left]..[right]. */
    private inline fun queueRow(
        width: Int,
        left: Int,
        right: Int,
        y: Int,
        passable: (Int) -> Boolean,
        stack: SeedStack,
    ) {
        val rowBase = y * width
        var x = left
        while (x <= right) {
            // advance to the next passable pixel
            while (x <= right && !passable(rowBase + x)) x++
            if (x > right) break
            // one seed for this run, then skip to its end
            stack.push(rowBase + x)
            while (x <= right && passable(rowBase + x)) x++
        }
    }

    /**
     * Morphological closing (dilate, then erode) of the barrier mask with a square
     * structuring element of radius [gap], computed as separable sliding-window sums:
     * O(width*height) time and one transient byte per pixel, no summed-area table.
     * [isOpen] reports pixels that are NOT barrier (matching or already filled).
     * Returns the closed barrier: 1 where the barrier survives closing, 0 elsewhere.
     */
    private fun closedBarrierMask(
        width: Int,
        height: Int,
        gap: Int,
        isOpen: (Int) -> Boolean,
    ): ByteArray {
        val mask = ByteArray(width * height)
        for (i in mask.indices) {
            mask[i] = if (isOpen(i)) 0 else 1
        }
        val scratch = ByteArray(maxOf(width, height))
        dilateHorizontal(mask, width, height, gap, scratch)
        dilateVertical(mask, width, height, gap, scratch)
        erodeHorizontal(mask, width, height, gap, scratch)
        erodeVertical(mask, width, height, gap, scratch)
        return mask
    }

    /** Sliding-window maximum over each row: 1 where any barrier pixel is within [gap]. */
    private fun dilateHorizontal(mask: ByteArray, w: Int, h: Int, gap: Int, scratch: ByteArray) {
        for (y in 0 until h) {
            val base = y * w
            for (x in 0 until w) scratch[x] = mask[base + x]
            var sum = 0
            val hi0 = minOf(w - 1, gap)
            for (i in 0..hi0) sum += scratch[i].toInt()
            for (x in 0 until w) {
                mask[base + x] = if (sum > 0) 1 else 0
                val remove = x - gap
                if (remove >= 0) sum -= scratch[remove].toInt()
                val add = x + gap + 1
                if (add < w) sum += scratch[add].toInt()
            }
        }
    }

    /** Sliding-window maximum over each column. */
    private fun dilateVertical(mask: ByteArray, w: Int, h: Int, gap: Int, scratch: ByteArray) {
        for (x in 0 until w) {
            for (y in 0 until h) scratch[y] = mask[y * w + x]
            var sum = 0
            val hi0 = minOf(h - 1, gap)
            for (i in 0..hi0) sum += scratch[i].toInt()
            for (y in 0 until h) {
                mask[y * w + x] = if (sum > 0) 1 else 0
                val remove = y - gap
                if (remove >= 0) sum -= scratch[remove].toInt()
                val add = y + gap + 1
                if (add < h) sum += scratch[add].toInt()
            }
        }
    }

    /** Sliding-window minimum over each row: 1 only where the whole window is barrier. */
    private fun erodeHorizontal(mask: ByteArray, w: Int, h: Int, gap: Int, scratch: ByteArray) {
        for (y in 0 until h) {
            val base = y * w
            for (x in 0 until w) scratch[x] = mask[base + x]
            var sum = 0
            val hi0 = minOf(w - 1, gap)
            for (i in 0..hi0) sum += scratch[i].toInt()
            for (x in 0 until w) {
                val window = minOf(w - 1, x + gap) - maxOf(0, x - gap) + 1
                mask[base + x] = if (sum == window) 1 else 0
                val remove = x - gap
                if (remove >= 0) sum -= scratch[remove].toInt()
                val add = x + gap + 1
                if (add < w) sum += scratch[add].toInt()
            }
        }
    }

    /** Sliding-window minimum over each column. */
    private fun erodeVertical(mask: ByteArray, w: Int, h: Int, gap: Int, scratch: ByteArray) {
        for (x in 0 until w) {
            for (y in 0 until h) scratch[y] = mask[y * w + x]
            var sum = 0
            val hi0 = minOf(h - 1, gap)
            for (i in 0..hi0) sum += scratch[i].toInt()
            for (y in 0 until h) {
                val window = minOf(h - 1, y + gap) - maxOf(0, y - gap) + 1
                mask[y * w + x] = if (sum == window) 1 else 0
                val remove = y - gap
                if (remove >= 0) sum -= scratch[remove].toInt()
                val add = y + gap + 1
                if (add < h) sum += scratch[add].toInt()
            }
        }
    }

    /** Largest barrier break [fill] will bridge, in pixels. */
    const val MAX_GAP_CLOSING = 16

    /** Above this many pixels the gap-closing mask is skipped (fill stays strict). */
    const val MAX_GAP_PIXELS = 100_000_000L

    /** Growable primitive int stack. */
    private class SeedStack {
        private var data = IntArray(256)
        var size = 0
            private set

        fun push(value: Int) {
            if (size == data.size) data = data.copyOf(size * 2)
            data[size++] = value
        }

        fun pop(): Int = data[--size]
    }
}
