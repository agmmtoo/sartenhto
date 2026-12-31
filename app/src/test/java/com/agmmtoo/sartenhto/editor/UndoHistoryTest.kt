package com.agmmtoo.sartenhto.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UndoHistoryTest {
    @Test
    fun undoesAndRedoes() {
        val history = UndoHistory("a").edit("b").edit("c")
        assertEquals("b", history.undo().present)
        assertEquals("a", history.undo().undo().undo().present)
        assertEquals("c", history.undo().undo().redo().redo().redo().present)
        assertFalse(history.undo().edit("d").canRedo)
    }

    @Test
    fun groupsTypingButNotOtherEdits() {
        val typed = UndoHistory("").edit("h", 1).edit("hi", 1)
        assertEquals("", typed.undo().present)
        assertEquals("hi", typed.edit("hi!", 2).undo().present)
        assertEquals("hi", typed.endGroup().edit("hi!", 1).undo().present)
        assertEquals("", typed.undo().edit("x", 1).undo().present)
    }

    @Test
    fun ignoresEditsThatChangeNothing() {
        assertFalse(UndoHistory("a").edit("a").canUndo)
    }
}
