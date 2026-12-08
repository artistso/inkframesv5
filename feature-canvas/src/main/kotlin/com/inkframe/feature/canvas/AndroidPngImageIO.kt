package com.inkframe.feature.canvas

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.inkframe.core.model.ProjectPackage
import com.inkframe.core.model.importing.WebArchiveImporter
import com.inkframe.core.model.web.PngImageIO
import java.io.ByteArrayOutputStream

/** Bitmap-backed PNG seam so a web archive can be decoded on Android. */
class AndroidPngImageIO : PngImageIO {
    override fun decode(bytes: ByteArray): Pair<IntArray, Pair<Int, Int>>? {
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) {
            bitmap.recycle()
            return null
        }
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()
        return pixels to (width to height)
    }

    override fun encode(pixels: IntArray, w: Int, h: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        return out.toByteArray()
    }
}

/** Packs an imported web project into the native ZIP the canvas already knows how to load. */
fun packageImportedArchive(imported: WebArchiveImporter.Imported): ByteArray {
    val png = AndroidPngImageIO()
    val width = imported.project.canvas.widthPx
    val height = imported.project.canvas.heightPx
    val out = ByteArrayOutputStream()
    ProjectPackage.write(
        imported.project,
        object : ProjectPackage.CelImageIO {
            override fun encode(surfaceId: Long): ByteArray? =
                imported.rasters[surfaceId]?.let { png.encode(it, width, height) }

            override fun decode(surfaceId: Long, bytes: ByteArray) = Unit
        },
        out,
    )
    return out.toByteArray()
}
