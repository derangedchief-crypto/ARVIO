package tv.streamguide.app

import org.junit.Assert.*
import org.junit.Test

class TimelineTest {
    @Test fun cellsClipLongProgrammesAndFillGaps() {
        val cells = Timeline.cells(listOf(
            Programme("a", "Before", 0, 20),
            Programme("a", "Middle", 30, 50),
            Programme("a", "After", 70, 120),
        ), 10, 100)
        assertEquals(listOf(10L, 20L, 30L, 50L, 70L), cells.map { it.start })
        assertEquals(listOf(20L, 30L, 50L, 70L, 100L), cells.map { it.end })
        assertNull(cells[1].programme)
        assertNull(cells[3].programme)
        assertEquals(90L, cells.sumOf { it.end - it.start })
    }

    @Test fun overlapNeverProducesReversedOrDoubleCountedCells() {
        val cells = Timeline.cells(listOf(
            Programme("a", "First", 10, 50),
            Programme("a", "Overlap", 20, 70),
            Programme("a", "Nested", 30, 40),
        ), 0, 80)
        assertTrue(cells.all { it.end > it.start })
        assertEquals(80L, cells.sumOf { it.end - it.start })
        assertTrue(cells.zipWithNext().all { (a, b) -> a.end == b.start })
    }

    @Test fun absentGuideIsOneHonestEmptyCell() {
        val cells = Timeline.cells(emptyList(), 0, 100)
        assertEquals(listOf(GuideCell(0, 100, null)), cells)
    }
}
