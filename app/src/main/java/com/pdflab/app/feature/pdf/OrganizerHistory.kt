package com.pdflab.app.feature.pdf

/**
 * Bounded immutable-snapshot Undo/Redo stack for Visual Page Organizer operations
 * (drag-and-drop reorder, single/batch rotate, delete, duplicate, move, and insert).
 */
class OrganizerHistory<T>(
    private val maxDepth: Int = DEFAULT_MAX_DEPTH
) {
    init {
        require(maxDepth > 0) { "maxDepth must be > 0" }
    }

    private val undoStack = ArrayDeque<List<T>>()
    private val redoStack = ArrayDeque<List<T>>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoCount: Int get() = undoStack.size
    val redoCount: Int get() = redoStack.size

    /**
     * Records an immutable snapshot taken immediately before a mutation and clears the redo stack.
     */
    fun recordBeforeChange(previousState: List<T>) {
        undoStack.addLast(previousState.toList())
        while (undoStack.size > maxDepth) {
            undoStack.removeFirst()
        }
        redoStack.clear()
    }

    /**
     * Pops the most recent undo snapshot, pushes [currentState] onto the redo stack,
     * and returns the restored list (or null if nothing to undo).
     */
    fun undo(currentState: List<T>): List<T>? {
        if (undoStack.isEmpty()) return null
        val restored = undoStack.removeLast()
        redoStack.addLast(currentState.toList())
        while (redoStack.size > maxDepth) {
            redoStack.removeFirst()
        }
        return restored
    }

    /**
     * Pops the most recent redo snapshot, pushes [currentState] onto the undo stack,
     * and returns the restored list (or null if nothing to redo).
     */
    fun redo(currentState: List<T>): List<T>? {
        if (redoStack.isEmpty()) return null
        val restored = redoStack.removeLast()
        undoStack.addLast(currentState.toList())
        while (undoStack.size > maxDepth) {
            undoStack.removeFirst()
        }
        return restored
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    companion object {
        const val DEFAULT_MAX_DEPTH = 30
    }
}
