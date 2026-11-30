package cc.selfhosters.stbproxy.ui.picker

import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.ZapScope
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.Programme
import cc.selfhosters.stbproxy.data.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/** Live TV's On Demand-like layout (rows, hero, zap scopes) and the show tile's text. */
class LiveTvLayoutLogicTest {

    private val now: Instant = Instant.parse("2026-01-10T20:00:00Z")

    private fun channel(
        id: String,
        name: String,
        number: String,
        blocks: List<String> = emptyList(),
        genre: String? = null,
        favourite: Boolean = false,
        blockFavourites: List<String> = emptyList(),
        portal: String = "1",
    ) = Channel(
        portal = portal,
        channelId = id,
        name = name,
        url = "/play/$portal/$id",
        number = number,
        blocks = blocks,
        genre = genre,
        epgId = "epg$id",
        favourite = favourite,
        blockFavourites = blockFavourites,
    )

    private val sportsOne = channel("1", "Sports One", "101", listOf("Sports"), "Sports")
    private val sportsTwo = channel("2", "Sports Two", "102", listOf("Sports"), "Sports", favourite = true)
    private val newsOne = channel("3", "News One", "201", listOf("News"), "News", blockFavourites = listOf("News"))
    private val kidsOne = channel("4", "Kids One", "301", listOf("Kids", "News"), "Kids", favourite = true)
    private val loose = channel("5", "Local", "901")
    private val channels = listOf(sportsOne, sportsTwo, newsOne, kidsOne, loose)
    private val blocks = listOf("Kids", "News", "Sports")
    private val rail = blockRail(blocks, channels)

    private fun airing(title: String, startMins: Long, stopMins: Long, next: String? = null) = NowNext(
        now = Programme(title, now.plusSeconds(startMins * 60), now.plusSeconds(stopMins * 60)),
        next = next?.let { Programme(it, now.plusSeconds(stopMins * 60), now.plusSeconds((stopMins + 30) * 60)) },
    )

    // ---- rows ----

    @Test
    fun `the All view leads with Favourites, then a row per group in rail order`() {
        val shelves = liveShelves(GroupMode.BLOCKS, rail, channels, ChannelFilter.ALL)
        assertEquals(listOf(FAVOURITES_SHELF, "Kids", "News", "Sports", OTHER_BLOCK), shelves.map { it.title })
        assertEquals(listOf(null, "Kids", "News", "Sports", OTHER_BLOCK), shelves.map { it.group })
        assertEquals(listOf(sportsTwo, kidsOne), shelves.first().channels)
        // Favourites first within a row too.
        assertEquals(listOf(sportsTwo, sportsOne), shelves.first { it.title == "Sports" }.channels)
        assertEquals(listOf(kidsOne, newsOne), shelves.first { it.title == "News" }.channels)
    }

    @Test
    fun `no favourites, no Favourites row`() {
        val plain = channels.map { it.copy(favourite = false) }
        val shelves = liveShelves(GroupMode.BLOCKS, blockRail(blocks, plain), plain, ChannelFilter.ALL)
        assertEquals(listOf("Kids", "News", "Sports", OTHER_BLOCK), shelves.map { it.title })
    }

    @Test
    fun `a filter narrows every row, drops empty ones and the Favourites row`() {
        val favourites = liveShelves(GroupMode.BLOCKS, rail, channels, ChannelFilter.FAVOURITES)
        assertEquals(listOf("Kids", "News", "Sports"), favourites.map { it.title })
        assertEquals(listOf(sportsTwo), favourites.first { it.title == "Sports" }.channels)

        val blockFaves = liveShelves(GroupMode.BLOCKS, rail, channels, ChannelFilter.BLOCK_FAVOURITES)
        assertEquals(listOf("News"), blockFaves.map { it.title })
        assertEquals(listOf(newsOne), blockFaves.single().channels)
    }

    @Test
    fun `in genre mode the rows are the genres`() {
        val shelves = liveShelves(GroupMode.GENRES, genreRail(channels), channels, ChannelFilter.ALL)
        assertEquals(listOf(FAVOURITES_SHELF, "Kids", "News", "Sports", OTHER_BLOCK), shelves.map { it.title })
        assertEquals(listOf(kidsOne), shelves.first { it.title == "Kids" }.channels)
        assertEquals(listOf(newsOne), shelves.first { it.title == "News" }.channels)
    }

    @Test
    fun `with a portal chosen the rows hold only its channels`() {
        val other = channel("6", "Other Sports", "401", listOf("Sports"), "Sports", portal = "2")
        val all = channels + other
        val rail2 = portalGroupRail(GroupMode.BLOCKS, blocks, all, "2")
        val shelves = liveShelves(GroupMode.BLOCKS, rail2, channelsOfPortal(all, "2"), ChannelFilter.ALL)
        assertEquals(listOf("Sports"), shelves.map { it.title })
        assertEquals(listOf(other), shelves.single().channels)
    }

    // ---- hero ----

    @Test
    fun `the hero is a favourite on now when one is, else any channel on now`() {
        val guide = mapOf(
            "epg1" to airing("Match", -10, 80),
            "epg2" to airing("Highlights", -5, 25),
        )
        assertEquals(sportsTwo, liveHeroChannel(channels, guide, now, ChannelFilter.ALL))
        val noFavOn = mapOf("epg1" to airing("Match", -10, 80))
        assertEquals(sportsOne, liveHeroChannel(channels, noFavOn, now, ChannelFilter.ALL))
        assertNull(liveHeroChannel(channels, emptyMap(), now, ChannelFilter.ALL))
    }

    @Test
    fun `the hero keeps to the filter`() {
        val guide = mapOf("epg1" to airing("Match", -10, 80), "epg3" to airing("Bulletin", -10, 20))
        assertEquals(newsOne, liveHeroChannel(channels, guide, now, ChannelFilter.BLOCK_FAVOURITES))
        assertNull(liveHeroChannel(channels, guide, now, ChannelFilter.FAVOURITES))
    }

    // ---- zap scopes ----

    @Test
    fun `the Favourites row zaps through the favourites shown, in order`() {
        val scope = liveLaunchScope(GroupMode.BLOCKS, sportsTwo, null, "1", listOf(kidsOne, sportsTwo))
        assertEquals(ZapScope.Channels(listOf("1:4", "1:2"), FAVOURITES_SHELF), scope)
    }

    @Test
    fun `a group row or grid zaps through the group, kept to the portal`() {
        assertEquals(ZapScope.Group("News", "News", "1"), liveLaunchScope(GroupMode.BLOCKS, kidsOne, "News", "1"))
        assertEquals(ZapScope.Group("Kids", "Kids", null), liveLaunchScope(GroupMode.BLOCKS, kidsOne, ALL_GROUPS, null))
        assertEquals(ZapScope.Group(OTHER_BLOCK, OTHER_BLOCK, null), liveLaunchScope(GroupMode.BLOCKS, loose, null, null))
        assertEquals(ZapScope.Group("Kids", "Kids", "1"), liveLaunchScope(GroupMode.GENRES, kidsOne, "News", "1"))
    }

    // ---- show tile text ----

    @Test
    fun `time left reads in hours and minutes past the hour`() {
        assertEquals("1h 50m left", timeLeftLabel(now.plusSeconds(110 * 60), now))
        assertEquals("1h 0m left", timeLeftLabel(now.plusSeconds(60 * 60), now))
        assertEquals("59 min left", timeLeftLabel(now.plusSeconds(59 * 60 + 30), now))
        assertEquals("0 min left", timeLeftLabel(now.minusSeconds(60), now))
        assertNull(timeLeftLabel(null, now))
    }

    @Test
    fun `the tile shows the programme big, else the channel's name`() {
        assertEquals("Match", showTileHeadline(sportsOne, airing("Match", -10, 80)))
        assertEquals("Sports One", showTileHeadline(sportsOne, null))
        assertEquals("Sports One", showTileHeadline(sportsOne, NowNext(now = Programme(" ", now))))
    }

    @Test
    fun `the tile's meta line is time left and what's next, or no guide data`() {
        assertEquals("1h 20m left · Next Studio", showTileMeta(airing("Match", -10, 80, "Studio"), now))
        assertEquals("25 min left", showTileMeta(airing("Match", -5, 25), now))
        assertEquals("Next Studio", showTileMeta(NowNext(Programme("Match", now), Programme("Studio", now)), now))
        assertEquals("On now", showTileMeta(NowNext(now = Programme("Match", now)), now))
        assertEquals(NO_GUIDE_DATA, showTileMeta(null, now))
        assertEquals(NO_GUIDE_DATA, showTileMeta(NowNext(next = Programme("Studio", now)), now))
    }
}
