package com.inkframe.feature.canvas

import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import com.inkframe.core.model.TimelineDrag

// Compose drag() reports movement but omits the lift position and can switch pointers.
// A frame edit belongs to its original pointer. Reject consumed/cancelled and shared input.
private suspend fun AwaitPointerEventScope.nextFrameChange(
    down: PointerInputChange,
): PointerInputChange? {
    val change = awaitPointerEvent().changes.singleOrNull() ?: return null
    if (change.id != down.id || change.isConsumed || !change.previousPressed) return null
    change.consume()
    return change
}

/** Return a slot only on a clean release inside a real target. Never commit a preview. */
internal suspend fun AwaitPointerEventScope.dragFrameMarker(
    down: PointerInputChange,
    state: StudioState,
    slot: Int,
    targets: TimelineDrag.DropTargets,
    available: () -> Boolean,
    preview: (Offset, Int?) -> Unit,
): Int? {
    if (state.isBusy || !available()) return null
    val project = state.project
    val start = awaitTouchSlopOrCancellation(down.id) { change, _ ->
        if (change.id == down.id && available()) change.consume()
    } ?: return null
    if (start.id != down.id || currentEvent.changes.size != 1 || state.project !== project || state.isBusy) return null
    state.stop()
    // The marker moves with the pointer. Accumulate event deltas in the same coordinate
    // space, including the original grab offset and any travel delivered only on lift.
    var delta = start.position - down.position
    while (true) {
        preview(delta, targets.target(slot, delta.x, delta.y))
        val change = nextFrameChange(down) ?: return null
        if (state.project !== project || state.isBusy || state.isPlaying) return null
        delta += change.position - change.previousPosition
        if (!change.pressed) return targets.target(slot, delta.x, delta.y)
    }
}

internal suspend fun AwaitPointerEventScope.scrubFrames(
    down: PointerInputChange,
    state: StudioState,
    track: TimelineDrag.ScrubTrack,
    seek: (Int) -> Unit,
) {
    val project = state.project
    var change = down
    if (state.isBusy) return
    state.stop()
    down.consume()
    while (state.project === project && !state.isBusy && !state.isPlaying) {
        track.seek(change.position.x, size.width.toFloat(), state.currentFrame)?.let(seek)
        if (!change.pressed) return
        change = nextFrameChange(down) ?: return
    }
}
