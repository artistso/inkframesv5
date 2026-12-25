package com.inkframe.feature.canvas

import com.inkframe.core.model.*
import org.junit.Assert.*
import org.junit.Test

class RigUndoTest {
    @Test fun posingBothJointsCreatesOneUndoStep() {
        val state = StudioState()
        val a = Layer(id = "a", name = "Arm", motion = MotionTrack(pivotX = 0.25f))
        val b = Layer(id = "b", name = "Wrist", motion = MotionTrack(parent = "a"))
        val original = Scene(name = "Rig", frameCount = 1, layers = listOf(a, b))
        state.replaceProject(Project(name = "Rig", canvas = CanvasSpec(800, 400), scenes = listOf(original)))
        assertTrue(state.poseJoint("b", .75f, .5f, .5f, 1f, false))
        assertTrue(state.scene.layers.all { it.motion.keys.size == 1 })
        assertTrue(state.undoStructuralFallback())
        assertEquals(original, state.scene)
        assertTrue(state.redoStructuralFallback())
        assertTrue(state.scene.layers.all { it.motion.keys.size == 1 })
    }
}
