package com.inkframe.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentEditHistoryTest {
    @Test
    fun boundedHistoryTraversesInOrderAndDropsOnlyOldest() {
        val history = DocumentEditHistory<Int>(capacity = 3)
        for (i in 0..4) history.record("Edit $i", i, i + 1)
        assertEquals(listOf("Edit 4", "Edit 3", "Edit 2"), history.summary.undoLabels)
        assertEquals(4, history.undo()!!.before)
        assertEquals(3, history.undo()!!.before)
        assertEquals(2, history.undo()!!.before)
        assertNull(history.undo())
        assertEquals(listOf("Edit 2", "Edit 3", "Edit 4"), history.summary.redoLabels)
        assertEquals(3, history.redo()!!.after)
        assertEquals(4, history.redo()!!.after)
        assertEquals(5, history.redo()!!.after)
        assertNull(history.redo())
    }

    @Test
    fun noopDoesNotEraseRedoButNewBranchDoes() {
        val history = DocumentEditHistory<Int>()
        history.record("First", 0, 1)
        history.undo()
        assertFalse(history.record("No-op", 0, 0))
        assertTrue(history.summary.canRedo)
        history.record("Branch", 0, 2)
        assertFalse(history.summary.canRedo)
        assertEquals(listOf("Branch"), history.summary.undoLabels)
    }

    @Test
    fun identityGroupedSliderChangesUndoAsOneAndRoundTripVanishes() {
        val history = DocumentEditHistory<Int>()
        val gesture = Any()
        history.record("Opacity", 100, 90, gesture)
        history.record("Opacity", 90, 75, gesture)
        history.record("Opacity", 75, 50, gesture)
        assertEquals(listOf("Opacity"), history.summary.undoLabels)
        assertEquals(100, history.undo()!!.before)
        assertEquals(50, history.redo()!!.after)
        val second = Any()
        history.record("Opacity", 50, 20, second)
        history.record("Opacity", 20, 50, second)
        assertEquals(listOf("Opacity"), history.summary.undoLabels)
    }

    @Test
    fun pixelBranchAndProjectResetDropRedoAndHistory() {
        val history = DocumentEditHistory<Int>()
        history.record("One", 0, 1)
        history.record("Two", 1, 2)
        history.undo()
        assertTrue(history.discardRedo())
        assertFalse(history.discardRedo())
        assertEquals(listOf("One"), history.summary.undoLabels)
        history.clear()
        assertFalse(history.summary.canUndo)
        assertFalse(history.summary.canRedo)
    }
}
