package cc.selfhosters.stbproxy.ui.home

import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.Programme
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class HomeLogicTest {

    private val now = Instant.ofEpochSecond(10_000)

    private fun channel(id: String, fav: Boolean = false, blocks: List<String> = emptyList(), epg: String? = "e$id") =
        Channel(
            portal = "p",
            channelId = id,
            name = "Channel $id",
            url = "/play/p/$id",
            number = id,
            epgId = epg,
            blocks = blocks,
            favourite = fav,
        )

    private fun airing(minsLeft: Long) = NowNext(
        now = Programme("Show", now.minusSeconds(600), now.plusSeconds(minsLeft * 60)),
    )

    @Test
    fun `the hero is the favourite with the most time left`() {
        val channels = listOf(channel("1", fav = true), channel("2", fav = true), channel("3"))
        val guide = mapOf("e1" to airing(10), "e2" to airing(50), "e3" to airing(90))
        assertEquals("2", featuredChannel(channels, guide, now)?.channelId)
    }

    @Test
    fun `without favourites on air the hero is the first channel with guide data`() {
        val channels = listOf(channel("5"), channel("3"), channel("4", epg = null))
        val guide = mapOf("e5" to airing(10), "e3" to airing(5))
        assertEquals("3", featuredChannel(channels, guide, now)?.channelId)
    }

    @Test
    fun `no guide data means no hero`() {
        assertNull(featuredChannel(listOf(channel("1", fav = true)), emptyMap(), now))
    }

    @Test
    fun `a programme that already ended is not on now`() {
        val ended = NowNext(now = Programme("Old", now.minusSeconds(3600), now.minusSeconds(60)))
        assertNull(airing(channel("1"), mapOf("e1" to ended), now))
    }

    @Test
    fun `once a programme ends the next one is on now, so the channel stays on Home`() {
        val snapshot = NowNext(
            now = Programme("Old", now.minusSeconds(3600), now.minusSeconds(60)),
            next = Programme("New", now.minusSeconds(60), now.plusSeconds(1800)),
        )
        assertEquals("New", airing(channel("1"), mapOf("e1" to snapshot), now)?.now?.title)
        assertEquals("1", featuredChannel(listOf(channel("1", fav = true)), mapOf("e1" to snapshot), now)?.channelId)
    }

    @Test
    fun `on now rows skip Blocks with nothing on`() {
        val channels = listOf(channel("1", blocks = listOf("News")), channel("2", blocks = listOf("Kids")))
        val rows = onNowByBlock(listOf("News", "Kids", "Empty"), channels, mapOf("e1" to airing(5)), now)
        assertEquals(listOf("News"), rows.map { it.first })
    }

    @Test
    fun `recently added splits into movies and series`() {
        val items = listOf(
            OnDemandItem(portal = "p", id = "1", kind = OnDemandItem.MOVIE),
            OnDemandItem(portal = "p", id = "2", kind = OnDemandItem.SERIES),
        )
        val (movies, series) = splitByKind(items)
        assertEquals(listOf("1"), movies.map { it.id })
        assertEquals(listOf("2"), series.map { it.id })
    }

    @Test
    fun `a card plays in its row's Block when it belongs to it`() {
        val c = channel("1", blocks = listOf("News", "Sports"))
        assertEquals("Sports", homeLaunchBlock(c, "Sports"))
        assertEquals("News", homeLaunchBlock(c, "Kids"))
        assertEquals("Other", homeLaunchBlock(channel("2")))
    }
}
