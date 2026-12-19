package com.inkframe.feature.canvas

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput

/** A workspace control has a transient position and a last committed preference. */
internal class FloatingDrag(
    private val x: DragAxis,
    private val y: DragAxis,
    private val save: (Offset) -> Unit,
) {
    private val anchor = Offset(x.anchor, y.anchor)
    var position by mutableStateOf(anchor)
        private set
    var active by mutableStateOf(false)
        private set

    fun handle(): Modifier = Modifier.pointerInput(this) {
        detectDragGestures(
            onDragStart = {
                x.reset()
                y.reset()
                active = true
            },
            onDrag = { change, delta ->
                change.consume()
                position = Offset(x.move(delta.x), y.move(delta.y))
            },
            onDragCancel = {
                active = false
                position = anchor
            },
            onDragEnd = {
                active = false
                if (position != anchor) save(position)
            },
        )
    }
}

@Composable
internal fun rememberFloatingDrag(
    offset: Offset, minX: Float, maxX: Float, minY: Float, maxY: Float,
    onCommit: (Offset) -> Unit,
): FloatingDrag {
    val save by rememberUpdatedState(onCommit)
    return remember(offset, minX, maxX, minY, maxY) {
        FloatingDrag(DragAxis(offset.x, minX, maxX), DragAxis(offset.y, minY, maxY)) { save(it) }
    }
}
