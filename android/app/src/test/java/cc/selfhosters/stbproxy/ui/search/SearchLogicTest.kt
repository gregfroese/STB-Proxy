package cc.selfhosters.stbproxy.ui.search

import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.GuideHit
import cc.selfhosters.stbproxy.ui.guide.GuideMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Search screen's sections: which channels match, and how programme hits split. */
class SearchLogicTest {

    private fun channel(id: String, name: String, number: String? = id, portal: String = "a") =
        Channel(portal = portal, channelId = id, name = name, url = "/play/$portal/$id", number = number)

    private val news1 = channel("1", "News 1", number = "101")
    private val news24 = channel("2", "World News 24", number = "102")
    private val sports = channel("3", "Sports Extra", number = "10")
    private val kids = channel("4", "Kids", number = "200")
    private val lineup = listOf(news1, news24, sports, kids)

    @Test
    fun `channels match by number first, then a name that starts with it, then a word, then anywhere`() {
        assertEquals(listOf(sports, news1, news24), searchChannels(lineup, "10"))
        assertEquals(listOf(news1, news24), searchChannels(lineup, "news"))
        assertEquals(listOf(sports), searchChannels(lineup, "extra"))
        assertEquals(listOf(news24), searchChannels(lineup, "ld ne"))
        assertEquals(listOf(kids), searchChannels(lineup, "  KIDS "))
    }

    @Test
    fun `an empty query lists no channels, and the list is capped`() {
        assertTrue(searchChannels(lineup, " ").isEmpty())
        assertEquals(2, searchChannels(lineup, "n", limit = 2).size)
    }

    @Test
    fun `a channel in the lineup twice is listed once`() {
        assertEquals(listOf(kids), searchChannels(lineup + kids, "kids"))
    }

    private fun hit(id: String, title: String, start: Long, stop: Long) =
        GuideHit(portal = "a", channelId = id, channelName = "Channel $id", start = start, stop = stop, title = title)

    @Test
    fun `programmes on now come first in the server's order, later ones soonest first, past ones dropped`() {
        val now = 1_000L
        val past = hit("1", "Morning News", 100, 900)
        val onA = hit("2", "News at Ten", 950, 1_200)
        val onB = hit("1", "News Hour", 990, 1_100)
        val later2 = hit("3", "News Tonight", 5_000, 6_000)
        val later1 = hit("4", "News Update", 2_000, 2_300)
        val sections = programmeSections(listOf(past, onA, later2, onB, later1), now)
        assertEquals(listOf(onA, onB), sections.onNow)
        assertEquals(listOf(later1, later2), sections.later)
        assertFalse(sections.isEmpty)
        assertTrue(programmeSections(listOf(past), now).isEmpty)
    }

    @Test
    fun `a programme ending now is over, one starting now is on`() {
        val sections = programmeSections(listOf(hit("1", "Ending", 0, 1_000), hit("2", "Starting", 1_000, 2_000)), 1_000)
        assertEquals(listOf("Starting"), sections.onNow.map { it.title })
        assertTrue(sections.later.isEmpty())
    }

    @Test
    fun `a hit finds its lineup channel and becomes a programme for its details`() {
        val h = hit("2", "News at Ten", 950, 1_200).copy(desc = "The day's news.")
        assertEquals(news24, hitChannel(h, lineup))
        assertNull(hitChannel(h.copy(portal = "b"), lineup))
        val programme = hitProgramme(h)
        assertEquals(950L, programme.start)
        assertEquals("The day's news.", programme.desc)
    }

    @Test
    fun `a programme group shows five until Show all`() {
        val hits = (1..8).map { hit("$it", "News $it", 2_000L + it, 3_000L + it) }
        assertEquals(5, shownHits(hits, all = false).size)
        assertEquals(8, shownHits(hits, all = true).size)
        assertEquals("Show all 8", moreHits(8, all = false))
        assertNull(moreHits(8, all = true))
        assertNull(moreHits(5, all = false))
    }

    @Test
    fun `the server is asked from two characters`() {
        assertFalse(asksServer("n"))
        assertFalse(asksServer(" n "))
        assertTrue(asksServer("ne"))
    }

    @Test
    fun `nothing found only once every section has answered empty`() {
        val empty = ProgrammeSections(emptyList(), emptyList())
        assertTrue(nothingFound(emptyList(), empty, 0, settled = true))
        assertFalse(nothingFound(emptyList(), empty, 0, settled = false))
        assertFalse(nothingFound(listOf(kids), empty, 0, settled = true))
        assertFalse(nothingFound(emptyList(), empty, 3, settled = true))
    }

    @Test
    fun `Words is the default match, listed first`() {
        assertEquals(GuideMode.WORDS, SEARCH_MODES.first().first)
        assertEquals(listOf("Words", "Starts with", "Contains", "Exact", "Regex"), SEARCH_MODES.map { it.second })
    }
}
