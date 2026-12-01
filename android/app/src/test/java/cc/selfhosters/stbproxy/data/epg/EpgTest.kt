package cc.selfhosters.stbproxy.data.epg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

class EpgTest {

    private val t0: Instant = Instant.parse("2024-01-01T19:05:00Z")
    private val utc: ZoneId = ZoneId.of("UTC")

    private fun nn(nowStart: Long, nowStop: Long, nextStop: Long? = null) = NowNext(
        now = Programme("Now", t0.plusSeconds(nowStart), t0.plusSeconds(nowStop)),
        next = nextStop?.let { Programme("Next", t0.plusSeconds(nowStop), t0.plusSeconds(it)) },
    )

    // ---- 12/24-hour times ----

    @Test
    fun `times follow the 12 or 24 hour setting`() {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try {
            assertEquals("19:05", ClockFormat.format(t0, utc, twentyFour = true))
            // Newer JDKs put a narrow no-break space before AM/PM.
            assertEquals("7:05 PM", ClockFormat.format(t0, utc, twentyFour = false).replace(' ', ' '))
            assertEquals("9:00", ClockFormat.format(Instant.parse("2024-01-01T09:00:00Z"), utc, twentyFour = true))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun `a programme's time range uses the same format`() {
        val was = ClockFormat.is24Hour
        try {
            ClockFormat.is24Hour = true
            val p = Programme("Show", t0, t0.plusSeconds(3300))
            assertEquals("19:05–20:00", p.timeRange(utc))
            assertEquals("19:05", p.copy(stop = null).timeRange(utc))
        } finally {
            ClockFormat.is24Hour = was
        }
    }

    // ---- resolving a snapshot against the clock ----

    @Test
    fun `resolvedFor promotes next once now has ended and is null without an epg id`() {
        val map = mapOf("e1" to nn(-600, 600, 1800))
        assertEquals("Now", map.resolvedFor("e1", t0)?.now?.title)
        assertEquals("Next", map.resolvedFor("e1", t0.plusSeconds(700))?.now?.title)
        assertNull(map.resolvedFor(null, t0))
        assertNull(map.resolvedFor("missing", t0))
    }

    // ---- when screens refetch the guide ----

    @Test
    fun `the next guide boundary is the earliest end or start after a moment`() {
        val map = mapOf("a" to nn(-600, 600, 1800), "b" to nn(-300, 900))
        assertEquals(t0.plusSeconds(600), nextGuideBoundary(map, t0))
        assertEquals(t0.plusSeconds(900), nextGuideBoundary(map, t0.plusSeconds(600)))
        assertEquals(t0.plusSeconds(1800), nextGuideBoundary(map, t0.plusSeconds(900)))
        assertNull(nextGuideBoundary(map, t0.plusSeconds(1800)))
        assertNull(nextGuideBoundary(emptyMap(), t0))
    }

    @Test
    fun `a guide is due when never fetched, past a boundary or half an hour old`() {
        val map = mapOf("a" to nn(-600, 600, 1800))
        assertTrue(guideRefreshDue(map, null, t0))
        assertFalse(guideRefreshDue(map, t0, t0.plusSeconds(599)))
        assertTrue(guideRefreshDue(map, t0, t0.plusSeconds(600)))
        // No boundaries at all: only its age makes it due.
        assertFalse(guideRefreshDue(emptyMap(), t0, t0.plusSeconds(GUIDE_MAX_AGE_SECONDS - 1)))
        assertTrue(guideRefreshDue(emptyMap(), t0, t0.plusSeconds(GUIDE_MAX_AGE_SECONDS)))
    }

    @Test
    fun `the recheck waits for the next boundary, within 30 s and 5 min`() {
        val map = mapOf("a" to nn(-600, 120, 1800))
        assertEquals(120_000L, guideRecheckDelayMs(map, t0, t0))
        assertEquals(30_000L, guideRecheckDelayMs(map, t0, t0.plusSeconds(110)))
        assertEquals(5 * 60_000L, guideRecheckDelayMs(mapOf("a" to nn(-600, 3600)), t0, t0))
        assertEquals(30_000L, guideRecheckDelayMs(map, null, t0))
    }

    @Test
    fun `olderThan counts a missing time as old`() {
        assertTrue(olderThan(null, t0, 60))
        assertFalse(olderThan(t0, t0.plusSeconds(59), 60))
        assertTrue(olderThan(t0, t0.plusSeconds(60), 60))
    }
}
