package com.agmmtoo.sartenhto.editor

/** An immutable value with undo and redo. */
data class UndoHistory<T>(
    val present: T,
    private val past: List<T> = emptyList(),
    private val future: List<T> = emptyList(),
    private val lastGroup: Any? = null,
) {
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    /** Consecutive edits with the same non-null [group], such as typing in one line, undo together. */
    fun edit(value: T, group: Any? = null): UndoHistory<T> = when {
        value == present -> this
        group != null && group == lastGroup -> copy(present = value, future = emptyList())
        else -> UndoHistory(value, (past + present).takeLast(MAX_STEPS), emptyList(), group)
    }

    /** Makes the next edit a separate undo step. */
    fun endGroup() = copy(lastGroup = null)

    fun undo() = if (canUndo) UndoHistory(past.last(), past.dropLast(1), future + present) else this

    fun redo() = if (canRedo) UndoHistory(future.last(), past + present, future.dropLast(1)) else this

    private companion object {
        const val MAX_STEPS = 200
    }
}
