package com.inkframe.core.model

/**
 * Bounded history of immutable document snapshots. Pixel data stays in the engine;
 * restoring a snapshot reattaches the same surface handles, never rolls back their pixels.
 * The owner must clear this history whenever the project/engine document is replaced.
 */
class DocumentEditHistory<T>(private val capacity: Int = 48) {
    init { require(capacity > 0) }

    data class Entry<T>(
        val label: String,
        val before: T,
        val after: T,
        val group: Any? = null,
    )
    data class Summary(
        val undoLabels: List<String> = emptyList(),
        val redoLabels: List<String> = emptyList(),
    ) {
        val canUndo: Boolean get() = undoLabels.isNotEmpty()
        val canRedo: Boolean get() = redoLabels.isNotEmpty()
    }

    private val past = ArrayDeque<Entry<T>>()
    private val future = ArrayDeque<Entry<T>>()

    val summary: Summary get() = Summary(
        undoLabels = past.asReversed().map { it.label },
        redoLabels = future.asReversed().map { it.label },
    )

    /**
     * A drag may supply an identity token so many value changes make one Undo entry.
     * A new branch drops redo. Returning to the value where the drag started drops the
     * combined no-op entry. Navigation or failed edits never enter this method.
     */
    fun record(label: String, before: T, after: T, group: Any? = null): Boolean {
        if (before == after) return false
        val last = past.lastOrNull()
        if (group != null && future.isEmpty() && last != null && last.group === group) {
            past.removeLast()
            if (last.before != after) past.addLast(last.copy(after = after))
        } else {
            future.clear()
            past.addLast(Entry(label, before, after, group))
            while (past.size > capacity) past.removeFirst()
        }
        return true
    }

    fun undo(): Entry<T>? {
        val entry = past.removeLastOrNull() ?: return null
        // End slider coalescing after traversing history.
        future.addLast(entry.copy(group = null))
        return entry
    }

    fun redo(): Entry<T>? {
        val entry = future.removeLastOrNull() ?: return null
        past.addLast(entry.copy(group = null))
        return entry
    }

    /** A pixel change branches away from the previous document redo state. */
    fun discardRedo(): Boolean {
        if (future.isEmpty()) return false
        future.clear()
        return true
    }

    fun clear() {
        past.clear()
        future.clear()
    }
}
