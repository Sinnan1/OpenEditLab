package com.yourorg.appname.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoRedoStackTest {

    @Test
    fun pushUndoRedoLifecycle() {
        val stack = UndoRedoStack<String>()
        assertNull(stack.current)
        assertFalse(stack.canUndo)
        assertFalse(stack.canRedo)

        stack.push("v1")
        assertEquals("v1", stack.current)
        assertFalse(stack.canUndo)
        assertFalse(stack.canRedo)

        stack.push("v2")
        stack.push("v3")
        assertEquals("v3", stack.current)
        assertTrue(stack.canUndo)
        assertFalse(stack.canRedo)

        assertEquals("v2", stack.undo())
        assertEquals("v2", stack.current)
        assertTrue(stack.canUndo)
        assertTrue(stack.canRedo)

        assertEquals("v1", stack.undo())
        assertFalse(stack.canUndo)
        assertTrue(stack.canRedo)
        assertNull(stack.undo())

        assertEquals("v2", stack.redo())
        assertEquals("v3", stack.redo())
        assertFalse(stack.canRedo)
        assertNull(stack.redo())
    }

    @Test
    fun pushAfterUndoTruncatesRedoBranch() {
        val stack = UndoRedoStack<Int>()
        stack.push(1)
        stack.push(2)
        stack.push(3)

        assertEquals(2, stack.undo())
        stack.push(99)

        assertEquals(99, stack.current)
        assertFalse(stack.canRedo)
        assertNull(stack.redo())
        assertEquals(2, stack.undo())
        assertEquals(1, stack.undo())
        assertFalse(stack.canUndo)
    }

    @Test
    fun evictsOldestWhenExceedingMaxSize() {
        val stack = UndoRedoStack<Int>(maxSize = 3)
        stack.push(1)
        stack.push(2)
        stack.push(3)
        stack.push(4)

        assertEquals(4, stack.current)
        assertEquals(3, stack.undo())
        assertEquals(2, stack.undo())
        assertFalse(stack.canUndo)
        assertNull(stack.undo())
    }
}
