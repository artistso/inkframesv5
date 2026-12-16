package com.inkframe.feature.canvas

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.inkframe.core.common.Vec2
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class CanvasDragTest {
    @Test fun fastStylusReleaseThenPanAndCancelPreserveInk() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, CanvasTestActivity::class.java)
            .putExtra("gestureFixture", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<CanvasTestActivity>(intent).use { scenario ->
            lateinit var a: CanvasTestActivity
            scenario.onActivity { a = it }
            checkNotNull(a.owners.poll(20, TimeUnit.SECONDS))
            val view = a.canvasView
            val images = LinkedBlockingQueue<ByteArray>()
            fun snapshot(): ByteArray {
                scenario.onActivity {
                    view.runOnEngine { engine ->
                        images.add(engine.celImageIO().encode(19L) ?: byteArrayOf())
                    }
                }
                return checkNotNull(images.poll(15, TimeUnit.SECONDS))
            }
            val start = SystemClock.uptimeMillis()
            var tick = start
            fun send(action: Int, x: Float, second: Boolean = false, pen: Boolean = false) {
                val n = if (second) 2 else 1
                val props = Array(n) { i -> MotionEvent.PointerProperties().apply {
                    id = i + 3
                    toolType = if (pen) MotionEvent.TOOL_TYPE_STYLUS else MotionEvent.TOOL_TYPE_FINGER
                } }
                val coords = Array(n) { i -> MotionEvent.PointerCoords().also {
                    val pos = view.gestureViewport.canvasToView(Vec2(x + i * 60f, 256f))
                    it.x = pos.x
                    it.y = pos.y
                    it.pressure = if (action == MotionEvent.ACTION_UP) 0f else 1f
                } }
                val event = MotionEvent.obtain(start, tick++, action, n, props, coords,
                    0, 0, 1f, 1f, 0, 0,
                    if (pen) InputDevice.SOURCE_STYLUS else InputDevice.SOURCE_TOUCHSCREEN, 0)
                try { assertTrue(view.handleCanvasMotionEvent(event)) } finally { event.recycle() }
            }
            scenario.onActivity {
                view.fitToScreen()
                send(MotionEvent.ACTION_DOWN, 80f, pen = true)
                send(MotionEvent.ACTION_UP, 380f, pen = true)
            }
            val ink = snapshot()
            val bitmap = checkNotNull(BitmapFactory.decodeByteArray(ink, 0, ink.size))
            assertTrue((370..380).any { x -> (254..258).any { y -> Color.alpha(bitmap.getPixel(x, y)) > 0 } })
            bitmap.recycle()
            var changes = 0
            scenario.onActivity {
                view.onArtworkChanged = { changes++ }
                val before = view.gestureViewport
                send(MotionEvent.ACTION_DOWN, 80f)
                send(MotionEvent.ACTION_POINTER_DOWN or (1 shl 8), 80f, true)
                send(MotionEvent.ACTION_POINTER_UP or (1 shl 8), 180f, true)
                send(MotionEvent.ACTION_UP, 180f)
                val released = view.gestureViewport
                assertEquals(before.bx + 100f * before.scale, released.bx, .1f)
                send(MotionEvent.ACTION_MOVE, 320f)
                assertEquals(released, view.gestureViewport)
                send(MotionEvent.ACTION_DOWN, 40f, pen = true)
                send(MotionEvent.ACTION_MOVE, 400f, pen = true)
                send(MotionEvent.ACTION_CANCEL, 400f, pen = true)
                send(MotionEvent.ACTION_MOVE, 450f, pen = true)
                assertEquals(released, view.gestureViewport)
            }
            assertArrayEquals(ink, snapshot())
            scenario.onActivity {
                assertEquals(0, changes)
                assertEquals(18, a.state.currentFrame)
                assertEquals(2, a.state.currentHold)
            }
        }
    }
}
