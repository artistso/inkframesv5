package com.inkframe.feature.canvas

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.inkframe.core.model.Project
import java.io.File

/**
 * Owns two generations of local crash recovery for the active native project.
 *
 * Saves are debounced while the artist is drawing, serialized through [CanvasView]'s GL queue,
 * and committed atomically. At most one follow-up save is retained while a write is in flight,
 * preventing an unbounded backlog on large animation documents.
 */
internal class ProjectRecoveryController(
    context: Context,
    private val projectProvider: () -> Project,
    private val shouldRestore: () -> Boolean,
    private val onStatus: (String) -> Unit,
) {
    private val files = RecoveryGenerations(File(context.applicationContext.filesDir, "recovery"))
    private var lastSaved: Project? = null
    private val handler = Handler(Looper.getMainLooper())
    private val saveRunnable = Runnable { saveNow() }

    private var canvas: CanvasView? = null
    private var restoreInFlight = false
    private var protectedProject: Project? = null
    private var saveInFlight = false
    private var saveAgain = false

    fun attach(view: CanvasView) {
        canvas = view
        if (shouldRestore() && (files.current.exists() || files.previous.exists())) restore(view, false)
    }

    fun schedule(delayMs: Long = AUTOSAVE_DELAY_MS) {
        if (canvas == null) return
        if (restoreInFlight) {
            saveAgain = true
            return
        }
        handler.removeCallbacks(saveRunnable)
        if (delayMs <= 0L) handler.post(saveRunnable) else handler.postDelayed(saveRunnable, delayMs)
    }

    fun saveNow() {
        handler.removeCallbacks(saveRunnable)
        val view = canvas ?: return
        if (restoreInFlight || saveInFlight) {
            saveAgain = true
            return
        }

        val snapshot = projectProvider()
        if (snapshot === protectedProject || snapshot === lastSaved) return
        saveInFlight = true
        view.saveRecovery(snapshot, files) { result ->
            view.post {
                saveInFlight = false
                if (result.isSuccess) lastSaved = snapshot
                result.exceptionOrNull()?.let { error ->
                    onStatus("AUTOSAVE FAILED · ${error.message ?: "UNKNOWN ERROR"}")
                }
                if (saveAgain) {
                    saveAgain = false
                    schedule(0L)
                }
            }
        }
    }

    fun close() {
        handler.removeCallbacks(saveRunnable)
        canvas?.cancelOpen()
        canvas = null
    }

    fun restorePrevious() {
        val view = canvas ?: return onStatus("CANVAS NOT READY")
        when {
            saveInFlight || restoreInFlight -> onStatus("RECOVERY BUSY · TRY AGAIN")
            !files.previous.isFile -> onStatus("NO PREVIOUS AUTOSAVE YET")
            else -> restore(view, true)
        }
    }

    private fun restore(view: CanvasView, manual: Boolean) {
        handler.removeCallbacks(saveRunnable)
        restoreInFlight = true
        onStatus("RESTORING AUTOSAVE…")
        val startup = projectProvider()
        var previous = manual
        // Inspection and the open share a single cancellable ticket on the GL queue.
        view.openArchive(view.beginOpen(), {
            val source = if (manual) files.previous else files.choose()
            previous = source == files.previous
            source.inputStream()
        }, null) { result ->
            if (canvas !== view) return@openArchive
            restoreInFlight = false
            result.fold(
                onSuccess = { project ->
                    protectedProject = null
                    lastSaved = if (manual) null else project
                    val label = if (previous) "RECOVERED PREVIOUS" else "RECOVERED"
                    onStatus("$label · ${project.name}")
                    if (manual) schedule()
                },
                onFailure = { error ->
                    if (!manual) {
                        protectedProject = startup
                        files.protectAfterFailure()
                    } else schedule()
                    onStatus("RECOVERY FAILED · ${error.message ?: "UNKNOWN ERROR"}")
                },
            )
            if (saveAgain) {
                saveAgain = false
                schedule(0L)
            }
        }
    }

    private companion object {
        const val AUTOSAVE_DELAY_MS = 3_000L
    }
}
