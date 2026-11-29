package cc.selfhosters.stbproxy.data

import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.ui.player.passedThrough
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class RecentChannelsTest {

    private fun ch(id: String, portal: String = "p1") =
        Channel(portal = portal, channelId = id, name = "Channel $id", url = "/play/$portal/$id")

    private val lineup = (1..9).map { ch(it.toString()) }

    @Test
    fun `newest first, a revisit moves to the front, at most six kept`() {
        var keys = emptyList<String>()
        listOf("1", "2", "3", "2").forEach { keys = pushRecent(keys, "p1/$it") }
        assertEquals(listOf("p1/2", "p1/3", "p1/1"), keys)

        (4..9).forEach { keys = pushRecent(keys, "p1/$it") }
        assertEquals(listOf("p1/9", "p1/8", "p1/7", "p1/6", "p1/5", "p1/4"), keys)
    }

    @Test
    fun `shown list leaves out the playing channel and gone channels, five at most`() {
        val keys = listOf("p1/9", "p1/8", "gone/1", "p1/7", "p1/6", "p1/5", "p1/4")
        assertEquals(
            listOf("8", "7", "6", "5", "4"),
            recentChannels(keys, lineup, current = ch("9")).map { it.channelId },
        )
        assertEquals(
            listOf("9", "8", "7", "6", "5"),
            recentChannels(keys, lineup).map { it.channelId },
        )
    }

    @Test
    fun `same channel id on two portals stays apart`() {
        val both = listOf(ch("1", "main"), ch("1", "backup"))
        val keys = pushRecent(pushRecent(emptyList(), "main/1"), "backup/1")
        assertEquals(listOf("backup", "main"), recentChannels(keys, both).map { it.portal })
    }

    @Test
    fun `history is kept per account and survives a restart`() {
        val storage = FakeAccountStorage(usernames = listOf("a", "b"))
        val store = RecentChannels(storage)
        store.record("a", ch("1"))
        store.record("a", ch("2"))
        store.record("b", ch("3"))
        store.record(null, ch("4"))

        val reopened = RecentChannels(storage)
        assertEquals(listOf("p1/2", "p1/1"), reopened.keys("a"))
        assertEquals(listOf("p1/3"), reopened.keys("b"))
        assertEquals(listOf("p1/4"), reopened.keys(null))
        assertEquals(listOf("p1/2", "p1/1"), reopened.byAccount.value["a"])
    }

    @Test
    fun `clear empties one account only`() {
        val storage = FakeAccountStorage(usernames = listOf("a", "b"))
        val store = RecentChannels(storage)
        store.record("a", ch("1"))
        store.record("b", ch("2"))
        store.clear("a")

        assertEquals(emptyList<String>(), RecentChannels(storage).keys("a"))
        assertEquals(listOf("p1/2"), RecentChannels(storage).keys("b"))
    }

    @Test
    fun `restore puts back the history from before a quick zap`() {
        val store = RecentChannels(FakeAccountStorage(usernames = listOf("a")))
        store.record("a", ch("1"))
        val before = store.keys("a")
        store.record("a", ch("2"))
        store.restore("a", before)
        store.record("a", ch("3"))
        assertEquals(listOf("p1/3", "p1/1"), store.keys("a"))
    }

    @Test
    fun `a channel left within five seconds was only passed through`() {
        val t = Instant.parse("2026-11-29T22:00:00Z")
        assertTrue(passedThrough(t, t.plusSeconds(4)))
        assertFalse(passedThrough(t, t.plusSeconds(5)))
    }
}
