package com.inkframe.feature.canvas

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Durable, per recovery location; a replacement controller cannot lose this decision. */
internal class RecoveryArchiveGuard(private val source: File) {
    val writeLock: Any get() = lock
    private val marker = File(source.parentFile, ".preserve-current")

    fun requirePreservation() = synchronized(lock) {
        if (!marker.exists()) FileOutputStream(marker).use { it.fd.sync() }
    }

    fun releasePreservation() = synchronized(lock) {
        if (marker.exists()) marker.delete()
        Unit
    }

    fun preserveBeforeWrite() = synchronized(lock) {
        if (marker.exists() && source.isFile) {
            val backup = File(source.parentFile, "original-${UUID.randomUUID()}.inkframe")
            val work = File.createTempFile("original-", ".tmp", source.parentFile)
            try {
                source.inputStream().use { input ->
                    FileOutputStream(work).use { output ->
                        input.copyTo(output)
                        output.fd.sync()
                    }
                }
                Files.move(work.toPath(), backup.toPath(), StandardCopyOption.ATOMIC_MOVE)
                releasePreservation()
            } finally {
                work.delete()
            }
        }
    }

    private companion object {
        val lock = Any()
    }
}
