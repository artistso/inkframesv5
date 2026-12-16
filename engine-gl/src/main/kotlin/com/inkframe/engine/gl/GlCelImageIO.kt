package com.inkframe.engine.gl

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30
import com.inkframe.core.model.ProjectPackage
import java.io.ByteArrayOutputStream

/**
 * Bridges GPU cel surfaces to PNG bytes for [ProjectPackage]. Implements [encode] by
 * reading a surface's pixels back and compressing to PNG, and [decode] by decoding PNG
 * into a surface's texture.
 *
 * **Threading:** all methods touch GL and therefore must run on the GL thread. Save/load
 * are routed through the engine's event queue (see [PaintEngine.celImageIO]) so this
 * invariant holds.
 *
 * Staging supplies an independent target map and canvas size. Its CPU snapshots
 * contain exactly the normalized pixels used to populate the textures.
 *
 * **Coordinate space:** `glReadPixels` returns rows bottom-to-top, while Android Bitmaps
 * are top-to-bottom; rows are flipped on encode and the resulting Bitmap is uploaded
 * already-flipped on decode, anchored at the canvas top-left so a save→load cycle preserves
 * both orientation and placement (matching [SurfaceBackupStore.restoreSurfaces]).
 */
class GlCelImageIO(
    private val width: () -> Int,
    private val height: () -> Int,
    private val surfaceFor: (Long) -> GlSurface?,
    private val backup: SurfaceBackupStore? = null,
    private val normalized: (Long) -> Unit = {},
    private val ensureSurface: (Long) -> GlSurface,
) : ProjectPackage.CelImageIO {

    // Test seam for exercising actual GL failures on the staged upload path.
    internal var uploadX: (Long) -> Int = { 0 }

    override fun encode(surfaceId: Long): ByteArray? {
        val surface = surfaceFor(surfaceId) ?: return null
        val w = surface.width
        val h = surface.height
        val buffer = surface.readPixels(0, 0, w, h) // GL: bottom-up RGBA8

        val pixels = IntArray(w * h)
        PixelConvert.rgbaBottomUpToArgbTopDown(buffer, w, h, pixels)

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        return try {
            bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
            val out = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "Cannot encode cel $surfaceId" }
            out.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    override fun decode(surfaceId: Long, bytes: ByteArray) {
        val w = width()
        val h = height()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        check(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outMimeType == "image/png") {
            "Invalid PNG for cel $surfaceId"
        }
        val pixelCount = w.toLong() * h
        val available = Runtime.getRuntime().run { maxMemory() - totalMemory() + freeMemory() }
        check(bounds.outWidth.toLong() * bounds.outHeight <= (available - pixelCount * 8) / 4) {
            "Insufficient memory to decode cel $surfaceId"
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: error("PNG decode failed for cel $surfaceId")
        val pixels = try {
            if (bitmap.width != w || bitmap.height != h) normalized(surfaceId)
            IntArray(w * h).also {
                // Crop at the top left and keep transparent padding on the right/bottom.
                bitmap.getPixels(it, 0, w, 0, 0, minOf(w, bitmap.width), minOf(h, bitmap.height))
            }
        } finally {
            bitmap.recycle()
        }
        val surface = ensureSurface(surfaceId)
        surface.writePixels(uploadX(surfaceId), 0, w, h, PixelConvert.argbTopDownToRgbaBottomUp(pixels, w, h))
        val error = GLES30.glGetError()
        check(error == GLES30.GL_NO_ERROR) { "GL upload failed for cel $surfaceId ($error)" }
        backup?.put(surfaceId, w, h, pixels)
    }
}
