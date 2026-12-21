package com.inkframe.feature.canvas

import com.inkframe.core.model.InkFrameDefaults
import org.junit.Assert.*
import org.junit.Test

class ArchiveHandoffTest {
    @Test fun cancelledOrRejectedPostCannotPublishLater() {
        for (cancel in listOf(true, false)) {
            val ticket = ArchiveHandoff(null)
            lateinit var posted: () -> Unit
            var touched = false
            val result = runCatching {
                ticket.publish({ task ->
                    posted = task
                    if (cancel) ticket.cancel()
                    cancel
                }) { touched = true }
            }
            assertTrue(result.isFailure)
            posted()
            assertFalse(touched)
        }
    }

    @Test fun acceptedPublicationWinsOverLaterCancellation() {
        val ticket = ArchiveHandoff(null)
        var calls = 0
        ticket.publish({ it(); ticket.cancel(); true }) { calls++ }
        assertEquals(1, calls)
    }

    @Test fun interruptedWaitRejectsDelayedPublication() {
        val ticket = ArchiveHandoff(null)
        lateinit var task: () -> Unit
        var touched = false
        Thread.currentThread().interrupt()
        try {
            assertTrue(runCatching { ticket.publish({ task = it; true }) { touched = true } }.isFailure)
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
        task()
        assertFalse(touched)
    }

    @Test fun lateLayerBindingFailureRollsBackProjectClipboardAndRedo() {
        val state = StudioState()
        state.replaceProject(InkFrameDefaults.newProject())
        val id = state.ensureActiveCel()
        state.copyCel()
        state.setCurrentHold(3)
        assertTrue(state.undoDocumentEdit())
        val before = state.project
        val specs = state.drawSpecsSnapshot
        val clipboard = state.clipboardCel
        val history = state.editHistory
        val broken = object : AbstractList<String>() {
            override val size = 1
            override fun get(index: Int): String = error("Layer metadata failed")
        }
        val error = runCatching {
            state.publishArchive(InkFrameDefaults.newProject().copy(name = "Incoming"), broken)
        }.exceptionOrNull()
        assertEquals("Layer metadata failed", error?.message)
        assertSame(before, state.project)
        assertSame(specs, state.drawSpecsSnapshot)
        assertNotNull(clipboard)
        assertSame(clipboard, state.clipboardCel)
        assertEquals(history, state.editHistory)
        assertTrue(state.redoDocumentEdit())
        assertEquals(3, state.currentHold)
        assertEquals(id, state.activeLayer.cels[0]?.surfaceId)
    }

    @Test fun acceptedProjectStartsNewDocumentHistory() {
        val state = StudioState()
        state.ensureActiveCel()
        state.setCurrentHold(4)
        val project = InkFrameDefaults.newProject().copy(name = "Incoming")
        state.publishArchive(project, null)
        assertEquals(project, state.project)
        assertFalse(state.undoDocumentEdit())
        assertFalse(state.redoDocumentEdit())
        assertTrue(state.drawSpecsSnapshot.isEmpty())
    }
}
