package com.pdflab.app.feature.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganizerHistoryTest {

    private data class PageStub(
        val id: String,
        val rotation: Int = 0
    )

    @Test
    fun undoAndRedoTransitionsCoverReorderRotateDeleteDuplicateAndInsert() {
        val history = OrganizerHistory<PageStub>(maxDepth = 30)
        var pages = listOf(PageStub("p1"), PageStub("p2"), PageStub("p3"))

        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
        assertNull(history.undo(pages))
        assertNull(history.redo(pages))

        // 1. Reorder: move p3 before p1
        history.recordBeforeChange(pages)
        pages = listOf(PageStub("p3"), PageStub("p1"), PageStub("p2"))

        // 2. Rotate p1 by 90 deg
        history.recordBeforeChange(pages)
        pages = listOf(PageStub("p3"), PageStub("p1", rotation = 90), PageStub("p2"))

        // 3. Delete p2
        history.recordBeforeChange(pages)
        pages = listOf(PageStub("p3"), PageStub("p1", rotation = 90))

        // 4. Insert external page ext1 at end
        history.recordBeforeChange(pages)
        pages = listOf(PageStub("p3"), PageStub("p1", rotation = 90), PageStub("ext1"))

        assertEquals(4, history.undoCount)
        assertTrue(history.canUndo)
        assertFalse(history.canRedo)

        // Undo Insert
        pages = history.undo(pages)!!
        assertEquals(listOf(PageStub("p3"), PageStub("p1", rotation = 90)), pages)
        assertTrue(history.canRedo)

        // Undo Delete
        pages = history.undo(pages)!!
        assertEquals(listOf(PageStub("p3"), PageStub("p1", rotation = 90), PageStub("p2")), pages)

        // Undo Rotate
        pages = history.undo(pages)!!
        assertEquals(listOf(PageStub("p3"), PageStub("p1", rotation = 0), PageStub("p2")), pages)

        // Undo Reorder -> back to original
        pages = history.undo(pages)!!
        assertEquals(listOf(PageStub("p1"), PageStub("p2"), PageStub("p3")), pages)
        assertFalse(history.canUndo)
        assertEquals(4, history.redoCount)

        // Redo Reorder & Rotate
        pages = history.redo(pages)!!
        assertEquals(listOf(PageStub("p3"), PageStub("p1"), PageStub("p2")), pages)
        pages = history.redo(pages)!!
        assertEquals(listOf(PageStub("p3"), PageStub("p1", rotation = 90), PageStub("p2")), pages)

        // New edit (duplicate p3) must clear remaining redo stack
        history.recordBeforeChange(pages)
        pages = listOf(PageStub("p3"), PageStub("p3_copy"), PageStub("p1", rotation = 90), PageStub("p2"))
        assertFalse(history.canRedo)
        assertEquals(0, history.redoCount)
        assertEquals(3, history.undoCount)
    }

    @Test
    fun historyEnforcesMaxDepthCapAndClearsCleanly() {
        val history = OrganizerHistory<Int>(maxDepth = 30)
        var current = listOf(0)

        for (step in 1..45) {
            history.recordBeforeChange(current)
            current = listOf(step)
        }

        assertEquals(30, history.undoCount)

        var stepsUndone = 0
        while (history.canUndo) {
            current = history.undo(current)!!
            stepsUndone++
        }
        assertEquals(30, stepsUndone)
        assertEquals(listOf(15), current)
        assertEquals(30, history.redoCount)

        history.clear()
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
        assertEquals(0, history.undoCount)
        assertEquals(0, history.redoCount)
    }
}
