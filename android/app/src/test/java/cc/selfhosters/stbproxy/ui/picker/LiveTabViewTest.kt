package cc.selfhosters.stbproxy.ui.picker

import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.recentKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Live TV's tabs (All, Favourites, Recent, each group) and the Filter's Show and portal. */
class LiveTabViewTest {

    private fun channel(
        id: String,
        blocks: List<String>,
        genre: String,
        favourite: Boolean = false,
        blockFavourites: List<String> = emptyList(),
        portal: String = "a",
    ) = Channel(
        portal = portal,
        channelId = id,
        name = "Channel $id",
        url = "/play/$portal/$id",
        number = id,
        blocks = blocks,
        genre = genre,
        favourite = favourite,
        blockFavourites = blockFavourites,
        portalName = "Portal ${portal.uppercase()}",
    )

    private val news1 = channel("1", listOf("Main"), "News", favourite = true)
    private val news2 = channel("2", listOf("Main"), "News", blockFavourites = listOf("Main"))
    private val sport = channel("3", listOf("Main", "Backup"), "Sports")
    private val kids = channel("4", listOf("Backup"), "Kids", portal = "b")
    private val lineup = listOf(news1, news2, sport, kids)
    private val blocks = listOf("Backup", "Main")

    private fun view(
        tab: String? = ALL_GROUPS,
        blockFavouritesOnly: Boolean = false,
        portal: String? = null,
        mode: GroupMode = GroupMode.BLOCKS,
        recent: List<String> = emptyList(),
    ) = liveTabView(mode, blocks, lineup, portal, tab, blockFavouritesOnly, recent)

    @Test
    fun `All is the rows, Recent and the groups' with no grid`() {
        val v = view(recent = listOf(recentKey(sport)))
        assertTrue(v.showAll)
        assertTrue(v.grid.isEmpty())
        assertTrue(v.shelves.any { it.recent })
        assertEquals(listOf("Backup", "Main"), liveGroupTabs(v).map { it.key })
        // Every channel once, however many groups it is in.
        assertEquals(4, liveTabCount(v))
    }

    @Test
    fun `Favourites is a grid of the starred channels`() {
        val v = view(tab = FAVOURITES_TAB)
        assertFalse(v.showAll)
        assertEquals(FAVOURITES_TAB, v.activeGroup)
        assertEquals(listOf(news1), v.grid)
        assertEquals(1, liveTabCount(v))
    }

    @Test
    fun `Recent is a grid of the channels last watched`() {
        val v = view(tab = RECENT_TAB, recent = listOf(recentKey(kids), recentKey(news2)))
        assertTrue(v.showingRecent)
        assertEquals(listOf(kids, news2), v.grid)
    }

    @Test
    fun `a group's tab is its grid, favourites first`() {
        val v = view(tab = "Main")
        assertEquals("Main", v.activeGroup)
        assertEquals(listOf(news1, news2, sport), v.grid)
        assertEquals(3, liveTabCount(v))
    }

    @Test
    fun `Show Block favourites keeps every tab to them`() {
        assertEquals(listOf(news2), view(tab = "Main", blockFavouritesOnly = true).grid)
        assertEquals(1, view(tab = "Main", blockFavouritesOnly = true).groupCounts["Main"])
    }

    @Test
    fun `a portal keeps the tabs to its channels and groups`() {
        val v = view(portal = "b")
        assertEquals("b", v.portal)
        assertEquals(listOf("Backup"), liveGroupTabs(v).map { it.key })
        assertEquals(1, liveTabCount(v))
    }

    @Test
    fun `a tab the lineup no longer has falls back to All`() {
        assertEquals(ALL_GROUPS, view(tab = "Gone").activeGroup)
        // Main isn't one of portal b's groups.
        assertEquals(ALL_GROUPS, view(tab = "Main", portal = "b").activeGroup)
        // Favourites and Recent always stay.
        assertEquals(FAVOURITES_TAB, view(tab = FAVOURITES_TAB, portal = "b").activeGroup)
    }

    @Test
    fun `grouping by Genres makes the genres the tabs`() {
        val v = view(mode = GroupMode.GENRES, tab = "News")
        assertEquals(listOf("Kids", "News", "Sports"), liveGroupTabs(v).map { it.key }.sorted())
        assertEquals(listOf(news1, news2), v.grid)
    }

    @Test
    fun `the fixed tabs are All, Favourites and Recent`() {
        assertEquals(listOf(ALL_GROUPS, FAVOURITES_TAB, RECENT_TAB), liveFixedTabs().map { it.key })
    }
}
