package com.inkframe.feature.canvas

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class RecoveryArchiveGuardTest {
    @Test fun failedRestoreSurvivesControllerRecreationAndLaterAutosaves() {
        val dir = Files.createTempDirectory("inkframe-recovery-test").toFile()
        try {
            val source = dir.resolve("current.inkframe")
            val original = byteArrayOf(0, 42, -1)
            source.writeBytes(original)
            RecoveryArchiveGuard(source).requirePreservation()
            RecoveryArchiveGuard(source).preserveBeforeWrite()
            source.writeText("replacement")
            RecoveryArchiveGuard(source).preserveBeforeWrite()
            source.writeText("next autosave")
            val copies = dir.listFiles()!!.filter { it.name.startsWith("original-") }
            assertEquals(1, copies.size)
            assertArrayEquals(original, copies.single().readBytes())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun successfulLosslessRestoreDoesNotRequireAnotherCopy() {
        val dir = Files.createTempDirectory("inkframe-recovery-test").toFile()
        try {
            val source = dir.resolve("current.inkframe").apply { writeText("valid") }
            RecoveryArchiveGuard(source).requirePreservation()
            RecoveryArchiveGuard(source).releasePreservation()
            RecoveryArchiveGuard(source).preserveBeforeWrite()
            assertEquals(listOf("current.inkframe"), dir.list()!!.toList())
        } finally {
            dir.deleteRecursively()
        }
    }
}
