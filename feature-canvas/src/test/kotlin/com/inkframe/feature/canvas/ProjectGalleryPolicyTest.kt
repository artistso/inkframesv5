package com.inkframe.feature.canvas

import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectGalleryPolicyTest {

    @Test
    fun fileNameSanitizesUnsafeCharacters() {
        assertEquals("my_project_1.inkframe", ProjectGalleryPolicy.fileNameForId("my/project:1"))
    }

    @Test
    fun duplicateNameAvoidsCollisionsDeterministically() {
        val existing = setOf("Sketch", "Sketch Copy", "Sketch Copy 2")
        assertEquals("Sketch Copy 3", ProjectGalleryPolicy.duplicateName("Sketch", existing))
    }

    @Test
    fun sortEntriesOrdersNewestFirstThenAlphabetical() {
        val older = GalleryProjectEntry("1", "1.inkframe", "Zeta", 1024, 768, 12, 4, 1000L, 2048L)
        val newerB = GalleryProjectEntry("2", "2.inkframe", "Beta", 1024, 768, 12, 4, 2000L, 2048L)
        val newerA = GalleryProjectEntry("3", "3.inkframe", "Alpha", 1024, 768, 12, 4, 2000L, 2048L)

        val sorted = ProjectGalleryPolicy.sortEntries(listOf(older, newerB, newerA))
        assertEquals(listOf("Alpha", "Beta", "Zeta"), sorted.map { it.name })
    }
}
