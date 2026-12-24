package com.inkframe.feature.canvas

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import com.inkframe.core.model.importing.ArchiveSniffer
import java.io.InputStream
import kotlin.math.roundToInt

/** Keep original pixels at 1:1 where possible, otherwise contain without cropping. */
internal data class ImageFit(val left: Int, val top: Int, val width: Int, val height: Int, val sample: Int)

internal fun fitImage(sourceW: Int, sourceH: Int, width: Int, height: Int, swapAxes: Boolean): ImageFit {
    require(sourceW in 1..65535 && sourceH in 1..65535 && width > 0 && height > 0) { "Invalid image dimensions" }
    val w = if (swapAxes) sourceH else sourceW
    val h = if (swapAxes) sourceW else sourceH
    val ratio = minOf(1.0, width.toDouble() / w, height.toDouble() / h)
    val outW = (w * ratio).roundToInt().coerceIn(1, width)
    val outH = (h * ratio).roundToInt().coerceIn(1, height)
    var sample = 1
    while (sample * 2 * ratio <= 1.0) sample *= 2
    return ImageFit((width - outW) / 2, (height - outH) / 2, outW, outH, sample)
}

/** Picker IO and bitmap work run off the UI and GL threads. */
fun decodeImageLayer(input: InputStream, width: Int, height: Int): IntArray {
    val bytes = ArchiveSniffer.readBounded(input)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    require(bounds.outMimeType in listOf("image/png", "image/jpeg", "image/webp")) { "Choose PNG, JPEG or WebP." }
    val orientation = if (bounds.outMimeType == "image/jpeg") {
        bytes.inputStream().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
    } else 1
    val swap = orientation in 5..8
    val fit = fitImage(bounds.outWidth, bounds.outHeight, width, height, swap)
    val available = Runtime.getRuntime().run { maxMemory() - totalMemory() + freeMemory() }
    check(width.toLong() * height * 28L < available) { "Insufficient memory to import this image" }
    val options = BitmapFactory.Options().apply {
        inSampleSize = fit.sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val source = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)) {
        "Could not decode image"
    }
    try {
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val transform = Matrix().apply {
                setTranslate(-source.width / 2f, -source.height / 2f)
                when (orientation) {
                    2 -> postScale(-1f, 1f)
                    3 -> postRotate(180f)
                    4 -> postScale(1f, -1f)
                    5 -> { postRotate(90f); postScale(-1f, 1f) }
                    6 -> postRotate(90f)
                    7 -> { postRotate(90f); postScale(1f, -1f) }
                    8 -> postRotate(-90f)
                }
                postScale(fit.width.toFloat() / (if (swap) source.height else source.width),
                    fit.height.toFloat() / (if (swap) source.width else source.height))
                postTranslate(fit.left + fit.width / 2f, fit.top + fit.height / 2f)
            }
            Canvas(output).drawBitmap(source, transform, Paint(Paint.FILTER_BITMAP_FLAG))
            return IntArray(width * height).also { output.getPixels(it, 0, width, 0, 0, width, height) }
        } finally {
            output.recycle()
        }
    } finally {
        source.recycle()
    }
}
