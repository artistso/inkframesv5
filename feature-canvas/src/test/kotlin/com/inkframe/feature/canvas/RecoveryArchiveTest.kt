package com.inkframe.feature.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecoveryArchiveTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun readableFallsBackToThePreviousGenerationWhenCurrentIsCorrupt() {
        val archive = RecoveryArchive(folder.root)
        archive.previous.writeText("good-previous")
        archive.current.writeText("corrupt-current")

        val chosen = archive.readable { it.readText() == "good-previous" }

        assertEquals(archive.previous, chosen)
        assertFalse(archive.current.exists())
        assertTrue(archive.invalid.isFile)
        assertEquals("corrupt-current", archive.invalid.readText())
    }

    @Test
    fun retainCurrentAsPreviousKeepsTheLastGoodAutosave() {
        val archive = RecoveryArchive(folder.root)
        archive.current.writeText("generation-1")
        archive.retainCurrentAsPrevious()
        archive.current.writeText("generation-2")

        assertEquals("generation-1", archive.previous.readText())
        assertEquals("generation-2", archive.current.readText())
        assertEquals(archive.current, archive.readable { true })
    }

    @Test
    fun missingArchivesRestoreNothing() {
        val archive = RecoveryArchive(folder.root)
        assertNull(archive.readable { true })
        archive.retainCurrentAsPrevious()
        assertFalse(archive.previous.exists())
    }
}
