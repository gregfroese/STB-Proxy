package cc.selfhosters.stbproxy.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The browse screens' tab row (what goes behind More) and the Filter's dot. */
class BrowseTabsLogicTest {

    private val fixed = listOf(BrowseTab("all", "All"), BrowseTab("fav", "Favourites"))
    private fun groups(n: Int) = (1..n).map { BrowseTab("g$it", "Group $it", it) }

    @Test
    fun `up to eight groups all show as tabs, with no More`() {
        val strip = tabStrip(fixed, groups(8), selected = "all")
        assertEquals(10, strip.tabs.size)
        assertTrue(strip.more.isEmpty())
        assertEquals("More", strip.moreLabel)
    }

    @Test
    fun `one group over the limit isn't worth a More`() {
        val strip = tabStrip(fixed, groups(9), selected = "all")
        assertEquals(11, strip.tabs.size)
        assertTrue(strip.more.isEmpty())
    }

    @Test
    fun `past that, the first eight show and the rest go behind More, in order, with counts`() {
        val strip = tabStrip(fixed, groups(12), selected = "all")
        assertEquals(fixed + groups(8), strip.tabs)
        assertEquals(listOf("g9", "g10", "g11", "g12"), strip.more.map { it.key })
        assertEquals(listOf(9, 10, 11, 12), strip.more.map { it.count })
        assertEquals("More", strip.moreLabel)
        assertFalse(strip.moreSelected)
    }

    @Test
    fun `a selected group behind More names the More tab`() {
        val strip = tabStrip(fixed, groups(12), selected = "g11")
        assertEquals("Group 11", strip.moreLabel)
        assertTrue(strip.moreSelected)
        // A shown group selected leaves More as it is.
        assertFalse(tabStrip(fixed, groups(12), selected = "g2").moreSelected)
    }

    @Test
    fun `Live TV's Filter dot shows for Genres (when Blocks are offered), Block favourites or a portal`() {
        assertFalse(liveFiltersChanged(LiveFilters(false, false, null), groupByOffered = true))
        assertTrue(liveFiltersChanged(LiveFilters(true, false, null), groupByOffered = true))
        // Without Blocks, Genres is the only grouping: not a choice made.
        assertFalse(liveFiltersChanged(LiveFilters(true, false, null), groupByOffered = false))
        assertTrue(liveFiltersChanged(LiveFilters(false, true, null), groupByOffered = true))
        assertTrue(liveFiltersChanged(LiveFilters(false, false, "b"), groupByOffered = true))
    }

    @Test
    fun `On Demand's and the Guide's Filter dots`() {
        assertFalse(onDemandFiltersChanged(sortIsDefault = true, portal = null))
        assertTrue(onDemandFiltersChanged(sortIsDefault = false, portal = null))
        assertTrue(onDemandFiltersChanged(sortIsDefault = true, portal = "a"))

        assertFalse(guideFiltersChanged(groupByGenres = false, groupByOffered = true, portal = null, hideNoGuide = false))
        assertTrue(guideFiltersChanged(groupByGenres = true, groupByOffered = true, portal = null, hideNoGuide = false))
        assertFalse(guideFiltersChanged(groupByGenres = true, groupByOffered = false, portal = null, hideNoGuide = false))
        assertTrue(guideFiltersChanged(groupByGenres = false, groupByOffered = true, portal = "a", hideNoGuide = false))
        assertTrue(guideFiltersChanged(groupByGenres = false, groupByOffered = true, portal = null, hideNoGuide = true))
    }

    @Test
    fun `counts read naturally`() {
        assertEquals("1 channel", countLabel(1, "channel", "channels"))
        assertEquals("45 channels", countLabel(45, "channel", "channels"))
        assertEquals("0 channels", countLabel(0, "channel", "channels"))
    }
}
