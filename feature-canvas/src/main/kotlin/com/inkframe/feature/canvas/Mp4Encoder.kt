package com.inkframe.feature.canvas

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import com.inkframe.core.common.video.YuvConverter
import com.inkframe.core.model.ExportPlanner.ExportPlan
import java.io.File
import java.nio.ByteBuffer

/** Encode to a private, seekable file. Only the finished movie goes to the document provider. */
@Suppress("DEPRECATION")
class Mp4Encoder(
    private val plan: ExportPlan,
    private val outFile: File,
    private val bitRate: Int = defaultBitRate(plan),
) {
    fun interface Progress { fun onProgress(done: Int, total: Int) }

    private data class Target(
        val name: String, val width: Int, val height: Int, val color: Int, val format: MediaFormat,
    )

    private fun selectTarget(): Target {
        val mime = MediaFormat.MIMETYPE_VIDEO_AVC
        val choices = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.mapNotNull { info ->
            if (!info.isEncoder || info.supportedTypes.none { it.equals(mime, true) }) return@mapNotNull null
            // Some devices advertise several AVC encoders with different block sizes and limits.
            runCatching {
                val caps = info.getCapabilitiesForType(mime)
                val video = checkNotNull(caps.videoCapabilities)
                val w = YuvConverter.paddedDimension(plan.widthPx, video.widthAlignment,
                    video.supportedWidths.lower, video.supportedWidths.upper)
                val h = YuvConverter.paddedDimension(plan.heightPx, video.heightAlignment,
                    video.supportedHeights.lower, video.supportedHeights.upper)
                YuvConverter.bufferSize(w, h)
                check(video.areSizeAndRateSupported(w, h, plan.fps.toDouble()))
                val color = intArrayOf(PLANAR, SEMI_PLANAR, FLEXIBLE).first { it in caps.colorFormats }
                val format = MediaFormat.createVideoFormat(mime, w, h).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, color)
                    setInteger(MediaFormat.KEY_BIT_RATE, video.bitrateRange.clamp(bitRate))
                    setInteger(MediaFormat.KEY_FRAME_RATE, plan.fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }
                Target(info.name, w, h, color, format)
            }.getOrNull()
        }
        return choices.minByOrNull { it.width.toLong() * it.height } ?: error(
            "This device cannot encode ${plan.widthPx}×${plan.heightPx} at ${plan.fps} fps as MP4. Try PNG sequence.",
        )
    }

    fun encode(frameRenderer: (frameIndex: Int) -> IntArray, progress: Progress? = null) {
        require(plan.frames.isNotEmpty()) { "No frames to export" }
        val target = selectTarget()
        val codec = MediaCodec.createByCodecName(target.name)
        var started = false
        try {
            try {
                codec.configure(target.format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                started = true
            } catch (e: Exception) {
                throw IllegalStateException(
                    "MP4 cannot start at ${target.width}×${target.height} and ${plan.fps} fps. Try PNG sequence.", e,
                )
            }
            val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                writeMovie(codec, muxer, target, frameRenderer, progress)
                muxer.stop() // A failed finalization must never be reported or copied as a success.
            } finally {
                muxer.release()
            }
        } finally {
            if (started) runCatching { codec.stop() }
            codec.release()
        }
    }

    private fun writeMovie(
        codec: MediaCodec, muxer: MediaMuxer, target: Target,
        render: (Int) -> IntArray, progress: Progress?,
    ) {
        val info = MediaCodec.BufferInfo()
        val w = target.width
        val h = target.height
        val layout = if (target.color == SEMI_PLANAR) YuvConverter.Layout.NV12 else YuvConverter.Layout.I420
        val yuv = ByteArray(YuvConverter.bufferSize(w, h))
        var track = -1
        var samples = 0
        var ptsUs = 0L
        var deadline = System.nanoTime() + STALL_NS

        fun drain(flush: Boolean) {
            while (true) {
                check(System.nanoTime() - deadline < 0) { "MP4 encoder stalled while draining video" }
                val index = codec.dequeueOutputBuffer(info, if (flush) WAIT_US else 0L)
                when {
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!flush) return
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        check(track == -1) { "MP4 format changed during export" }
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                    }
                    index >= 0 -> {
                        try {
                            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                                check(track >= 0) { "Missing MP4 output format" }
                                val packet = checkNotNull(codec.getOutputBuffer(index))
                                packet.position(info.offset)
                                packet.limit(info.offset + info.size)
                                muxer.writeSampleData(track, packet, info)
                                samples++
                            }
                        } finally {
                            codec.releaseOutputBuffer(index, false)
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            check(flush) { "MP4 ended early" }
                            return
                        }
                    }
                }
            }
        }

        fun input(): Int {
            deadline = System.nanoTime() + STALL_NS
            while (true) {
                val index = codec.dequeueInputBuffer(WAIT_US)
                if (index >= 0) return index
                // Backpressure is not permission to skip a frame, including the EOS marker.
                drain(false)
            }
        }

        plan.frames.forEachIndexed { index, frame ->
            YuvConverter.convert(render(frame.frameIndex), w, h, layout, yuv,
                backgroundArgb = WHITE_MATTE, sourceWidth = plan.widthPx, sourceHeight = plan.heightPx)
            val slot = input()
            if (target.color == FLEXIBLE) {
                // Flexible YUV does not guarantee tightly packed I420.
                val planes = checkNotNull(codec.getInputImage(slot)) { "MP4 image planes unavailable" }.planes
                check(planes.size == 3) { "Unsupported MP4 image layout" }
                for (i in planes.indices) {
                    val p = planes[i]
                    val offset = if (i == 0) 0 else w * h + (i - 1) * (w * h / 4)
                    copyPlane(yuv, offset, if (i == 0) w else w / 2, if (i == 0) h else h / 2,
                        p.buffer, p.rowStride, p.pixelStride)
                }
            } else {
                val buffer = checkNotNull(codec.getInputBuffer(slot)) { "MP4 input unavailable" }
                buffer.clear()
                check(buffer.remaining() >= yuv.size) { "MP4 buffer too small for ${w}×$h" }
                buffer.put(yuv)
            }
            codec.queueInputBuffer(slot, 0, yuv.size, ptsUs, 0)
            ptsUs += frame.durationMs * 1000L
            drain(false)
            progress?.onProgress(index + 1, plan.frameCount)
        }
        codec.queueInputBuffer(input(), 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        drain(true)
        check(track >= 0 && samples == plan.frameCount) { "Incomplete MP4 ($samples of ${plan.frameCount} frames)" }
        // MPEG-4 otherwise guesses the last sample duration from the preceding sample.
        info.set(0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        muxer.writeSampleData(track, ByteBuffer.allocateDirect(1), info)
    }

    private companion object {
        const val PLANAR = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
        const val SEMI_PLANAR = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
        const val FLEXIBLE = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
        const val WHITE_MATTE = -1
        const val WAIT_US = 10_000L
        const val STALL_NS = 5_000_000_000L

        fun defaultBitRate(plan: ExportPlan): Int =
            (plan.widthPx.toDouble() * plan.heightPx * plan.fps * 0.18).toLong()
                .coerceIn(2_000_000L, 24_000_000L).toInt()
    }
}

internal fun copyPlane(
    src: ByteArray, offset: Int, w: Int, h: Int, dst: ByteBuffer, rowStride: Int, pixelStride: Int,
) {
    val base = dst.position()
    require(w > 0 && h > 0 && offset >= 0 && w.toLong() * h + offset <= src.size)
    require(pixelStride > 0 && rowStride > (w - 1L) * pixelStride &&
        (h - 1L) * rowStride + (w - 1L) * pixelStride < dst.remaining()) { "Unsupported MP4 plane strides" }
    for (y in 0 until h) {
        val start = base + y * rowStride
        if (pixelStride == 1) {
            dst.position(start)
            dst.put(src, offset + y * w, w)
        } else {
            for (x in 0 until w) dst.put(start + x * pixelStride, src[offset + y * w + x])
        }
    }
}
