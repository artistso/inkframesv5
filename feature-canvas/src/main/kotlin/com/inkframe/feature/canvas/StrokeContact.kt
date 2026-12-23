package com.inkframe.feature.canvas

import android.view.MotionEvent

/**
 * A stroke owns a pointer ID, never an array index. After an S Pen or eraser lifts,
 * consume the remainder of that multi-pointer stream so a resting palm cannot turn
 * into an accidental two-finger undo tap or viewport pan.
 */
internal class StrokeContact {
    enum class Action { TOUCH, IGNORE, SAMPLE, COMMIT, CANCEL, YIELD_TO_TOUCH }

    var pointerId = -1
        private set
    private var keepOnExtraContact = false
    private var settled = false

    fun reset() {
        pointerId = -1
        keepOnExtraContact = false
        settled = false
    }

    fun begin(id: Int, tool: Int) {
        pointerId = id
        keepOnExtraContact = additionalPointerAction(tool) == AdditionalPointerAction.KEEP_STYLUS_STROKE
        settled = false
    }

    /** [ownerIndex] is resolved afresh for each event via `findPointerIndex(pointerId)`. */
    fun route(action: Int, ownerIndex: Int, actionIndex: Int, flags: Int): Action {
        if (settled) return Action.IGNORE
        if (pointerId < 0) return Action.TOUCH
        if (action == MotionEvent.ACTION_CANCEL || ownerIndex < 0) return settle(Action.CANCEL)
        return when (action) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (keepOnExtraContact) {
                    Action.IGNORE
                } else {
                    reset()
                    Action.YIELD_TO_TOUCH
                }
            }
            MotionEvent.ACTION_MOVE -> Action.SAMPLE
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> when {
                actionIndex != ownerIndex -> Action.IGNORE
                // Android may cancel an individual pointer while others remain down.
                flags and MotionEvent.FLAG_CANCELED != 0 -> settle(Action.CANCEL)
                else -> settle(Action.COMMIT)
            }
            else -> Action.TOUCH
        }
    }

    private fun settle(result: Action): Action {
        pointerId = -1
        settled = true
        return result
    }
}
