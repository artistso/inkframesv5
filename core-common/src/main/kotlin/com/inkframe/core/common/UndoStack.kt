package com.inkframe.core.common

/**
 * A reversible operation on the document. Implementations must make [apply] and
 * [revert] exact inverses so undo/redo stays consistent.
 */
interface Command {
    val label: String

    /** Approximate heap bytes this command retains, used by [UndoStack]'s byte budget. */
    val retainedBytes: Long get() = 0L

    fun apply()
    fun revert()
}

/**
 * Bounded undo/redo history. New commands clear the redo branch.
 *
 * Two limits keep long sessions bounded: [capacity] caps the number of steps and
 * [maxBytes] caps the pixel data those steps retain. A count alone is not enough, because
 * one full-canvas transform can cost hundreds of times more than one ink stroke. The most
 * recent command is always kept, even when it exceeds the budget by itself.
 */
class UndoStack(
    private val capacity: Int = 200,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
) {
    init {
        require(capacity >= 1) { "capacity must be >= 1" }
        require(maxBytes >= 0L) { "maxBytes must be >= 0" }
    }

    private val undo = ArrayDeque<Command>()
    private val redo = ArrayDeque<Command>()

    /** Bytes retained by every command on both branches, which must report a stable size. */
    var retainedBytes: Long = 0L
        private set

    val canUndo: Boolean get() = undo.isNotEmpty()
    val canRedo: Boolean get() = redo.isNotEmpty()
    val undoCount: Int get() = undo.size
    val redoCount: Int get() = redo.size
    val undoLabel: String? get() = undo.lastOrNull()?.label
    val redoLabel: String? get() = redo.lastOrNull()?.label

    /** Executes [command] immediately and records it for later undo. */
    fun push(command: Command) {
        command.apply()
        record(command)
    }

    /**
     * Records a command whose effect is **already** present in the document, without
     * re-running [Command.apply]. Use this for actions that were performed directly
     * (e.g. a brush stroke painted live onto the canvas) so they become undoable without
     * a redundant re-apply. Like [push], this clears the redo branch.
     */
    fun pushAlreadyApplied(command: Command) {
        record(command)
    }

    /**
     * Replaces the newest command with [transform]'s result, for an effect that belongs to the
     * same user action but is only known after recording. Returns false when history is empty.
     */
    fun amendLast(transform: (Command) -> Command): Boolean {
        val last = undo.removeLastOrNull() ?: return false
        val amended = transform(last)
        undo.addLast(amended)
        retainedBytes += amended.retainedBytes - last.retainedBytes
        return true
    }

    private fun record(command: Command) {
        for (i in redo.indices) retainedBytes -= redo[i].retainedBytes
        redo.clear()
        undo.addLast(command)
        retainedBytes += command.retainedBytes
        while (undo.size > 1 && (undo.size > capacity || retainedBytes > maxBytes)) {
            retainedBytes -= undo.removeFirst().retainedBytes
        }
    }

    fun undo(): Boolean {
        val c = undo.removeLastOrNull() ?: return false
        c.revert()
        redo.addLast(c)
        return true
    }

    fun redo(): Boolean {
        val c = redo.removeLastOrNull() ?: return false
        c.apply()
        undo.addLast(c)
        return true
    }

    fun clear() {
        undo.clear(); redo.clear()
        retainedBytes = 0L
    }

    companion object {
        /** 96 MiB: far above normal line work, well below a tablet heap limit. */
        const val DEFAULT_MAX_BYTES: Long = 96L * 1024L * 1024L
    }
}
