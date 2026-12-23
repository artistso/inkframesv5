package com.inkframe.feature.canvas

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import com.inkframe.core.common.video.YuvConverter
import com.inkframe.core.model.ExportPlanner.ExportPlan
import java.io.File
import java.io.FileDescriptor
import java.nio.ByteBuffer

/**
 * Encodes an [ExportPlan] to an H.264 **.mp4** using `MediaCodec` (hardware where
 * available) + `MediaMuxer`. Frames arrive as top-down ARGB and are converted to YUV
 * 4:2:0 by the pure [YuvConverter]; the encoder's actual colour-format preference (I420
 * vs NV12) is detected and matched.
 *
 * Timing: a held frame is submitted once per exposure tick, so the video has a constant
 * frame rate with exact timestamps. That also gives the last frame its full hold, which a
 * single sample cannot express, and repeated identical frames compress to almost nothing.
 * Pixels are rendered and converted only once per authored frame. Dimensions are forced
 * even (a YUV 4:2:0 requirement) by cropping one pixel if needed.
 *
 * Must run off the main thread (callers route it through the GL/engine thread, which also
 * supplies frame pixels via `renderFrameToArgb`).
 */
// The COLOR_FormatYUV420* constants are marked @Deprecated by Android but remain the
// correct (and only) values to request planar/semi-planar input from MediaCodec — there
// is no replacement, so the deprecation is suppressed here intentionally.
@Suppress("DEPRECATION")
class Mp4Encoder private constructor(
    private val plan: ExportPlan,
    private val muxerFactory: () -> MediaMuxer,
    private val bitRate: Int,
) {
    /** File-path target (private app storage). */
    constructor(plan: ExportPlan, outFile: File, bitRate: Int = defaultBitRate(plan)) : this(
        plan = plan,
        muxerFactory = { MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4) },
        bitRate = bitRate,
    )

    /**
     * SAF target: a [FileDescriptor] obtained from a `content://` Uri. MediaMuxer requires
     * a *seekable* fd, which `ContentResolver.openFileDescriptor(uri, "rw")` provides
     * (mode "w" alone is not seekable on all providers).
     */
    constructor(plan: ExportPlan, fd: FileDescriptor, bitRate: Int = defaultBitRate(plan)) : this(
        plan = plan,
        muxerFactory = { MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4) },
        bitRate = bitRate,
    )

    fun interface Progress { fun onProgress(done: Int, total: Int) }

    private val width = plan.widthPx and 1.inv()   // force even
    private val height = plan.heightPx and 1.inv()

    /**
     * Renders & encodes the whole plan. [frameRenderer] maps a timeline frame index to
     * top-down ARGB pixels (already canvas-sized; cropped to even dims here).
     */
    fun encode(frameRenderer: (frameIndex: Int) -> IntArray, progress: Progress? = null) {
        require(width >= 2 && height >= 2) { "Canvas too small for video: ${width}x$height" }

        val mime = MediaFormat.MIMETYPE_VIDEO_AVC
        val codecName = selectEncoder(mime) ?: error("No H.264 encoder available on this device")
        val codec = MediaCodec.createByCodecName(codecName)

        val colorFormat = selectColorFormat(codec.codecInfo, mime)
        val layout = when (colorFormat) {
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar -> YuvConverter.Layout.NV12
            else -> YuvConverter.Layout.I420 // Planar (and flexible) -> I420
        }

        val format = MediaFormat.createVideoFormat(mime, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_FRAME_RATE, plan.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            // Describe the YUV that YuvConverter writes. Without this, players guess BT.709 for
            // HD sizes and show shifted colours.
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT601_NTSC)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        }

        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        val yuv = ByteArray(YuvConverter.bufferSize(width, height))
        val output = Output(codec, muxerFactory())
        var tick = 0L
        try {
            plan.frames.forEachIndexed { index, pf ->
                val argb = cropToEven(frameRenderer(pf.frameIndex))
                YuvConverter.convert(argb, width, height, layout, yuv, plan.paperArgb)
                repeat(pf.exposureTicks) {
                    submit(codec, output, yuv, tickToUs(tick), flags = 0)
                    tick++
                    output.drainReady()
                }
                progress?.onProgress(index + 1, plan.frameCount)
            }
            submit(codec, output, NO_BYTES, tickToUs(tick), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            output.drainToEnd()
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            output.close()
        }
    }

    private fun tickToUs(tick: Long): Long = tick * 1_000_000L / plan.fps

    /**
     * Queues one input buffer. When the encoder has no free buffer it is waiting for its
     * output to be collected, so drain and retry. Giving up would silently drop the frame.
     */
    private fun submit(codec: MediaCodec, output: Output, data: ByteArray, ptsUs: Long, flags: Int) {
        val deadline = System.nanoTime() + STALL_TIMEOUT_NS
        while (true) {
            val index = codec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
            if (index >= 0) {
                val buffer: ByteBuffer = checkNotNull(codec.getInputBuffer(index)) { "Encoder returned no input buffer" }
                buffer.clear()
                buffer.put(data)
                codec.queueInputBuffer(index, 0, data.size, ptsUs, flags)
                return
            }
            output.drainReady()
            check(System.nanoTime() < deadline) { "Video encoder stopped accepting frames" }
        }
    }

    /** Moves encoded samples from the codec into the muxer. */
    private class Output(private val codec: MediaCodec, private val muxer: MediaMuxer) {
        private val info = MediaCodec.BufferInfo()
        private var track = -1

        /** Collects whatever is available now. */
        fun drainReady() {
            while (true) if (drainOne(0L) != Drained.MORE) return
        }

        /** Collects everything up to the end-of-stream marker. */
        fun drainToEnd() {
            var deadline = System.nanoTime() + STALL_TIMEOUT_NS
            while (true) {
                when (drainOne(DEQUEUE_TIMEOUT_US)) {
                    Drained.END -> return
                    Drained.MORE -> deadline = System.nanoTime() + STALL_TIMEOUT_NS
                    Drained.NOTHING -> check(System.nanoTime() < deadline) { "Video encoder did not finish" }
                }
            }
        }

        private fun drainOne(timeoutUs: Long): Drained {
            val index = codec.dequeueOutputBuffer(info, timeoutUs)
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return Drained.NOTHING
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(codec.outputFormat)
                muxer.start()
            } else if (index >= 0) {
                val encoded = codec.getOutputBuffer(index)
                val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                if (encoded != null && info.size > 0 && !isConfig) {
                    encoded.position(info.offset)
                    encoded.limit(info.offset + info.size)
                    muxer.writeSampleData(track, encoded, info)
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return Drained.END
            }
            return Drained.MORE
        }

        fun close() {
            if (track >= 0) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private enum class Drained { NOTHING, MORE, END }

    /** Crops a canvas-sized ARGB frame down to the even [width]×[height] if needed. */
    private fun cropToEven(src: IntArray): IntArray {
        if (width == plan.widthPx && height == plan.heightPx) return src
        val out = IntArray(width * height)
        for (y in 0 until height) {
            System.arraycopy(src, y * plan.widthPx, out, y * width, width)
        }
        return out
    }

    private fun selectEncoder(mime: String): String? {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        return list.codecInfos.firstOrNull { it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, true) } }?.name
    }

    private fun selectColorFormat(info: MediaCodecInfo, mime: String): Int {
        val caps = info.getCapabilitiesForType(mime)
        val preferred = intArrayOf(
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
        )
        for (want in preferred) {
            if (caps.colorFormats.any { it == want }) return want
        }
        // Fall back to the first format the encoder reports.
        return caps.colorFormats.firstOrNull() ?: MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
    }

    private companion object {
        const val DEQUEUE_TIMEOUT_US = 10_000L
        const val STALL_TIMEOUT_NS = 10_000_000_000L
        val NO_BYTES = ByteArray(0)

        /** ~0.18 bits/pixel/frame, clamped to a sensible range. */
        fun defaultBitRate(plan: ExportPlan): Int {
            val bpp = 0.18
            val raw = (plan.widthPx.toLong() * plan.heightPx * plan.fps * bpp).toLong()
            return raw.coerceIn(2_000_000L, 24_000_000L).toInt()
        }
    }
}
