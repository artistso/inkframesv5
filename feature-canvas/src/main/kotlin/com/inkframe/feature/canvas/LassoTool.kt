package com.inkframe.feature.canvas

import androidx.compose.runtime.*
import com.inkframe.core.common.Vec2
import com.inkframe.core.common.WarpQuad
import com.inkframe.core.model.Project

/** Capture the authoring target before any queued work. Never allocate a new cel for a hold. */
internal class LassoTarget private constructor(
    val project: Project, private val layer: String, private val frame: Int, val surface: Long,
) {
    fun current(state: StudioState): Boolean =
        state.project === project && state.currentFrame == frame && state.activeLayerId == layer &&
            !state.isPlaying && state.activeLayerEditable && state.activeLayer.cels[frame]?.surfaceId == surface

    companion object {
        fun capture(state: StudioState): LassoTarget? {
            val id = state.editableDrawing() ?: return null
            return LassoTarget(state.project, state.activeLayerId, state.currentFrame, id)
        }
    }
}

/** UI-thread session. Each queued GL update carries the same identity.
 * A preview never becomes an input to the next transform. */
internal class LassoTool(
    private val view: CanvasView,
    private val surface: Long,
    private val width: Int,
    private val height: Int,
    private val round: Boolean,
    private val hitRadiusPx: Float,
    private val ownsCel: () -> Boolean,
    private val status: (String) -> Unit,
) {
    private val token = Any()
    private val points = mutableStateListOf<Vec2>()
    val trace: List<Vec2> get() = points
    var home by mutableStateOf<WarpQuad?>(null)
        private set
    var quad by mutableStateOf<WarpQuad?>(null)
        private set
    var message by mutableStateOf(TRACE)
        private set
    var busy by mutableStateOf(false)
        private set
    var changed by mutableStateOf(false)
        private set
    var valid by mutableStateOf(true)
        private set
    var dragging by mutableStateOf(false)
        private set
    var applying by mutableStateOf(false)
        private set
    val canApply get() = changed && valid && !busy && !dragging && !applying
    @Volatile private var live = true
    private var inFlight = false
    private var pending: WarpQuad? = null
    private var start = Vec2(0f, 0f)
    private var initial: WarpQuad? = null
    private var corner = -1

    fun checkTarget() {
        if (!applying && !ownsCel()) cancel("Selection closed · drawing changed")
    }

    fun down(point: Vec2, onSheet: Boolean) {
        if (!live || applying || !point.finite()) return
        if (dragging) abortDrag()
        if (home == null && (!onSheet || busy)) return
        initial = quad
        start = point
        val q = initial
        if (q == null) {
            points.clear()
            points.add(point)
        } else {
            val p = q.points
            val index = p.indices.minBy { point.distanceTo(p[it]) }
            val smallest = p.indices.minOf { p[it].distanceTo(p[(it + 1) % 4]) }
            val distance = point.distanceTo(p[index])
            val inside = q.contains(point)
            val radius = hitRadiusPx / view.gestureViewport.scale
            corner = if (distance <= radius && (!inside || distance <= .42f * smallest)) index else -1
            if (corner == -1 && !inside) return
        }
        dragging = true
    }

    fun sample(point: Vec2, lift: Boolean) {
        if (!dragging || !live) return
        if (!point.finite()) return abortDrag()
        val q = initial
        if (q == null) {
            val next = Vec2(point.x.coerceIn(0f, width.toFloat()), point.y.coerceIn(0f, height.toFloat()))
            if (next != points.last() && (lift || points.last().distanceTo(next) * view.gestureViewport.scale >= 1f)) {
                if (points.size == 4096) {
                    val reduced = points.filterIndexed { i, _ -> i % 2 == 0 }
                    points.clear()
                    points.addAll(reduced)
                }
                points.add(next)
            }
            if (lift) capture()
        } else {
            val next = q.drag(corner, point - start, width, height)
            if (next.valid(width, height)) {
                valid = true
                if (quad != next) preview(next) else if (!busy) message = DRAG
            } else {
                valid = false
                message = "Keep four corners apart and uncrossed"
            }
            if (lift && !valid) {
                valid = true
                preview(q)
            }
        }
        if (lift) dragging = false
    }

    fun abortDrag() {
        if (!dragging) return
        dragging = false
        valid = true
        initial?.let { preview(it) } ?: points.clear()
    }

    private fun capture() {
        val polygon = points.toList()
        if (polygon.size < 3) {
            points.clear()
            message = TRACE
            return
        }
        busy = true
        message = "Selecting…"
        view.runOnEngine { engine ->
            if (!live) return@runOnEngine
            val result = runCatching { engine.beginLasso(token, surface, polygon, round) }
            view.post {
                if (!live) return@post
                busy = false
                result.fold(
                    onSuccess = { home = it; quad = it; message = DRAG },
                    onFailure = { points.clear(); message = it.message ?: TRACE },
                )
            }
        }
    }

    private fun preview(next: WarpQuad) {
        quad = next
        busy = true
        changed = false
        message = DRAG
        if (inFlight) {
            pending = next
        } else runPreview(next)
    }

    // Keep at most one preview on the GL queue. The latest event, including the
    // release position, wins over all intermediate drag samples.
    private fun runPreview(next: WarpQuad) {
        inFlight = true
        view.runOnEngine { engine ->
            if (!live) return@runOnEngine
            val result = runCatching { engine.previewLasso(token, next) }
            view.post {
                if (!live) return@post
                inFlight = false
                val latest = pending
                pending = null
                if (latest != null && latest != next) {
                    runPreview(latest)
                } else {
                    busy = false
                    changed = result.getOrDefault(false)
                    result.exceptionOrNull()?.let { message = it.message ?: "Try another position" }
                }
            }
        }
    }

    fun reset() {
        if (!applying && !dragging) home?.let { preview(it) }
    }

    fun apply() {
        if (!canApply || !live) return
        if (!ownsCel()) return cancel("Selection closed · drawing changed")
        val finalQuad = checkNotNull(quad)
        applying = true
        message = "Applying…"
        view.runOnEngine { engine ->
            val result = runCatching {
                check(live && ownsCel()) { "Drawing changed" }
                engine.applyLasso(token, finalQuad)
            }
            engine.discardLasso(token)
            view.post {
                if (!live) return@post
                live = false
                view.closeLasso(this)
                if (result.getOrDefault(false)) {
                    if (ownsCel()) view.onArtworkChanged?.invoke()
                    status("Selection applied · Undo to restore")
                } else status(result.exceptionOrNull()?.message ?: "No pixel changes")
            }
        }
    }

    fun cancel(reason: String = "Selection cancelled") {
        if (!live || applying) return
        live = false
        view.closeLasso(this)
        view.runOnEngine { it.discardLasso(token) }
        status(reason)
    }

    private fun Vec2.finite() = x.isFinite() && y.isFinite()

    private companion object {
        const val TRACE = "Trace around a drawing on this cel"
        const val DRAG = "Drag inside to move · Drag corners for perspective"
    }
}
