package com.inkframe.feature.canvas

import com.inkframe.core.model.ProjectPackage
import com.inkframe.core.model.importing.ArchiveSniffer
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID
import java.util.zip.ZipFile

/** Private recovery storage only. Gallery and SAF files never rotate. */
internal class RecoveryGenerations(private val directory: File) {
    val current = File(directory, "current.inkframe")
    val previous = File(directory, "previous.inkframe")
    private var protectPrevious = false
    private var inspected = false

    /** Check metadata and directory entries without decoding every PNG twice at startup.
     * Full decode and publication remain with the normal staged archive loader. */
    private fun inspect(file: File) {
        ZipFile(file).use { zip ->
            val manifest = zip.getEntry("cel-images.txt")
            check(manifest != null || zip.getEntry("inkframe-format-2") == null) { "Missing image manifest" }
            if (manifest != null) {
                val ids = zip.getInputStream(manifest).use { ArchiveSniffer.readBounded(it) }.decodeToString()
                if (ids.isNotEmpty()) ids.lineSequence().forEach { id ->
                    check(zip.getEntry("${ProjectPackage.CELS_DIR}${id.toLong()}.png") != null) { "Missing cel image" }
                }
            }
        }
        file.inputStream().buffered().use { ProjectPackage.readDocumentOnly(it) }
    }

    fun choose(): File = synchronized(lock) {
        try {
            inspect(current)
            inspected = true
            current
        } catch (failure: Exception) {
            protectPrevious = true
            if (!previous.isFile) throw failure
            inspect(previous)
            previous
        }
    }

    /** A device/GL failure is not evidence that an archive is corrupt. Keep both files. */
    fun protectAfterFailure() = synchronized(lock) { protectPrevious = true }

    fun write(encode: (OutputStream) -> Unit) = synchronized(lock) {
        check(directory.isDirectory || directory.mkdirs()) { "Recovery storage unavailable" }
        val stage = File.createTempFile("pending-", ".inkframe", directory)
        try {
            FileOutputStream(stage).use { raw ->
                val out = raw.buffered()
                encode(out)
                out.flush()
                raw.fd.sync()
            }
            if (current.exists()) {
                if (!inspected && !protectPrevious && previous.isFile) {
                    // A recreated controller can write without owning the startup restore.
                    try { inspect(current) } catch (_: Exception) { protectPrevious = true }
                }
                val target = if (protectPrevious && previous.isFile) File(directory, "unrestored-${UUID.randomUUID()}.inkframe")
                    else previous
                Files.move(current.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            }
            // If interrupted between moves the last good generation is still readable.
            Files.move(stage.toPath(), current.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            protectPrevious = false
            inspected = true
        } finally {
            stage.delete()
        }
        Unit
    }

    private companion object { val lock = Any() }
}
