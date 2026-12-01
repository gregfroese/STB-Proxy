package cc.selfhosters.stbproxy.ui.ondemand

import cc.selfhosters.stbproxy.data.model.OnDemandCategory
import cc.selfhosters.stbproxy.data.model.OnDemandDetail
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.data.model.OnDemandPage
import cc.selfhosters.stbproxy.data.model.OnDemandSeason
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** HD, vote counts, Season Episode counts and category chips (spec section 4). */
class OnDemandDataDisplayTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    @Test
    fun `vote counts read short`() {
        assertEquals("1 vote", votesText(1))
        assertEquals("950 votes", votesText(950))
        assertEquals("1.5k votes", votesText(1_530))
        assertEquals("12k votes", votesText(12_345))
        assertEquals("123k votes", votesText(123_456))
        assertEquals("1.2M votes", votesText(1_234_567))
    }

    @Test
    fun `the rating shows its vote count beside it`() {
        assertEquals("★ 7.5 · 12k votes", ratingLabel(7.5, 12_345))
        assertEquals("★ 7.5", ratingLabel(7.5, null))
        assertEquals("★ 7.5", ratingLabel(7.5, 0))
        assertNull(ratingLabel(null, 500))
    }

    @Test
    fun `the title page's facts carry the votes`() {
        val item = OnDemandItem(portal = "p1", id = "1", name = "Made Up", year = 1999, rating = 8.1)
        val detail = OnDemandDetail(portal = "p1", id = "1", durationMin = 120, votes = 2_400)
        assertEquals("1999 · 120 min · ★ 8.1 · 2.4k votes", detailFacts(item, detail))
    }

    @Test
    fun `Season tabs count their Episodes when the portal does`() {
        assertEquals("Season 2 · 10", seasonTabLabel(OnDemandSeason(id = "s2", number = 2, episodeCount = 10), 1))
        assertEquals("Season 3", seasonTabLabel(OnDemandSeason(id = "s3", episodeCount = 0), 2))
        assertEquals("Specials · 4", seasonTabLabel(OnDemandSeason(id = "s0", name = "Specials", episodeCount = 4), 0))
    }

    @Test
    fun `category chips are the named ones, in the title's order`() {
        val known = listOf(
            OnDemandCategory(id = "drama", name = "Drama"),
            OnDemandCategory(id = "comedy", name = "Comedy"),
        )
        assertEquals(
            listOf("Comedy", "Drama"),
            categoryChips(listOf("comedy", "hidden", "drama", "comedy"), known).map { it.name },
        )
        assertEquals(emptyList<OnDemandCategory>(), categoryChips(listOf("drama"), emptyList()))
    }

    @Test
    fun `hd and votes parse however the portal sent them, and are optional`() {
        val page = json.decodeFromString(
            OnDemandPage.serializer(),
            """{"items":[
                {"portal":"p1","id":1,"name":"A","hd":true,"votes":1200},
                {"portal":"p1","id":2,"name":"B","hd":"1","votes":"12,345"},
                {"portal":"p1","id":3,"name":"C","hd":0,"votes":null},
                {"portal":"p1","id":4,"name":"D"}
            ],"total":4}""",
        )
        assertEquals(listOf(true, true, false, null), page.items.map { it.hd })
        assertEquals(listOf(1200, 12_345, null, null), page.items.map { it.votes })
    }

    @Test
    fun `a detail from an older server still parses`() {
        val detail = json.decodeFromString(OnDemandDetail.serializer(), """{"portal":"p1","id":"9","name":"Old","rating":6.0}""")
        assertNull(detail.hd)
        assertNull(detail.votes)
        assertEquals("★ 6", ratingLabel(detail.rating, detail.votes))
    }
}
