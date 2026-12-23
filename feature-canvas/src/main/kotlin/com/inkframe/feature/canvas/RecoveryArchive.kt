package com.inkframe.feature.canvas

import java.io.File

/**
 * Crash-recovery files for the active project.
 *
 * [current] is the latest atomic autosave. Before that file is replaced, a readable copy is
 * kept as [previous], so a corrupt newest archive can still restore the prior generation.
 */
internal class RecoveryArchive(directory: File) {
    val current = File(directory, "current.inkframe")
    val previous = File(directory, "previous.inkframe")
    val invalid = File(directory, "invalid-recovery.inkframe")

    fun retainCurrentAsPrevious() {
        if (!current.isFile || current.length() == 0L) return
        previous.delete()
        current.copyTo(previous, overwrite = true)
    }

    fun quarantine(file: File) {
        if (!file.exists()) return
        invalid.delete()
        if (!file.renameTo(invalid)) {
            file.copyTo(invalid, overwrite = true)
            file.delete()
        }
    }

    fun readable(canRead: (File) -> Boolean): File? {
        if (isReadable(current, canRead)) return current
        if (current.exists()) quarantine(current)
        if (isReadable(previous, canRead)) return previous
        return null
    }

    private fun isReadable(file: File, canRead: (File) -> Boolean): Boolean =
        file.isFile && file.length() > 0L && canRead(file)
}
