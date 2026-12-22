package com.inkframe.studio

import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import com.inkframe.core.model.CanvasSpec
import com.inkframe.core.model.ExportPlanner
import com.inkframe.core.model.Scene
import com.inkframe.feature.canvas.ExportManager
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Run on an Android device with AVC encoding and decoding. No picker or user files involved. */
class WorkspaceMp4Test {
    @Test fun decodedOddEdgesSurviveAndFinalHoldHasDuration() {
        val w = 513
        val h = 511
        val plan = ExportPlanner.plan(
            Scene(name = "Edges", frameCount = 2, holds = listOf(1, 2)),
            CanvasSpec(w, h, 8),
        )
        val file = File.createTempFile("inkframe-edges-", ".mp4")
        try {
            ExportManager.exportMp4(plan, file, frameRenderer = { frame ->
                IntArray(w * h) { i ->
                    when {
                        i % w == w - 1 || i / w == h - 1 -> Color.BLACK
                        frame == 1 -> Color.GRAY
                        else -> Color.WHITE
                    }
                }
            })
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(file.absolutePath)
                assertEquals(1, extractor.trackCount)
                val format = extractor.getTrackFormat(0)
                assertTrue(abs(format.getLong(MediaFormat.KEY_DURATION) - 375_000L) < 2_000L)
                extractor.selectTrack(0)
                assertEquals(0L, extractor.sampleTime)
                assertTrue(extractor.advance())
                assertTrue(abs(extractor.sampleTime - 125_000L) < 2_000L)
            } finally {
                extractor.release()
            }
            val decoder = MediaMetadataRetriever()
            try {
                decoder.setDataSource(file.absolutePath)
                val image = checkNotNull(decoder.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC))
                try {
                    assertTrue(image.width > w && image.height > h)
                    assertTrue(image.width % 2 == 0 && image.height % 2 == 0)
                    // Luma tolerances allow normal lossy H.264 quantization.
                    for (i in 16..496 step 16) {
                        assertTrue(Color.green(image.getPixel(w - 1, i)) < 80)
                        assertTrue(Color.green(image.getPixel(i, h - 1)) < 80)
                        assertTrue(Color.green(image.getPixel(w, i)) > 175)
                        assertTrue(Color.green(image.getPixel(i, h)) > 175)
                    }
                } finally {
                    image.recycle()
                }
            } finally {
                decoder.release()
            }
        } finally {
            file.delete()
        }
    }
}
