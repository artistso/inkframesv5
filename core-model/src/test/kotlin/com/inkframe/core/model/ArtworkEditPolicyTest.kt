package com.inkframe.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkEditPolicyTest {
    private fun scene(
        inkLocked: Boolean = false,
        shadowLocked: Boolean = false,
        frames: Int = 3,
    ) = Scene(
        id = "scene",
        name = "Scene",
        frameCount = frames,
        holds = List(frames) { 1 },
        layers = listOf(
            Layer(
                id = "ink",
                name = "Ink",
                locked = inkLocked,
                cels = mapOf(0 to Cel(surfaceId = 10L), 1 to Cel(surfaceId = 11L)),
            ),
            Layer(
                id = "shadow",
                name = "Shadow",
                locked = shadowLocked,
                cels = mapOf(0 to Cel(surfaceId = 20L)),
            ),
        ),
    )

    @Test
    fun clearAndCutRequireConfirmationWhenACelExists() {
        val current = scene()
        assertTrue(
            ArtworkEditPolicy.decide(ArtworkEdit.CLEAR_CEL, current, "ink", 0, canPaste = false)
                is ArtworkEditDecision.Confirm,
        )
        assertTrue(
            ArtworkEditPolicy.decide(ArtworkEdit.CUT_CEL, current, "ink", 0, canPaste = false)
                is ArtworkEditDecision.Confirm,
        )
        assertTrue(
            ArtworkEditPolicy.decide(ArtworkEdit.CLEAR_CEL, current, "ink", 2, canPaste = false)
                is ArtworkEditDecision.Blocked,
        )
    }

    @Test
    fun pasteAndDuplicateAskBeforeOverwritingAnAuthoredCel() {
        val current = scene()
        assertTrue(
            ArtworkEditPolicy.decide(ArtworkEdit.PASTE_CEL, current, "ink", 0, canPaste = true)
                is ArtworkEditDecision.Confirm,
        )
        assertEquals(
            ArtworkEditDecision.Ready,
            ArtworkEditPolicy.decide(ArtworkEdit.PASTE_CEL, current, "ink", 2, canPaste = true),
        )
        assertTrue(
            ArtworkEditPolicy.decide(ArtworkEdit.DUPLICATE_CEL, current, "ink", 0, canPaste = false)
                is ArtworkEditDecision.Confirm,
        )
        assertEquals(
            ArtworkEditDecision.Ready,
            ArtworkEditPolicy.decide(ArtworkEdit.DUPLICATE_CEL, current, "ink", 1, canPaste = false),
        )
    }

    @Test
    fun lockedLayerBlocksCelEditsAndFrameDelete() {
        val lockedInk = scene(inkLocked = true)
        assertTrue(
            ArtworkEditPolicy.decide(ArtworkEdit.CLEAR_CEL, lockedInk, "ink", 0, canPaste = true)
                is ArtworkEditDecision.Blocked,
        )
        val lockedShadow = scene(shadowLocked = true)
        val frameDelete = ArtworkEditPolicy.decide(
            ArtworkEdit.DELETE_FRAME,
            lockedShadow,
            "ink",
            0,
            canPaste = false,
        )
        assertTrue(frameDelete is ArtworkEditDecision.Blocked)
        assertEquals(
            "Unlock Shadow before deleting this frame.",
            (frameDelete as ArtworkEditDecision.Blocked).reason,
        )
    }

    @Test
    fun deleteLayerAndMergeRequireConfirmation() {
        val current = scene()
        assertTrue(
            ArtworkEditPolicy.decide(ArtworkEdit.DELETE_LAYER, current, "shadow", 0, canPaste = false)
                is ArtworkEditDecision.Confirm,
        )
        assertTrue(
            ArtworkEditPolicy.decide(ArtworkEdit.MERGE_LAYER, current, "shadow", 0, canPaste = false)
                is ArtworkEditDecision.Confirm,
        )
        assertTrue(
            ArtworkEditPolicy.decide(ArtworkEdit.MERGE_LAYER, current, "ink", 0, canPaste = false)
                is ArtworkEditDecision.Blocked,
        )
    }
}
