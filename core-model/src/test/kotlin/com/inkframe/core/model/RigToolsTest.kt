package com.inkframe.core.model

import org.junit.Assert.*
import org.junit.Test

class RigToolsTest {
    private val spec = CanvasSpec(800, 400)
    private val arm = Layer(id = "a", name = "Arm", motion = MotionTrack(pivotX = .25f))
    private val hand = Layer(id = "h", name = "Hand", motion = MotionTrack(parent = "a"))
    private val scene = Scene(name = "Test", frameCount = 3, layers = listOf(arm, hand), holds = listOf(2, 1, 2))

    @Test fun ikBendsEitherWayAndClampsReach() {
        for (flip in listOf(true, false)) {
            val result = JointSolver.pose(scene, spec, "h", 1, .75f, .5f, .5f, 1f, flip)!!
            val child = result.layers.last()
            val uv = MotionRig.uv(result, spec, child, 1)
            assertEquals(.75f, uv.xx * .5f + uv.tx, 0.0001f)
            assertEquals(.5f, uv.yx * .5f + uv.ty, 0.0001f)
            assertEquals(if (flip) -90f else 90f, child.motion.keys.single().degrees, .001f)
        }
        val far = JointSolver.pose(scene, spec, "h", 0, .75f, .5f, 1f, .5f, false)!!
        assertEquals(0f, far.layers.last().motion.keys.single().degrees, .001f)
        assertNull(JointSolver.pose(scene, spec, "h", 0, .5f, .5f, 1f, .5f, false))
        val locked = scene.copy(layers = listOf(arm.copy(locked = true), hand))
        assertNull(JointSolver.pose(locked, spec, "h", 0, .75f, .5f, 1f, .5f, false))
    }

    @Test fun paintedMaskIsLocalAndSurvivesSaving() {
        val original = WeightGrid.uniform(1f)
        val painted = original.paint(.5f, .5f, .25f, -1f, 2f)
        assertEquals(0f, painted.values[84], 0f)
        assertEquals(1f, original.values[84], 0f)
        assertEquals(1f, painted.values.first(), 0f)
        assertNull(WeightGrid.decode(listOf(Float.NaN)))
        val bent = hand.copy(motion = hand.motion.copy(weights = painted).put(MotionKey(0, x = .2f, jaw = .4f)))
        val shot = scene.copy(layers = listOf(arm, bent))
        val uv = MotionRig.uv(shot, spec, bent, 0)
        assertEquals(MotionUv.Identity, uv.skin!!.base)
        assertEquals(2.5f, uv.yy, .0001f)
        val project = Project(name = "Bent", canvas = spec, scenes = listOf(shot))
        assertEquals(shot, ProjectCodec.fromJsonString(ProjectCodec.toJsonString(project)).activeScene)
    }

    @Test fun voiceRespectsHoldsAndPlaybackBounds() {
        val voice = VoiceEnvelope(scene, 10)
        voice.add(199999L, 0f)
        voice.add(200000L, -.6f)
        voice.add(300000L, 0f)
        voice.add(500000L, 1f)
        val baked = voice.bake(hand.motion)
        assertEquals(listOf(.08f, 1f, .08f), baked.keys.map { it.jaw })
        assertEquals("a", baked.parent)
        val limited = VoiceEnvelope(scene.copy(playbackRange = 1..1), 10)
        assertEquals(listOf(1f, .08f, 1f), limited.bake(hand.motion).keys.map { it.jaw })
    }
}
