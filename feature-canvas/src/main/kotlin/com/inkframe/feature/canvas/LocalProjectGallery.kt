package com.inkframe.feature.canvas

import android.content.Context
import com.inkframe.core.model.Project
import com.inkframe.core.model.ProjectPackage
import java.io.File
import java.io.FileInputStream
import java.util.UUID

/** Summary metadata for one project stored in the local offline gallery. */
data class GalleryProjectEntry(
    val id: String,
    val fileName: String,
    val name: String,
    val widthPx: Int,
    val heightPx: Int,
    val fps: Int,
    val frameCount: Int,
    val modifiedAtEpochMs: Long,
    val sizeBytes: Long,
)

/** Pure, JVM-testable rules for local gallery file naming, sorting, and duplicate titles. */
internal object ProjectGalleryPolicy {
    fun fileNameForId(id: String): String {
        val safe = id.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { UUID.randomUUID().toString() }
        return "$safe.inkframe"
    }

    fun duplicateName(original: String, existingNames: Set<String>): String {
        val base = original.trim().ifBlank { "Untitled" }
        var candidate = "$base Copy"
        var suffix = 2
        while (candidate in existingNames) {
            candidate = "$base Copy $suffix"
            suffix += 1
        }
        return candidate
    }

    fun sortEntries(entries: List<GalleryProjectEntry>): List<GalleryProjectEntry> =
        entries.sortedWith(
            compareByDescending<GalleryProjectEntry> { it.modifiedAtEpochMs }
                .thenBy { it.name.lowercase() },
        )
}

/**
 * Offline multi-project gallery stored inside app-private storage (`filesDir/gallery`).
 * Each project is a standard `.inkframe` archive written atomically via [CanvasView].
 */
internal class LocalProjectGallery(context: Context) {
    private val directory = File(context.applicationContext.filesDir, "gallery")

    fun listEntries(): List<GalleryProjectEntry> {
        if (!directory.isDirectory) return emptyList()
        val files = directory.listFiles { file ->
            file.isFile && file.name.endsWith(".inkframe") && file.length() > 0L
        } ?: return emptyList()

        val entries = files.mapNotNull { file ->
            runCatching {
                val doc = FileInputStream(file).buffered().use { ProjectPackage.readDocumentOnly(it) }
                GalleryProjectEntry(
                    id = doc.id,
                    fileName = file.name,
                    name = doc.name,
                    widthPx = doc.canvas.widthPx,
                    heightPx = doc.canvas.heightPx,
                    fps = doc.canvas.fps,
                    frameCount = doc.activeScene?.frameCount ?: 1,
                    modifiedAtEpochMs = maxOf(doc.modifiedAtEpochMs, file.lastModified()),
                    sizeBytes = file.length(),
                )
            }.getOrNull()
        }
        return ProjectGalleryPolicy.sortEntries(entries)
    }

    fun fileFor(entry: GalleryProjectEntry): File = File(directory, entry.fileName)

    fun saveProject(project: Project, view: CanvasView, onResult: (Result<GalleryProjectEntry>) -> Unit) {
        directory.mkdirs()
        val target = File(directory, ProjectGalleryPolicy.fileNameForId(project.id))
        view.saveProjectAtomically(project, target) { result ->
            onResult(
                result.map {
                    GalleryProjectEntry(
                        id = project.id,
                        fileName = target.name,
                        name = project.name,
                        widthPx = project.canvas.widthPx,
                        heightPx = project.canvas.heightPx,
                        fps = project.canvas.fps,
                        frameCount = project.activeScene?.frameCount ?: 1,
                        modifiedAtEpochMs = project.modifiedAtEpochMs,
                        sizeBytes = target.length(),
                    )
                },
            )
        }
    }

    fun loadEntry(entry: GalleryProjectEntry, view: CanvasView, onResult: (Result<Project>) -> Unit) {
        val file = fileFor(entry)
        if (!file.isFile) {
            onResult(Result.failure(IllegalStateException("Project file missing")))
            return
        }
        view.loadProject(file, onResult)
    }

    fun duplicateEntry(entry: GalleryProjectEntry): Result<GalleryProjectEntry> = runCatching {
        val source = fileFor(entry)
        require(source.isFile) { "Project file missing" }
        val existingNames = listEntries().map { it.name }.toSet()
        val newId = UUID.randomUUID().toString()
        val target = File(directory, ProjectGalleryPolicy.fileNameForId(newId))
        source.copyTo(target, overwrite = true)
        val newName = ProjectGalleryPolicy.duplicateName(entry.name, existingNames)
        val now = System.currentTimeMillis()
        target.setLastModified(now)
        entry.copy(
            id = newId,
            fileName = target.name,
            name = newName,
            modifiedAtEpochMs = now,
            sizeBytes = target.length(),
        )
    }

    fun deleteEntry(entry: GalleryProjectEntry): Boolean = fileFor(entry).delete()
}
