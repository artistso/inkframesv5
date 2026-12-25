package com.inkframe.feature.canvas

import com.inkframe.core.model.Layer
import com.inkframe.core.model.MotionTrack
import com.inkframe.core.model.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnimationShortcutsTest {
    @Test fun shortcutsSelectUsefulEditableTargets() {
        val blank = Layer("blank", "Sketch")
        val arm = Layer("arm", "Arm")
        val hand = Layer("hand", "Hand", motion = MotionTrack(parent = "arm"))
        val mouth = Layer("voice", "Mouth")
        val scene = Scene(name = "Shot", frameCount = 2, layers = listOf(blank, arm, hand, mouth))
        assertEquals("hand", AnimationTool.JOINTS.initialLayer(scene, "blank"))
        assertEquals("voice", AnimationTool.VOICE.initialLayer(scene, "blank"))
        assertEquals("hand", AnimationTool.MESH.initialLayer(scene, "hand"))
        assertNull(AnimationTool.CAMERA.initialLayer(scene, "hand"))
        assertEquals("blank", AnimationTool.JOINTS.initialLayer(scene.copy(layers = listOf(blank)), "blank"))
    }
}
