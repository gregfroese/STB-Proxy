package cc.selfhosters.stbproxy.ui.guide

import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.GuideProgramme
import cc.selfhosters.stbproxy.ui.picker.ALL_GROUPS
import cc.selfhosters.stbproxy.ui.picker.FAVOURITES_TAB
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** The Guide's tabs, its "Channels without a guide: Hide", time control and title line. */
class GuideTabLogicTest {

    private fun channel(id: String, blocks: List<String>, genre: String, favourite: Boolean = false, portal: String = "a") = Channel(
        portal = portal,
        channelId = id,
        name = "Channel $id",
        url = "/play/$portal/$id",
        number = id,
        blocks = blocks,
        genre = genre,
        favourite = favourite,
        portalName = "Portal ${portal.uppercase()}",
    )

    private val one = channel("1", listOf("Main"), "News", favourite = true)
    private val two = channel("2", listOf("Main"), "Sports")
    private val three = channel("3", listOf("Backup"), "News", portal = "b")
    private val lineup = listOf(one, two, three)
    private val blocks = listOf("Backup", "Main")

    @Test
    fun `All is the whole lineup in its order, Favourites the starred, a Block its channels`() {
        assertEquals(lineup, guideTabView(GroupMode.BLOCKS, blocks, lineup, null, ALL_GROUPS).channels)
        assertEquals(listOf(one), guideTabView(GroupMode.BLOCKS, blocks, lineup, null, FAVOURITES_TAB).channels)
        assertEquals(listOf(one, two), guideTabView(GroupMode.BLOCKS, blocks, lineup, null, "Main").channels)
        assertEquals(listOf(one, three), guideTabView(GroupMode.GENRES, blocks, lineup, null, "News").channels)
    }

    @Test
    fun `the tabs are All, Favourites, then each group with its count`() {
        assertEquals(listOf(ALL_GROUPS, FAVOURITES_TAB), guideFixedTabs().map { it.key })
        val view = guideTabView(GroupMode.BLOCKS, blocks, lineup, null, null)
        assertEquals(listOf("Backup" to 1, "Main" to 2), guideGroupTabs(view).map { it.key to it.count })
    }

    @Test
    fun `a portal keeps the Guide to its channels, and a group it lacks falls back to All`() {
        val view = guideTabView(GroupMode.BLOCKS, blocks, lineup, "b", "Main")
        assertEquals("b", view.portal)
        assertEquals(ALL_GROUPS, view.active)
        assertEquals(listOf(three), view.channels)
        // A portal no longer in the lineup is every portal again.
        assertNull(guideTabView(GroupMode.BLOCKS, blocks, lineup, "gone", null).portal)
    }

    @Test
    fun `Hide drops channels with nothing in the window, keeping those not loaded yet`() {
        val programme = GuideProgramme(0, 60, "News at Noon")
        val grid = mapOf(gridKey(one) to listOf(programme))
        assertEquals(listOf(one, three), withGuide(lineup, grid, empty = setOf(gridKey(two))))
        assertEquals(listOf(one), withGuide(lineup, grid + (gridKey(three) to emptyList()), empty = setOf(gridKey(two))))
    }

    private val zone = ZoneId.of("UTC")
    private val nowSec = ZonedDateTime.of(2026, 12, 1, 10, 5, 0, 0, zone).toEpochSecond()
    private fun time(sec: Long): String = java.time.Instant.ofEpochSecond(sec).atZone(zone).let { "${it.hour}:%02d".format(it.minute) }

    @Test
    fun `the time control says Now, Tonight, or the day and time of a page further on`() {
        assertEquals("Now", guideTimeLabel(null, nowSec, zone, ::time))
        val tonight = ZonedDateTime.of(2026, 12, 1, 18, 0, 0, 0, zone).toEpochSecond()
        assertEquals("Tonight", guideTimeLabel(tonight, nowSec, zone, ::time))
        val tomorrow = ZonedDateTime.of(2026, 12, 2, 0, 0, 0, 0, zone).toEpochSecond()
        assertEquals("Tomorrow 0:00", guideTimeLabel(tomorrow, nowSec, zone, ::time))
    }

    @Test
    fun `the title line counts channels and says when the guide was updated`() {
        assertEquals("45 channels · Updated 2 min ago", guideMeta(45, (nowSec - 120).toDouble(), nowSec))
        assertEquals("1 channel", guideMeta(1, null, nowSec))
        assertEquals("Updated just now", guideMeta(null, nowSec.toDouble(), nowSec))
        assertNull(guideMeta(null, null, nowSec))
    }
}
