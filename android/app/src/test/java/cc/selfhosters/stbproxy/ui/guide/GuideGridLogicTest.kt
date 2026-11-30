package cc.selfhosters.stbproxy.ui.guide

import cc.selfhosters.stbproxy.data.model.GuideProgramme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideGridLogicTest {

    @Test
    fun `the window starts half an hour back, floored to the half hour, and spans 6 hours`() {
        // 10:47:00 → from 10:00, to 16:00.
        val now = 10 * 3600L + 47 * 60
        val w = gridWindow(now)
        assertEquals(10 * 3600L, w.from)
        assertEquals(16 * 3600L, w.to)
        assertEquals(12, w.slots.size)
        assertEquals(360L, w.minutes)
    }

    @Test
    fun `cells are clipped to the window and marked airing or past`() {
        val w = GridWindow(0, 3600)
        val cells = gridCells(
            listOf(
                GuideProgramme(start = 1800, stop = 5400, title = "Late"),
                GuideProgramme(start = -1800, stop = 600, title = "Early"),
                GuideProgramme(start = 600, stop = 1800, title = "Mid"),
                GuideProgramme(start = 7200, stop = 9000, title = "Outside"),
            ),
            w,
            nowSec = 900,
        )
        assertEquals(listOf("Early", "Mid", "Late"), cells.map { it.programme.title })
        assertEquals(0f, cells[0].startMin)
        assertEquals(10f, cells[0].endMin)
        assertTrue(cells[0].past)
        assertTrue(cells[1].airing)
        assertEquals(60f, cells[2].endMin)
        assertFalse(cells[2].airing)
    }

    @Test
    fun `progress runs from 0 to 1 across a programme`() {
        val p = GuideProgramme(start = 100, stop = 200, title = "x")
        assertEquals(0.5f, programmeProgress(p, 150))
        assertEquals(1f, programmeProgress(p, 999))
        assertEquals(0f, programmeProgress(p, 0))
    }
}
