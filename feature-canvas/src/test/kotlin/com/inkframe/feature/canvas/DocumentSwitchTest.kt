package com.inkframe.feature.canvas

import com.inkframe.core.model.*
import org.junit.Assert.*
import org.junit.Test

class DocumentSwitchTest {
    private val a = Project(name = "A", canvas = CanvasSpec(512, 512), scenes = listOf(
        Scene(name = "scene", frameCount = 1, layers = listOf(
            Layer(name = "layer", cels = mapOf(0 to Cel(surfaceId = 10L))),
        )),
    ))
    private var model = a
    private var activation = Any()
    private val gate = DocumentSwitch({ model }, { activation })

    @Test fun queuedAutosavesCannotUseOtherDocumentsPixels() {
        val b = a.copy(name = "B") // Even the project ID and surface IDs overlap.
        val opened = mutableListOf<String>()
        fun save(snapshot: Project): () -> Boolean {
            val ticket = gate.capture(snapshot)
            return {
                runCatching {
                    gate.execute(ticket) { opened.add(snapshot.name) }
                }.isSuccess
            }
        }
        val queuedBefore = save(a)
        assertTrue(gate.begin())
        assertFalse(gate.begin())
        val queuedDuring = save(a)
        // B is now on GL, but A is still on the main thread.
        assertFalse(queuedBefore())
        assertFalse(queuedDuring())
        model = b
        activation = Any()
        assertFalse(save(b)())
        gate.finish(true)
        assertFalse(queuedBefore())
        assertFalse(queuedDuring())
        assertFalse(save(a)()) // Cannot associate stale metadata with the new activation.
        assertTrue(opened.isEmpty())
        assertTrue(save(b)())
        assertEquals(listOf("B"), opened)
    }

    @Test fun rejectedLoadKeepsTheSameOwnerAndCreatorInvalidatesIt() {
        val original = gate.capture(a)
        assertTrue(gate.begin())
        gate.finish(false)
        gate.requireCurrent(original)
        activation = Any()
        assertTrue(runCatching { gate.requireCurrent(original) }.isFailure)
        assertNull(gate.capture(a))
    }
}
