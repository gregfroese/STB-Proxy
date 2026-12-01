package cc.selfhosters.stbproxy.ui.guide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

class GuidePagingTest {

    private val zone: ZoneId = ZoneOffset.UTC

    /** 2026-12-01 (a Tuesday) at [hour]:[minute] UTC, in epoch seconds. */
    private fun at(hour: Int, minute: Int = 0, day: Int = 1): Long =
        LocalDateTime.of(2026, 12, day, hour, minute).toEpochSecond(ZoneOffset.UTC)

    @Test
    fun `no page chosen shows the window around now`() {
        val now = at(10, 47)
        assertEquals(gridWindow(now), shownGridWindow(null, now))
    }

    @Test
    fun `a page shows six hours from its start, floored to the half hour`() {
        val window = shownGridWindow(at(18, 10), at(10, 47))
        assertEquals(at(18), window.from)
        assertEquals(at(23, 59) + 60, window.to)
    }

    @Test
    fun `a page that time has caught up with falls back to now`() {
        val now = at(19, 5)
        assertEquals(gridWindow(now), shownGridWindow(at(18), now))
    }

    @Test
    fun `in the morning the jumps are Now, Tonight and Later`() {
        val now = at(10, 47)
        val chips = guidePageChips(null, now, zone)
        assertEquals(listOf("Now", "Tonight", "Later"), chips.map { it.label })
        assertEquals(listOf(true, false, false), chips.map { it.selected })
        assertNull(chips[0].start)
        assertEquals(at(18), chips[1].start)
        // Later: the window around now (10:00–16:00) moves on by 5½ hours.
        assertEquals(at(15, 30), chips[2].start)
    }

    @Test
    fun `on the Tonight page Tonight is selected and Later goes on from it`() {
        val now = at(10, 47)
        val chips = guidePageChips(at(18), now, zone)
        assertEquals(listOf(false, true, false), chips.map { it.selected })
        assertEquals(at(23, 30), chips[2].start)
    }

    @Test
    fun `close to the evening there is no Tonight (Now already shows it)`() {
        assertNull(tonightStart(at(17, 10), zone))
        assertNull(tonightStart(at(21), zone))
        assertEquals(at(18), tonightStart(at(15, 40), zone))
        assertEquals(listOf("Now", "Later"), guidePageChips(null, at(17, 10), zone).map { it.label })
    }

    @Test
    fun `after midnight Tonight is this evening`() {
        assertEquals(at(18, day = 2), tonightStart(at(1, 15, day = 2), zone))
    }

    @Test
    fun `Later stops two days ahead`() {
        val now = at(10, 47)
        val last = gridWindow(now).from + GRID_AHEAD_SEC
        assertTrue(guidePageChips(last - GRID_PAGE_SEC, now, zone).any { it.label == "Later" })
        assertFalse(guidePageChips(last, now, zone).any { it.label == "Later" })
    }

    @Test
    fun `the caption names the page's day and hours, and nothing for now`() {
        val now = at(10, 47)
        val time = { s: Long -> java.time.Instant.ofEpochSecond(s).atZone(zone).let { "%d:%02d".format(it.hour, it.minute) } }
        assertNull(gridWindowCaption(gridWindow(now), now, zone, time))
        assertEquals("Today 18:00–0:00", gridWindowCaption(gridWindowFrom(at(18)), now, zone, time))
        assertEquals("Tomorrow 2:00–8:00", gridWindowCaption(gridWindowFrom(at(2, day = 2)), now, zone, time))
    }

    @Test
    fun `day words`() {
        val now = at(10)
        assertEquals("Today", dayWord(at(23), now, zone, Locale.ENGLISH))
        assertEquals("Tomorrow", dayWord(at(0, day = 2), now, zone, Locale.ENGLISH))
        assertEquals("Thu", dayWord(at(9, day = 3), now, zone, Locale.ENGLISH))
        assertTrue(startsDay(at(0, day = 2), zone))
        assertFalse(startsDay(at(0, 30, day = 2), zone))
    }

    @Test
    fun `guide updated label`() {
        val now = at(12).toLong()
        assertNull(guideUpdatedLabel(null, now))
        assertEquals("Guide updated just now", guideUpdatedLabel(now - 20.0, now))
        assertEquals("Guide updated 12 min ago", guideUpdatedLabel(now - 12 * 60.5, now))
        assertEquals("Guide updated 3 h ago", guideUpdatedLabel(now - 3 * 3600.0 - 100, now))
        assertEquals("Guide updated 2 days ago", guideUpdatedLabel(now - 50 * 3600.0, now))
    }
}
