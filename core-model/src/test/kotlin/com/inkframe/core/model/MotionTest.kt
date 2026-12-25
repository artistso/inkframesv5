package com.inkframe.core.model

import org.junit.Assert.*
import org.junit.Test

class MotionTest {
    private val canvas = CanvasSpec(800, 400)
    private val start = MotionKey(0, out = 1f / 3f, into = 2f / 3f)
    private val track = MotionTrack(listOf(start, MotionKey(2, x = 1f)))
    private val arm = Layer(id = "arm", name = "Arm", motion = track)
    private val hand = Layer(id = "hand", name = "Hand", motion = MotionTrack(parent = arm.id))
    private val scene = Scene(name = "Puppet", frameCount = 3, layers = listOf(arm, hand),
        holds = listOf(3, 1, 1), camera = track)

    @Test fun timingUsesElapsedTicksAndOutgoingCurve() {
        assertEquals(0.75f, track.sample(scene, 1).x, 0.00001f)
        assertEquals(0.84375f, track.put(MotionKey(0)).sample(scene, 1).x, 0.00001f)
        assertEquals(1f, track.remove(0).sample(scene, 0).x, 0f)
        assertEquals(2, track.put(start.copy(x = -1f)).keys.size)
    }

    @Test fun rigAndCameraComposeAndCyclesAreRejected() {
        assertFalse(MotionRig.canParent(scene, "arm", "hand"))
        assertFalse(MotionRig.canParent(scene, "hand", "hand"))
        assertTrue(MotionRig.canParent(scene, "hand", "arm"))
        assertNull(LayerOps.delete(scene, "arm").layers.single().motion.parent)
        assertEquals(-1.5f, MotionRig.uv(scene, canvas, hand, 1).tx, 0.00001f)
        assertEquals(MotionUv.Identity, MotionRig.uv(scene, canvas, hand, 0))
    }

    @Test fun clockwiseRotationUsesPixelAspectAndTopLeftPivot() {
        val rotated = arm.copy(motion = MotionTrack(listOf(MotionKey(0, degrees = 90f)), 0f, 0f))
        val uv = MotionRig.uv(scene, canvas, rotated, 0)
        // 80 pixels right of pivot becomes 80 pixels down, i.e. GL UV (0, .8).
        assertEquals(0.1f, uv.xy * 0.8f + uv.tx, 0.00001f)
        assertEquals(1f, uv.yy * 0.8f + uv.ty, 0.00001f)
    }

    @Test fun foregroundTravelsFurtherAndDownwardMotionInvertsGlY() {
        val shot = scene.copy(camera = MotionTrack(listOf(MotionKey(0, x = 0.5f, y = 0.2f, depth = 1f))))
        val bg = MotionRig.uv(shot, canvas, arm.copy(depthGroup = DepthGroup.BACKGROUND), 0)
        val fg = MotionRig.uv(shot, canvas, arm.copy(depthGroup = DepthGroup.FOREGROUND), 0)
        assertEquals(-0.325f, bg.tx, 0.00001f)
        assertEquals(-0.725f, fg.tx, 0.00001f)
        assertEquals(0.29f, fg.ty, 0.00001f)
    }

    @Test fun projectRoundTripKeepsRigAndTiming() {
        val project = Project(name = "Test", canvas = canvas, scenes = listOf(scene))
        assertEquals(scene, ProjectCodec.fromJsonString(ProjectCodec.toJsonString(project)).activeScene)
        val cyclic = scene.copy(layers = listOf(arm.copy(motion = track.copy(parent = hand.id)), hand))
        val restored = ProjectCodec.fromJsonString(ProjectCodec.toJsonString(project.copy(scenes = listOf(cyclic))))
        assertTrue(restored.activeScene!!.layers.all { it.motion.parent == null })
    }

    @Test fun timelineEditsRemapBothTracks() {
        val inserted = TimelineOps.insertFrames(scene, 1, 2)
        assertEquals(listOf(0, 4), inserted.camera.keys.map { it.frame })
        assertEquals(track, TimelineOps.removeFrames(inserted, 1, 2).camera)
        assertEquals(1f, TimelineOps.reverseFrames(scene).camera.keys.first().x, 0f)
        val moved = TimelineOps.moveFrame(scene, 2, 1)
        assertEquals(1, moved.layers.first().motion.keys.last().frame)
        assertEquals(moved.camera, moved.layers.first().motion)
        val ping = TimelineOps.pingPong(scene)
        assertEquals(0.75f, ping.camera.sample(ping, 3).x, 0.00001f)
    }
}
