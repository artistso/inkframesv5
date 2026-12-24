package com.inkframe.core.common

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * An 8-bit selection mask over a [width] x [height] canvas: 0 = unselected,
 * 255 = fully selected, intermediate values are feathered edges. Stored as a flat
 * [ByteArray] (unsigned values read via `and 0xFF`) so a full-canvas mask costs one
 * byte per pixel and converts directly to a GPU alpha texture on the engine side.
 *
 * This is the document-level selection model the studio selection tools write into:
 * rectangle/ellipse marquee, polygonal lasso, and contiguous colour-range wand
 * ([fromColorRegion]). [feather], [expand], [contract] and [invert] are deferred-mask
 * operations (separable box blur / binary morphology, O(w*h) each) that run on dirty
 * bounding boxes in the engine rather than allocating per call in the draw loop.
 */
class SelectionMask(val width: Int, val height: Int) {

    init {
        require(width >= 1 && height >= 1) { "mask dimensions must be positive" }
    }

    /** Flat row-major alpha samples. Values are unsigned 0..255 packed in signed bytes. */
    val alpha: ByteArray = ByteArray(width * height)

    val isEmpty: Boolean get() = alpha.all { it == 0.toByte() }

    operator fun get(x: Int, y: Int): Int =
        if (x in 0 until width && y in 0 until height) alpha[y * width + x].toInt() and 0xFF else 0

    operator fun set(x: Int, y: Int, value: Int) {
        if (x in 0 until width && y in 0 until height) {
            alpha[y * width + x] = value.coerceIn(0, 255).toByte()
        }
    }

    fun clear() {
        alpha.fill(0)
    }

    fun invert() {
        for (i in alpha.indices) {
            alpha[i] = (255 - (alpha[i].toInt() and 0xFF)).toByte()
        }
    }

    fun fillRect(x: Int, y: Int, w: Int, h: Int, value: Int = 255) {
        val v = value.coerceIn(0, 255).toByte()
        val x0 = max(0, x); val y0 = max(0, y)
        val x1 = min(width, x + w); val y1 = min(height, y + h)
        for (row in y0 until y1) {
            val base = row * width
            for (col in x0 until x1) alpha[base + col] = v
        }
    }

    fun fillEllipse(centerX: Float, centerY: Float, radiusX: Float, radiusY: Float, value: Int = 255) {
        if (radiusX <= 0f || radiusY <= 0f) return
        val v = value.coerceIn(0, 255).toByte()
        val x0 = max(0, floor(centerX - radiusX).toInt())
        val y0 = max(0, floor(centerY - radiusY).toInt())
        val x1 = min(width - 1, ceil(centerX + radiusX).toInt())
        val y1 = min(height - 1, ceil(centerY + radiusY).toInt())
        for (y in y0..y1) {
            val dy = (y + 0.5f - centerY) / radiusY
            for (x in x0..x1) {
                val dx = (x + 0.5f - centerX) / radiusX
                if (dx * dx + dy * dy <= 1f) alpha[y * width + x] = v
            }
        }
    }

    /**
     * Scanline even-odd polygon fill (the lasso shape). Pixel centres inside the
     * polygon are selected; vertices may fall outside the canvas safely.
     */
    fun fillPolygon(points: List<Vec2>, value: Int = 255) {
        if (points.size < 3) return
        val v = value.coerceIn(0, 255).toByte()
        val minY = points.minOf { it.y }
        val maxY = points.maxOf { it.y }
        val yStart = max(0, floor(minY).toInt() - 1)
        val yEnd = min(height - 1, ceil(maxY).toInt() + 1)
        val crossings = FloatArray(points.size)
        for (y in yStart..yEnd) {
            val yc = y + 0.5f
            var count = 0
            for (i in points.indices) {
                val p = points[i]
                val q = points[(i + 1) % points.size]
                if ((p.y <= yc) != (q.y <= yc) && q.y != p.y) {
                    crossings[count++] = p.x + (yc - p.y) * (q.x - p.x) / (q.y - p.y)
                }
            }
            if (count < 2) continue
            crossings.sort(0, count)
            var i = 0
            while (i + 1 < count) {
                val xStart = max(0, ceil(crossings[i] - 0.5f).toInt())
                val xEnd = min(width - 1, floor(crossings[i + 1] - 0.5f).toInt())
                val base = y * width
                for (x in xStart..xEnd) alpha[base + x] = v
                i += 2
            }
        }
    }

    /**
     * Separable box-blur feather: a [radius]-pixel kernel applied horizontally then
     * vertically, edges clamped (replicate border) so the mask never darkens at the
     * canvas edge. Radius 0 is a no-op; values above the canvas size clamp down.
     */
    fun feather(radius: Int) {
        val r = radius.coerceIn(0, min(width, height))
        if (r == 0) return
        val tmp = FloatArray(width * height)
        // Horizontal pass: prefix sums per row.
        for (y in 0 until height) {
            val base = y * width
            var windowSum = 0f
            // Seed window for x=0: indices clamped to [0..r] (left edge replicates 0, so
            // replicate-counted samples are added via the clamped window size below).
            for (i in 0..r) windowSum += (alpha[base + i].toInt() and 0xFF)
            for (x in 0 until width) {
                val lo = max(0, x - r)
                val hi = min(width - 1, x + r)
                // Replicated edge samples contribute the border value; account for them
                // by extending the sum with the clamped replicates.
                val leftPad = r - (x - lo)
                val rightPad = (x + r) - hi
                val sum = windowSum +
                    leftPad * (alpha[base].toInt() and 0xFF) +
                    rightPad * (alpha[base + width - 1].toInt() and 0xFF)
                tmp[base + x] = sum / (2 * r + 1)
                val remove = x - r
                if (remove >= 0) windowSum -= (alpha[base + remove].toInt() and 0xFF)
                val add = x + r + 1
                if (add < width) windowSum += (alpha[base + add].toInt() and 0xFF)
            }
        }
        // Vertical pass over the blurred rows.
        for (x in 0 until width) {
            var windowSum = 0f
            for (i in 0..r) windowSum += tmp[i * width + x]
            for (y in 0 until height) {
                val lo = max(0, y - r)
                val hi = min(height - 1, y + r)
                val topPad = r - (y - lo)
                val bottomPad = (y + r) - hi
                val sum = windowSum + topPad * tmp[x] + bottomPad * tmp[(height - 1) * width + x]
                val v = (sum / (2 * r + 1)).toInt().coerceIn(0, 255)
                alpha[y * width + x] = v.toByte()
                val remove = y - r
                if (remove >= 0) windowSum -= tmp[remove * width + x]
                val add = y + r + 1
                if (add < height) windowSum += tmp[add * width + x]
            }
        }
    }

    /** Grows the >=128 region by [radius] pixels (binary dilation, square kernel). */
    fun expand(radius: Int) = morph(radius, dilate = true)

    /** Shrinks the >=128 region by [radius] pixels (binary erosion, square kernel). */
    fun contract(radius: Int) = morph(radius, dilate = false)

    private fun morph(radius: Int, dilate: Boolean) {
        val r = radius.coerceIn(0, MAX_MORPH_RADIUS)
        if (r == 0) return
        val mask = ByteArray(alpha.size)
        for (i in alpha.indices) mask[i] = if ((alpha[i].toInt() and 0xFF) >= 128) 1 else 0
        val scratch = ByteArray(max(width, height))
        // Dilate = max filter, erode = min filter; both separable over rows then columns.
        if (dilate) {
            windowPass(mask, horizontal = true, gap = r, scratch = scratch, wantAny = true)
            windowPass(mask, horizontal = false, gap = r, scratch = scratch, wantAny = true)
        } else {
            windowPass(mask, horizontal = true, gap = r, scratch = scratch, wantAny = false)
            windowPass(mask, horizontal = false, gap = r, scratch = scratch, wantAny = false)
        }
        for (i in alpha.indices) alpha[i] = if (mask[i] == 1.toByte()) 255.toByte() else 0
    }

    /** One separable sliding-window pass. [wantAny] = dilation (max), else erosion (min). */
    private fun windowPass(mask: ByteArray, horizontal: Boolean, gap: Int, scratch: ByteArray, wantAny: Boolean) {
        val lines = if (horizontal) height else width
        val length = if (horizontal) width else height
        for (line in 0 until lines) {
            for (i in 0 until length) {
                scratch[i] = if (horizontal) mask[line * width + i] else mask[i * width + line]
            }
            var sum = 0
            val hi0 = min(length - 1, gap)
            for (i in 0..hi0) sum += scratch[i].toInt()
            for (pos in 0 until length) {
                val window = min(length - 1, pos + gap) - max(0, pos - gap) + 1
                val out: Byte = if (wantAny) {
                    if (sum > 0) 1 else 0
                } else {
                    if (sum == window) 1 else 0
                }.toByte()
                if (horizontal) mask[line * width + pos] = out else mask[pos * width + line] = out
                val remove = pos - gap
                if (remove >= 0) sum -= scratch[remove].toInt()
                val add = pos + gap + 1
                if (add < length) sum += scratch[add].toInt()
            }
        }
    }

    /** Pixels at or above [threshold] (default: fully selected core). */
    fun countSelected(threshold: Int = 128): Int {
        val t = threshold.coerceIn(0, 255)
        var n = 0
        for (v in alpha) if ((v.toInt() and 0xFF) >= t) n++
        return n
    }

    /** Tight bounds of pixels >= [threshold], or null when nothing qualifies. */
    fun boundingBox(threshold: Int = 1): IntRect? {
        val t = threshold.coerceIn(1, 255)
        var minX = width; var minY = height; var maxX = -1; var maxY = -1
        for (y in 0 until height) {
            val base = y * width
            for (x in 0 until width) {
                if ((alpha[base + x].toInt() and 0xFF) >= t) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) return null
        return IntRect(minX, minY, maxX - minX + 1, maxY - minY + 1)
    }

    companion object {
        /** Largest expand/contract/feather radius the morphology passes will apply. */
        const val MAX_MORPH_RADIUS = 128

        /**
         * Contiguous colour-range wand selection: the 4-connected region around
         * ([seedX], [seedY]) in [argb] whose channels all stay within [tolerance]
         * (0..255 per channel incl. alpha) of the seed colour. Selected pixels are
         * written as 255; everything else stays 0. Returns the mask (possibly empty
         * when the seed is out of bounds).
         */
        fun fromColorRegion(
            argb: IntArray,
            width: Int,
            height: Int,
            seedX: Int,
            seedY: Int,
            tolerance: Int = 0,
        ): SelectionMask {
            val mask = SelectionMask(width, height)
            if (seedX !in 0 until width || seedY !in 0 until height) return mask
            require(argb.size >= width * height) { "argb too small for ${width}x$height" }
            val target = argb[seedY * width + seedX]
            val tol = tolerance.coerceIn(0, 255)
            fun matches(c: Int): Boolean {
                if (tol == 0) return c == target
                return abs(((c ushr 24) and 0xFF) - ((target ushr 24) and 0xFF)) <= tol &&
                    abs(((c ushr 16) and 0xFF) - ((target ushr 16) and 0xFF)) <= tol &&
                    abs(((c ushr 8) and 0xFF) - ((target ushr 8) and 0xFF)) <= tol &&
                    abs((c and 0xFF) - (target and 0xFF)) <= tol
            }
            var stack = IntArray(256)
            var size = 0
            fun push(v: Int) {
                if (size == stack.size) stack = stack.copyOf(size * 2)
                stack[size++] = v
            }
            val seed = seedY * width + seedX
            mask.alpha[seed] = 255.toByte()
            push(seed)
            while (size > 0) {
                val idx = stack[--size]
                val x = idx % width
                val y = idx / width
                val neighbours = intArrayOf(
                    if (x > 0) idx - 1 else -1,
                    if (x < width - 1) idx + 1 else -1,
                    if (y > 0) idx - width else -1,
                    if (y < height - 1) idx + width else -1,
                )
                for (n in neighbours) {
                    if (n >= 0 && mask.alpha[n] == 0.toByte() && matches(argb[n])) {
                        mask.alpha[n] = 255.toByte()
                        push(n)
                    }
                }
            }
            return mask
        }
    }
}
