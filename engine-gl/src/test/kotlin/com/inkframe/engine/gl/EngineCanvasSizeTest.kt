package com.inkframe.engine.gl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineCanvasSizeTest {

    @Test
    fun startsAtDocumentSizeTheEngineWasCreatedWith() {
        val size = EngineCanvasSize(1024, 768)
        assertEquals(1024, size.width)
        assertEquals(768, size.height)
    }

    @Test
    fun adoptingSameSizeReportsNoResize() {
        val size = EngineCanvasSize(512, 512)
        assertFalse(size.adopt(512, 512))
        assertEquals(512, size.width)
        assertEquals(512, size.height)
    }

    @Test
    fun adoptingDifferentSizeUpdatesAndRequestsRebuild() {
        // Regression: opening a 512x512 Pixel art project while the engine was still
        // allocated for the 1024x768 default canvas must resize the engine.
        val size = EngineCanvasSize(1024, 768)
        assertTrue(size.adopt(512, 512))
        assertEquals(512, size.width)
        assertEquals(512, size.height)

        // Switching back also reports a resize.
        assertTrue(size.adopt(1024, 768))
        assertEquals(1024, size.width)
        assertEquals(768, size.height)
    }

    @Test
    fun adoptingOnlyOneAxisChangedStillResizes() {
        val size = EngineCanvasSize(1024, 768)
        assertTrue(size.adopt(1024, 512))
        assertEquals(1024, size.width)
        assertEquals(512, size.height)
    }

    @Test(expected = IllegalArgumentException::class)
    fun constructionRejectsNonPositiveSize() {
        EngineCanvasSize(0, 512)
    }

    @Test(expected = IllegalArgumentException::class)
    fun adoptRejectsNonPositiveSize() {
        EngineCanvasSize(512, 512).adopt(512, 0)
    }
}
