package com.inkframe.engine.gl

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.inkframe.core.model.ProjectPackage
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Bridges GPU cel surfaces to PNG bytes for [ProjectPackage]. Implements [encode] by
 * reading a surface's pixels back and compressing to PNG, and [decode] by decoding PNG
 * into a surface's texture.
 *
 * **Threading:** all methods touch GL and therefore must run on the GL thread. Save/load
 * are routed through the engine's event queue so this invariant holds.
 *
 * **Coordinate space:** `glReadPixels` returns rows bottom-to-top, while Android Bitmaps
 * are top-to-bottom, so rows are flipped in both directions.
 *
 * **Alpha:** cels hold straight alpha. Bitmaps are marked non-premultiplied both ways,
 * because Android's default premultiplied form rounds away colour in faint pixels and would
 * degrade soft strokes a little more on every save and load.
 */
internal class GlCelImageIO(
    private val width: Int,
    private val height: Int,
    private val surfaceFor: (Long) -> GlSurface?,
    private val ensureSurface: (Long) -> GlSurface,
    private val cache: EncodedCelCache,
    private val onUnreadableCel: (IOException) -> Unit,
) : ProjectPackage.CelImageIO {

    override fun encode(surfaceId: Long): ByteArray? {
        val surface = surfaceFor(surfaceId) ?: return null
        cache.get(surfaceId, surface.contentStamp)?.let { return it }

        val bottomUp = surface.readPixels(0, 0, width, height)
        val topDown = PixelConvert.copyRgbaBlock(bottomUp, width, 0, 0, width, height, flipRows = true)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        try {
            bitmap.isPremultiplied = false
            bitmap.copyPixelsFromBuffer(topDown) // ARGB_8888 stores bytes in R,G,B,A order
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw IOException("PNG encoding failed for cel $surfaceId")
            }
        } finally {
            bitmap.recycle()
        }
        return out.toByteArray().also { cache.put(surfaceId, surface.contentStamp, it) }
    }

    override fun decode(surfaceId: Long, bytes: ByteArray) {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPremultiplied = false
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (bitmap == null) {
            // Keep loading the other cels, but leave a trace instead of losing one silently.
            onUnreadableCel(IOException("Cel $surfaceId could not be decoded"))
            return
        }
        val surface = ensureSurface(surfaceId)
        val w = bitmap.width.coerceAtMost(width)
        val h = bitmap.height.coerceAtMost(height)
        val matchesCanvas = bitmap.width == width && bitmap.height == height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h) // ARGB, top-down
        bitmap.recycle()

        // GL's origin is bottom-left, so a shorter image must start above the bottom edge to
        // stay aligned with the canvas's top-left corner.
        surface.writePixels(0, height - h, w, h, PixelConvert.argbTopDownToRgbaBottomUp(pixels, w, h))
        // These bytes already describe this surface, so the next save can reuse them.
        if (matchesCanvas) cache.put(surfaceId, surface.contentStamp, bytes)
    }
}
