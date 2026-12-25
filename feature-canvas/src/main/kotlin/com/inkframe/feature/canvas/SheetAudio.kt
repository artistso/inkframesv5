package com.inkframe.feature.canvas

import android.content.ContentResolver
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One optional user-picked reference track. No URI is retained beyond the dialog. */
internal class SheetAudio {
    var uri by mutableStateOf<Uri?>(null)
        private set
    var label by mutableStateOf("Add audio")
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var seeking = false
    private var requested: Long? = null
    private var ready = false
    private val pause = Runnable { pausePreview() }

    fun choose(next: Uri?) {
        release()
        uri = next
        label = if (next == null) "Add audio" else "Loading…"
    }

    suspend fun prepare(resolver: ContentResolver, source: Uri) {
        val next = MediaPlayer()
        try {
            // Read a descriptor from the system picker, never a network URL.
            withContext(Dispatchers.IO) {
                require(source.scheme == ContentResolver.SCHEME_CONTENT)
                requireNotNull(resolver.openAssetFileDescriptor(source, "r")).use {
                    next.setDataSource(it)
                }
            }
            if (source != uri) {
                next.release()
                return
            }
            player = next
            next.setOnErrorListener { mp, _, _ ->
                if (mp === player) fail()
                true
            }
            next.setOnPreparedListener { mp ->
                if (mp === player) {
                    ready = true
                    label = "Audio on"
                }
            }
            next.setOnSeekCompleteListener { mp ->
                if (mp === player) {
                    seeking = false
                    val target = requested
                    requested = null
                    if (target != null) {
                        preview(target)
                    } else if (playAfterSeek) {
                        playAfterSeek = false
                        try {
                            mp.start()
                            handler.postDelayed(pause, 100L)
                        } catch (_: IllegalStateException) { fail() }
                    }
                }
            }
            next.prepareAsync()
        } catch (cancel: CancellationException) {
            next.release()
            throw cancel
        } catch (_: Exception) {
            if (player !== next) next.release()
            if (source == uri) fail()
        }
    }

    private var playAfterSeek = false

    fun preview(millis: Long) {
        val mp = player ?: return
        if (!ready) return
        pausePreview()
        if (!ready) return
        try {
            if (millis >= mp.duration) {
                label = "Past audio end"
                return
            }
            label = "Audio on"
            if (seeking) {
                // Collapse rapid taps into one pending seek.
                requested = millis
                return
            }
            seeking = true
            playAfterSeek = true
            mp.seekTo(millis, MediaPlayer.SEEK_CLOSEST)
        } catch (_: IllegalStateException) { fail() }
    }

    fun pausePreview() {
        handler.removeCallbacks(pause)
        requested = null
        playAfterSeek = false
        val mp = player ?: return
        try {
            if (ready && mp.isPlaying) mp.pause()
        } catch (_: IllegalStateException) { fail() }
    }

    private fun fail() {
        release()
        label = "Can't play audio"
    }

    fun release() {
        handler.removeCallbacks(pause)
        requested = null
        playAfterSeek = false
        ready = false
        seeking = false
        val old = player
        player = null
        old?.release()
    }
}

@Composable
internal fun rememberSheetAudio(): SheetAudio {
    val audio = remember { SheetAudio() }
    val resolver = LocalContext.current.contentResolver
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(audio.uri) {
        audio.uri?.let { audio.prepare(resolver, it) }
    }
    DisposableEffect(lifecycle, audio) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) audio.pausePreview()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(audio) { onDispose { audio.release() } }
    return audio
}

@Composable
internal fun SheetAudioControls(audio: SheetAudio, palette: BetaPalette) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && uri != audio.uri) audio.choose(uri)
    }
    SheetButton(audio.label, palette) { picker.launch(arrayOf("audio/*")) }
    if (audio.uri != null) SheetButton("Remove audio", palette) { audio.choose(null) }
}
