package com.inkframe.feature.canvas

import android.content.ContentResolver
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.inkframe.core.model.MotionTrack
import com.inkframe.core.model.Scene
import com.inkframe.core.model.VoiceEnvelope
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.*

/** All decoding runs off the UI thread. A seekable picker descriptor is the only input. */
internal object VoiceAnalysis {
    suspend fun analyze(resolver: ContentResolver, uri: Uri, scene: Scene, fps: Int, track: MotionTrack) =
        withContext(Dispatchers.IO) {
            require(uri.scheme == ContentResolver.SCHEME_CONTENT)
            val extractor = MediaExtractor()
            try {
                requireNotNull(resolver.openAssetFileDescriptor(uri, "r")).use { extractor.setDataSource(it) }
                val index = (0 until extractor.trackCount).first {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                }
                extractor.selectTrack(index)
                val input = extractor.getTrackFormat(index)
                val mime = requireNotNull(input.getString(MediaFormat.KEY_MIME))
                val origin = extractor.sampleTime.coerceAtLeast(0)
                val end = scene.holds.sumOf { it.toLong() } * 1_000_000L / fps
                val envelope = VoiceEnvelope(scene, fps)
                var samples = 0L
                fun consume(data: ByteBuffer, format: MediaFormat, pts: Long) {
                    val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    } else AudioFormat.ENCODING_PCM_16BIT
                    require(channels in 1..32 && rate > 0)
                    require(encoding == AudioFormat.ENCODING_PCM_16BIT || encoding == AudioFormat.ENCODING_PCM_FLOAT)
                    val floating = encoding == AudioFormat.ENCODING_PCM_FLOAT
                    val stride = channels * (if (floating) 4 else 2)
                    data.order(ByteOrder.LITTLE_ENDIAN)
                    var i = 0L
                    while (data.remaining() >= stride) {
                        val time = pts - origin + i++ * 1_000_000L / rate
                        if (time >= end) break
                        repeat(channels) {
                            envelope.add(time, if (floating) data.float else data.short / 32768f)
                        }
                        samples++
                    }
                }
                if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
                    val buffer = ByteBuffer.allocateDirect(1024 * 1024)
                    while (extractor.sampleTime >= 0 && extractor.sampleTime - origin < end) {
                        ensureActive()
                        buffer.clear()
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) break
                        buffer.position(0)
                        buffer.limit(size)
                        consume(buffer, input, extractor.sampleTime)
                        if (!extractor.advance()) break
                    }
                } else {
                    val decoder = MediaCodec.createDecoderByType(mime)
                    try {
                        decoder.configure(input, null, null, 0)
                        decoder.start()
                        val info = MediaCodec.BufferInfo()
                        var sentEnd = false
                        var idle = 0
                        while (true) {
                            ensureActive()
                            check(++idle < 500)
                            val slot = if (sentEnd) -1 else decoder.dequeueInputBuffer(5000)
                            if (slot >= 0) {
                                val pts = extractor.sampleTime
                                val size = if (pts < 0 || pts - origin >= end) -1 else
                                    extractor.readSampleData(requireNotNull(decoder.getInputBuffer(slot)), 0)
                                sentEnd = size < 0
                                decoder.queueInputBuffer(slot, 0, size.coerceAtLeast(0), pts.coerceAtLeast(0),
                                    if (sentEnd) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                                if (!sentEnd) extractor.advance()
                                idle = 0
                            }
                            val out = decoder.dequeueOutputBuffer(info, 10000)
                            if (out >= 0) {
                                try {
                                    if (info.size > 0) consume(requireNotNull(decoder.getOutputBuffer(out)),
                                        decoder.getOutputFormat(out), info.presentationTimeUs)
                                } finally { decoder.releaseOutputBuffer(out, false) }
                                idle = 0
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                            }
                        }
                    } finally { decoder.release() }
                }
                check(samples > 0)
                envelope.bake(track)
            } finally { extractor.release() }
        }
}

@Composable
internal fun VoiceControls(state: StudioState, audio: SheetAudio, palette: BetaPalette, render: () -> Unit) {
    val uri = audio.uri ?: return
    val resolver = LocalContext.current.contentResolver
    val layer = state.activeLayer
    val scene = state.scene
    val fps = state.project.canvas.fps
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember(uri, layer.id) { mutableStateOf("") }
    var result by remember(uri, layer.id, scene, fps) { mutableStateOf<MotionTrack?>(null) }
    val generated = result
    when {
        layer.locked -> Text("Unlock mouth layer", color = palette.dim, fontSize = 12.sp)
        busy -> Text("Reading voice…", color = palette.dim, fontSize = 12.sp)
        generated != null -> {
            SheetButton("Apply to ${layer.name}", palette) {
                state.editMotion(layer.id, generated, true)
                result = null
                message = "Mouth keys saved"
                render()
            }
            SheetButton("Cancel", palette) { result = null }
        }
        else -> SheetButton("Lip sync · ${layer.name}", palette) {
            busy = true
            message = ""
            scope.launch {
                try {
                    val track = VoiceAnalysis.analyze(resolver, uri, scene, fps, layer.motion)
                    if (audio.uri == uri && state.scene === scene && state.activeLayerId == layer.id &&
                        state.project.canvas.fps == fps) result = track
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    message = "Try a local PCM 16-bit WAV"
                } finally { busy = false }
            }
        }
    }
    if (message.isNotEmpty()) Text(message, color = palette.dim, fontSize = 12.sp)
}
