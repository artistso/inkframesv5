package com.inkframe.feature.canvas

import android.view.MotionEvent
import androidx.compose.runtime.*
import com.inkframe.core.common.IntRect
import com.inkframe.core.common.Vec2
import com.inkframe.core.common.ViewportTransform
import com.inkframe.engine.gl.CelPlacement
import kotlin.math.PI

/** A modal edit bound to one authored cel. Only Apply can touch document pixels. */
internal class MoveEditor(
    val id: Long,
    val width: Int,
    val height: Int,
    val activation: Any,
    val epoch: Long,
    val valid: () -> Boolean,
    private val preview: (CelPlacement?) -> Unit,
) {
    var value by mutableStateOf<CelPlacement?>(null)
        private set
    var marquee by mutableStateOf<IntRect?>(null)
        private set
    var selecting by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    var saving by mutableStateOf(false)
    var drag by mutableStateOf<PlacementDrag?>(null)
        private set
    private lateinit var whole: IntRect
    val ready get() = !saving && drag == null && value != null

    fun loaded(rect: IntRect) {
        whole = rect
        show(CelPlacement(id, rect))
    }

    private fun show(next: CelPlacement) {
        message = null
        value = next
        preview(next.takeIf { it.changed })
    }

    fun selectBox() {
        if (!ready) return
        selecting = !selecting
        message = null
    }

    fun reset(all: Boolean = false) {
        if (!ready) return
        val old = checkNotNull(value)
        selecting = false
        show(CelPlacement(id, if (all) whole else old.source, pixel = old.pixel))
    }

    fun change(edit: (CelPlacement) -> CelPlacement) {
        if (ready && !selecting) show(edit(checkNotNull(value)))
    }

    fun nudge(x: Int, y: Int) = change { it.translated(it.dx + x, it.dy + y) }
    fun scale(factor: Float) = change { it.copy(scale = (it.scale * factor).coerceIn(.01f, 64f)) }
    fun rotate() = change { it.copy(angle = it.angle + (PI / 2).toFloat()) }
    fun togglePixel() = change { it.copy(pixel = !it.pixel).translated(it.dx, it.dy) }

    private fun cancelDrag() {
        val active = drag ?: return
        drag = null
        marquee = null
        show(active.original)
    }

    fun handle(event: MotionEvent, viewport: ViewportTransform, density: Float) {
        if (saving || value == null) return
        if (event.pointerCount != 1 || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            cancelDrag()
            return
        }
        val point = viewport.viewToCanvas(Vec2(event.x, event.y))
        val pointer = event.getPointerId(0)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            cancelDrag()
            val start = checkNotNull(value)
            val grip = if (selecting) Grip.BOX else start.gripAt(point, density / viewport.scale)
            drag = PlacementDrag(pointer, point, start, grip)
            return
        }
        val active = drag ?: return
        if (active.pointer != pointer) return cancelDrag()
        val release = event.actionMasked == MotionEvent.ACTION_UP
        if (!release && event.actionMasked != MotionEvent.ACTION_MOVE) return
        if (active.grip == Grip.BOX) {
            val rect = active.rectangle(point, width, height)
            marquee = rect
            if (release) {
                if (rect != null) {
                    show(CelPlacement(id, rect, pixel = active.original.pixel))
                    selecting = false
                }
                marquee = null
            }
        } else show(active.at(point))
        if (release) drag = null
    }
}
