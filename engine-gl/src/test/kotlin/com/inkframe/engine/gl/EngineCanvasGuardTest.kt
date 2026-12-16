package com.inkframe.engine.gl

import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class EngineCanvasGuardTest {

    @Test
    fun matchingCanvasSizePasses() {
        EngineCanvasGuard.requireMatch(
            operation = "SAVE",
            documentWidth = 512,
            documentHeight = 512,
            engineWidth = 512,
            engineHeight = 512,
        )
    }

    @Test
    fun mismatchedCanvasFailsClosedWithBothSizesInMessage() {
        try {
            EngineCanvasGuard.requireMatch(
                operation = "EXPORT",
                documentWidth = 512,
                documentHeight = 512,
                engineWidth = 1024,
                engineHeight = 768,
            )
            fail("Expected a canvas mismatch to fail closed")
        } catch (expected: IllegalStateException) {
            val message = expected.message.orEmpty()
            assertTrue(message.contains("EXPORT"))
            assertTrue(message.contains("512x512"))
            assertTrue(message.contains("1024x768"))
        }
    }

    @Test
    fun singleAxisMismatchAlsoFailsClosed() {
        try {
            EngineCanvasGuard.requireMatch(
                operation = "SAVE",
                documentWidth = 512,
                documentHeight = 512,
                engineWidth = 512,
                engineHeight = 768,
            )
            fail("Expected a single-axis mismatch to fail closed")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("SAVE"))
        }
    }
}
