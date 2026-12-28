package com.yourorg.appname.core.model

/**
 * Bounded in-memory undo/redo history stack.
 *
 * Pushing a new state after one or more [undo] calls discards the redo branch.
 */
class UndoRedoStack<T>(private val maxSize: Int = 50) {
    init {
        require(maxSize >= 1) { "maxSize must be at least 1, got $maxSize" }
    }

    private val states = ArrayDeque<T>()
    private var index = -1

    val current: T?
        get() = states.getOrNull(index)

    val canUndo: Boolean
        get() = index > 0

    val canRedo: Boolean
        get() = index in 0 until states.lastIndex

    fun push(state: T) {
        while (states.lastIndex > index) {
            states.removeLast()
        }
        states.addLast(state)
        while (states.size > maxSize) {
            states.removeFirst()
        }
        index = states.lastIndex
    }

    fun undo(): T? {
        if (!canUndo) return null
        index--
        return states[index]
    }

    fun redo(): T? {
        if (!canRedo) return null
        index++
        return states[index]
    }
}
