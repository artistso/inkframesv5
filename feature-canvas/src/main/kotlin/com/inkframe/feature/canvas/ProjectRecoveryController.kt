package com.inkframe.feature.canvas

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.inkframe.core.common.DebounceDeadline
import com.inkframe.core.model.Project
import com.inkframe.core.model.ProjectPackage
import java.io.File
import java.io.FileInputStream

/**
 * Owns the single local crash-recovery archive for the active native project.
 *
 * Saves wait for a short pause in drawing, but never longer than [AUTOSAVE_MAX_WAIT_MS] after
 * the first unsaved edit, so nonstop drawing is still protected. They are serialized through [CanvasView]'s GL queue,
 * and committed atomically. At most one follow-up save is retained while a write is in flight,
 * preventing an unbounded backlog on large animation documents.
 */
internal class ProjectRecoveryController(
    context: Context,
    private val projectProvider: () -> Project,
    private val shouldRestore: () -> Boolean,
    private val onRestored: (Project) -> Unit,
    private val onStatus: (String) -> Unit,
    private val onProblem: (String) -> Unit,
) {
    private val app = context.applicationContext
    private val recoveryDirectory = File(context.applicationContext.filesDir, "recovery")
    private val archive = RecoveryArchive(recoveryDirectory)
    private val recoveryFile = archive.current
    private val handler = Handler(Looper.getMainLooper())
    private val saveRunnable = Runnable { saveNow() }

    private val deadline = DebounceDeadline(AUTOSAVE_DELAY_MS, AUTOSAVE_MAX_WAIT_MS)

    private var canvas: CanvasView? = null
    private var restoreInFlight = false
    private var saveInFlight = false
    private var saveAgain = false

    fun attach(view: CanvasView) {
        canvas = view
        if (shouldRestore()) restoreIfPresent(view)
    }

    fun schedule() {
        if (canvas == null) return
        if (restoreInFlight) {
            saveAgain = true
            return
        }
        handler.removeCallbacks(saveRunnable)
        handler.postDelayed(saveRunnable, deadline.request(SystemClock.uptimeMillis()))
    }

    fun saveNow() {
        handler.removeCallbacks(saveRunnable)
        val view = canvas ?: return
        if (restoreInFlight || saveInFlight) {
            saveAgain = true
            return
        }

        deadline.served()
        saveInFlight = true
        val snapshot = projectProvider()
        archive.retainCurrentAsPrevious()
        view.saveProjectAtomically(snapshot, recoveryFile) { result ->
            view.post {
                saveInFlight = false
                result.exceptionOrNull()?.let { error ->
                    onProblem("AUTOSAVE FAILED · ${error.message ?: "UNKNOWN ERROR"}")
                }
                if (saveAgain) {
                    saveAgain = false
                    saveNow()
                }
            }
        }
    }

    fun close() {
        handler.removeCallbacks(saveRunnable)
        canvas = null
    }

    private fun restoreIfPresent(view: CanvasView) {
        if (app.packageName == "com.inkframe.studio.motion" &&
            !archive.current.exists() && !archive.previous.exists() && !archive.invalid.exists() &&
            !app.getSharedPreferences("motion", Context.MODE_PRIVATE).getBoolean("opened", false)) {
            val starter = runCatching { app.assets.open("Orbit.inkframe") }.getOrNull()
            if (starter != null) {
                restoreInFlight = true
                view.loadProjectFrom(starter) { result ->
                    view.post {
                        restoreInFlight = false
                        if (canvas !== view) return@post
                        result.onSuccess { project ->
                            onRestored(project)
                            app.getSharedPreferences("motion", Context.MODE_PRIVATE)
                                .edit().putBoolean("opened", true).apply()
                            view.requestRender()
                        }.onFailure { onProblem("COULD NOT OPEN ORBIT") }
                        saveAgain = false
                        schedule()
                    }
                }
                return
            }
        }
        val source = archive.readable { file ->
            runCatching {
                FileInputStream(file).buffered().use { input ->
                    ProjectPackage.readDocumentOnly(input)
                }
            }.isSuccess
        } ?: return

        val document = runCatching {
            FileInputStream(source).buffered().use { input ->
                ProjectPackage.readDocumentOnly(input)
            }
        }.getOrElse { error ->
            archive.quarantine(source)
            onProblem("IGNORED INVALID RECOVERY · ${error.message ?: "CORRUPT ARCHIVE"}")
            return
        }

        restoreInFlight = true
        onStatus("RESTORING ${document.name.uppercase()}…")
        view.loadProject(source) { result ->
            view.post {
                restoreInFlight = false
                result.fold(
                    onSuccess = { project ->
                        onRestored(project)
                        view.requestRender()
                        onStatus("RECOVERED ${project.name.uppercase()}")
                    },
                    onFailure = { error ->
                        archive.quarantine(source)
                        onProblem("RECOVERY FAILED · ${error.message ?: "UNKNOWN ERROR"}")
                    },
                )
                if (saveAgain) {
                    saveAgain = false
                    saveNow()
                }
            }
        }
    }

    private companion object {
        const val AUTOSAVE_DELAY_MS = 3_000L
        const val AUTOSAVE_MAX_WAIT_MS = 20_000L
    }
}
