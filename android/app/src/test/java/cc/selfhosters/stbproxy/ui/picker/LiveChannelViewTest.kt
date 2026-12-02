package cc.selfhosters.stbproxy.ui.picker

import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Multiview's channel picker shows (Live TV's tabs, plus its search) for a set of choices, and where TV focus lands. */
class LiveChannelViewTest {

    private fun channel(
        id: String,
        name: String,
        blocks: List<String> = emptyList(),
        genre: String? = null,
        favourite: Boolean = false,
        portal: String = "a",
        portalName: String = "Portal A",
    ) = Channel(
        portal = portal,
        channelId = id,
        name = name,
        url = "/play/$portal/$id",
        number = id,
        blocks = blocks,
        genre = genre,
        favourite = favourite,
        portalName = portalName,
    )

    private val sportsA = channel("1", "Sports A", listOf("Sports"), "Sports", favourite = true)
    private val newsA = channel("2", "News A", listOf("News"), "News")
    private val sportsB = channel("3", "Sports B", listOf("Sports"), "Sports", portal = "b", portalName = "Portal B")
    private val kidsB = channel("4", "Kids B", listOf("Kids"), "Kids", portal = "b", portalName = "Portal B")
    private val lineup = listOf(sportsA, newsA, sportsB, kidsB)
    private val blocks = listOf("Kids", "News", "Sports")

    private fun view(
        portalPref: String? = null,
        active: String? = ALL_GROUPS,
        query: String = "",
        blockFavouritesOnly: Boolean = false,
        recent: List<String> = emptyList(),
        mode: GroupMode = GroupMode.BLOCKS,
        blockList: List<String> = blocks,
    ) = pickerTabView(mode, blockList, lineup, portalPref, active, blockFavouritesOnly, query, recent)

    @Test
    fun `every portal is offered, and all channels show without a choice`() {
        val v = view()
        assertEquals(listOf("a", "b"), v.portals.map { it.id })
        assertNull(v.portal)
        assertEquals(lineup, v.channels)
        assertEquals(listOf("Kids", "News", "Sports"), v.rail.map { it.name })
    }

    @Test
    fun `a chosen portal keeps its channels and only the groups it has`() {
        val v = view(portalPref = "b")
        assertEquals("b", v.portal)
        assertEquals(listOf(sportsB, kidsB), v.channels)
        assertEquals(listOf("Kids", "Sports"), v.rail.map { it.name })
        assertEquals(listOf(1, 1), v.rail.map { it.count })
    }

    @Test
    fun `a saved portal no longer in the lineup falls back to all`() {
        assertNull(view(portalPref = "gone").portal)
    }

    @Test
    fun `the All chip shows a row per group, Favourites first, and no grid`() {
        val v = view()
        assertTrue(v.showAll)
        assertEquals(listOf(FAVOURITES_SHELF, "Kids", "News", "Sports"), v.shelves.map { it.title })
        assertTrue(v.grid.isEmpty())
    }

    @Test
    fun `a group chip shows that group's grid, favourites first`() {
        val v = view(active = "Sports")
        assertFalse(v.showAll)
        assertEquals(listOf(sportsA, sportsB), v.grid)
        assertTrue(v.shelves.isEmpty())
    }

    @Test
    fun `a group the chosen portal lacks falls back to All`() {
        val v = view(portalPref = "b", active = "News")
        assertEquals(ALL_GROUPS, v.activeGroup)
        assertTrue(v.showAll)
    }

    @Test
    fun `search spans every group of the chosen portal, whatever the tab`() {
        val v = view(portalPref = "a", active = "News", query = "sports")
        assertTrue(v.searching)
        assertFalse(v.showAll)
        assertEquals(listOf(sportsA), v.grid)
        assertTrue(v.shelves.isEmpty())
    }

    @Test
    fun `search finds a channel by its number`() {
        assertEquals(listOf(kidsB), view(query = "4").grid)
    }

    @Test
    fun `the Favourites tab narrows to the favourites`() {
        assertEquals(listOf(sportsA), view(active = FAVOURITES_TAB).grid)
    }

    @Test
    fun `Recent lists the portal's recent channels newest first`() {
        val keys = listOf("b/3", "a/2", "a/1")
        val v = view(active = RECENT_TAB, recent = keys)
        assertTrue(v.showingRecent)
        assertFalse(v.showAll)
        assertEquals(listOf(sportsB, newsA, sportsA), v.grid)
        assertEquals(listOf(newsA, sportsA), view(portalPref = "a", active = RECENT_TAB, recent = keys).grid)
    }

    @Test
    fun `the All view leads with a Recent row, newest first, above Favourites`() {
        val v = view(recent = listOf("b/4", "a/2"))
        assertEquals(listOf(RECENT_SHELF, FAVOURITES_SHELF, "Kids", "News", "Sports"), v.shelves.map { it.title })
        val recent = v.shelves.first()
        assertTrue(recent.recent)
        assertNull(recent.group)
        assertEquals(listOf(kidsB, newsA), recent.channels)
        assertFalse(v.shelves[1].recent)
    }

    @Test
    fun `the Recent row keeps to the chosen portal and goes when nothing is left`() {
        assertEquals(listOf(newsA), view(portalPref = "a", recent = listOf("b/4", "a/2")).shelves.first().channels)
        assertEquals(FAVOURITES_SHELF, view(portalPref = "a", recent = listOf("b/4")).shelves.first().title)
        assertEquals(FAVOURITES_SHELF, view(recent = emptyList()).shelves.first().title)
    }

    @Test
    fun `the Recent row skips channels gone from the lineup`() {
        assertEquals(listOf(sportsB), view(recent = listOf("x/9", "b/3")).shelves.first().channels)
    }

    @Test
    fun `a search hides the rows, Recent with them`() {
        val v = view(query = "news", recent = listOf("a/1"))
        assertTrue(v.shelves.none { it.recent })
    }

    @Test
    fun `liveShelves without recents has no Recent row`() {
        val shelves = liveShelves(GroupMode.BLOCKS, blockRail(blocks, lineup), lineup, ChannelFilter.ALL)
        assertTrue(shelves.none { it.recent })
    }

    @Test
    fun `focus returns to a channel in the Recent row first`() {
        assertEquals(LiveFocusTarget(0, 0, true), liveFocusTarget(view(recent = listOf("b/3", "a/1")), "b/3"))
    }

    @Test
    fun `without Blocks the view groups by Genre`() {
        val v = view(blockList = emptyList())
        assertEquals(GroupMode.GENRES, v.mode)
        assertEquals(listOf("Kids", "News", "Sports"), v.rail.map { it.name })
    }

    @Test
    fun `focus lands on the given channel's card, in its row or the grid`() {
        assertEquals(LiveFocusTarget(3, 1, true), liveFocusTarget(view(), "b/3"))
        assertEquals(LiveFocusTarget(0, 0, true), liveFocusTarget(view(), "a/1"))
        assertEquals(LiveFocusTarget(0, 1, true), liveFocusTarget(view(active = "Sports"), "b/3"))
    }

    @Test
    fun `focus falls back to the first card when the channel is not shown`() {
        assertEquals(LiveFocusTarget(0, 0, false), liveFocusTarget(view(), null))
        assertEquals(LiveFocusTarget(0, 0, false), liveFocusTarget(view(active = "Kids"), "a/1"))
    }

    @Test
    fun `under All focus only lands on a section's first rows`() {
        val many = (1..6).map { channel("$it", "Sport $it", listOf("Sports")) }
        val v = pickerTabView(GroupMode.BLOCKS, listOf("Sports"), many, null, ALL_GROUPS, false, "", emptyList())
        assertEquals(LiveFocusTarget(0, 3, true), liveFocusTarget(v, "a/4"))
        assertEquals(LiveFocusTarget(0, 0, false), liveFocusTarget(v, "a/5"))
        assertEquals(LiveFocusTarget(0, 4, true), liveFocusTarget(view = pickerTabView(GroupMode.BLOCKS, listOf("Sports"), many, null, "Sports", false, "", emptyList()), key = "a/5"))
    }

    @Test
    fun `a row's place in the list counts each section's title, heads and See all`() {
        // Favourites (1), Kids (1), News (1), Sports (2): title + heads + rows each.
        val all = view()
        assertEquals(2, liveListIndex(all, LiveFocusTarget(0, 0, true)))
        assertEquals(12, liveListIndex(all, LiveFocusTarget(3, 1, true)))
        // A tab: the column heads, then its rows.
        assertEquals(2, liveListIndex(view(active = "Sports"), LiveFocusTarget(0, 1, true)))
        val many = (1..6).map { channel("$it", "Sport $it", listOf("Sports"), favourite = it == 1) }
        val v = pickerTabView(GroupMode.BLOCKS, listOf("Sports"), many, null, ALL_GROUPS, false, "", emptyList())
        // Favourites: title, heads, 1 row; Sports: title, heads, 4 rows, See all.
        assertEquals(3 + 2 + LIST_SHELF_ROWS, liveSeeAllIndex(v, 1))
        assertEquals(-1, liveSeeAllIndex(v, 0))
    }
}
