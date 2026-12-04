package app.galleria.folder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionAndScrollTest {
    private val idAt = { i: Int -> if (i == 3) null else 100L + i } // cell 3 still loading

    @Test fun draggingSelectsTheRangeInBothDirections() {
        assertEquals(setOf(102L, 104L, 105L), DragSelection.apply(emptySet(), 2, 5, select = true, idAt))
        assertEquals(setOf(102L, 104L, 105L), DragSelection.apply(emptySet(), 5, 2, select = true, idAt))
    }

    @Test fun draggingBackShrinksTheRangeAndKeepsWhatWasSelectedBefore() {
        val before = setOf(110L)
        assertEquals(setOf(110L, 100L, 101L), DragSelection.apply(before, 0, 1, select = true, idAt))
    }

    @Test fun startingOnASelectedCellDeselects() {
        val before = setOf(100L, 101L, 102L, 109L)
        assertEquals(setOf(109L), DragSelection.apply(before, 0, 2, select = false, idAt))
    }

    @Test fun autoScrollOnlyNearTheEdges() {
        assertEquals(0f, DragSelection.autoScrollSpeed(500f, top = 100f, bottom = 1000f, zone = 50f, max = 20f))
        assertEquals(20f, DragSelection.autoScrollSpeed(90f, 100f, 1000f, 50f, 20f))
        assertEquals(10f, DragSelection.autoScrollSpeed(125f, 100f, 1000f, 50f, 20f))
        assertEquals(-20f, DragSelection.autoScrollSpeed(1200f, 100f, 1000f, 50f, 20f))
    }

    @Test fun fastScrollHandle() {
        assertTrue(!FastScroll.worthShowing(100, 4))
        assertTrue(FastScroll.worthShowing(1_000, 4))
        assertEquals(0f, FastScroll.fraction(0, 1_000))
        assertEquals(1f, FastScroll.fraction(999, 1_000))
        assertEquals(0, FastScroll.indexAt(0f, 1_000, 4))
        assertEquals(996, FastScroll.indexAt(1f, 1_000, 4)) // start of the oldest row
        assertEquals(500, FastScroll.indexAt(0.5f, 1_001, 4))
    }
}
