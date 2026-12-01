package cc.selfhosters.stbproxy.ui.player

import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.ZapScope
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.Programme
import cc.selfhosters.stbproxy.data.epg.resolveNowNext
import cc.selfhosters.stbproxy.data.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class PlayerLogicTest {

    // ---- error classification (spec 2.6) ----

    @Test
    fun `503 is all-tuners-busy`() {
        val error = classifySourceError(SourceErrorInfo(isHttpResponse = true, responseCode = 503))
        assertEquals(PlaybackError.AllTunersBusy(), error)
    }

    @Test
    fun `503 carries the server's reason when it gives one`() {
        val body = """{"error": "All tuners are busy", "reason": "portal", "message": "Backup is at its limit of 3 streams"}"""
        val error = classifySourceError(SourceErrorInfo(isHttpResponse = true, responseCode = 503, body = body))
        assertEquals(PlaybackError.AllTunersBusy("Backup is at its limit of 3 streams"), error)
    }

    @Test
    fun `503 from an older server or with a non-JSON body has no reason`() {
        for (body in listOf(null, "", """{"error": "All tuners are busy"}""", "Service Unavailable")) {
            val error = classifySourceError(SourceErrorInfo(isHttpResponse = true, responseCode = 503, body = body))
            assertEquals(PlaybackError.AllTunersBusy(), error)
        }
    }

    @Test
    fun `302 is a redirect carrying its target`() {
        val error = classifySourceError(
            SourceErrorInfo(isHttpResponse = true, responseCode = 302, location = "http://portal/stream.m3u8"),
        )
        assertEquals(PlaybackError.RedirectingToPortal("http://portal/stream.m3u8"), error)
    }

    @Test
    fun `every 3xx redirect status maps to a redirect`() {
        listOf(301, 302, 303, 307, 308).forEach { code ->
            assertEquals(
                PlaybackError.RedirectingToPortal(null),
                classifySourceError(SourceErrorInfo(isHttpResponse = true, responseCode = code)),
            )
        }
    }

    private fun http(code: Int) = classifySourceError(SourceErrorInfo(isHttpResponse = true, responseCode = code))

    @Test
    fun `a missing channel, a refusal and a server failure each get their own error`() {
        assertEquals(PlaybackError.ChannelGone, http(404))
        assertEquals(PlaybackError.ChannelGone, http(410))
        assertEquals(PlaybackError.Refused(401), http(401))
        assertEquals(PlaybackError.Refused(403), http(403))
        assertEquals(PlaybackError.ServerFailed(500), http(500))
        assertEquals(PlaybackError.ServerFailed(502), http(502))
        assertEquals(PlaybackError.ServerFailed(429), http(429))
    }

    @Test
    fun `a stream this device can't parse or decode is can't-play`() {
        // Media3: 3001 parsing malformed, 4003 decoding failed, 4005 format unsupported, 5001 audio track init.
        for (code in listOf(3001, 3003, 4001, 4003, 4005, 5001)) {
            assertEquals(PlaybackError.CantPlay, classifySourceError(SourceErrorInfo(errorCode = code)))
        }
    }

    @Test
    fun `no answer at all is unreachable`() {
        // Media3: 2001 network connection failed, 2002 timeout, 1000 unspecified.
        for (code in listOf(2001, 2002, 1000)) {
            assertEquals(PlaybackError.Unreachable, classifySourceError(SourceErrorInfo(errorCode = code)))
        }
        assertEquals(PlaybackError.Unreachable, classifySourceError(SourceErrorInfo()))
        assertEquals(PlaybackError.Unreachable, http(200))
    }

    @Test
    fun `every error has a heading and an explanation`() {
        val all = listOf(
            PlaybackError.AllTunersBusy(), PlaybackError.AllTunersBusy("Backup is at its limit of 3 streams"),
            PlaybackError.Unreachable, PlaybackError.ChannelGone, PlaybackError.Refused(403),
            PlaybackError.ServerFailed(502), PlaybackError.CantPlay, PlaybackError.RedirectingToPortal(null),
            PlaybackError.KeepsFreezing,
        )
        for (error in all) {
            val text = playbackErrorText(error)
            assertTrue(text.title.isNotBlank() && text.body.isNotBlank())
        }
        assertEquals("Backup is at its limit of 3 streams.", playbackErrorText(PlaybackError.AllTunersBusy("Backup is at its limit of 3 streams")).body)
        assertTrue("502" in playbackErrorText(PlaybackError.ServerFailed(502)).body)
        // Only a real "no answer" mentions the network.
        assertTrue("network" in playbackErrorText(PlaybackError.Unreachable).body)
        assertTrue("network" !in playbackErrorText(PlaybackError.ChannelGone).body)
    }

    // ---- waiting for a tuner ----

    @Test
    fun `the wait for a tuner runs out after its limit`() {
        val start = Instant.parse("2024-01-01T12:00:00Z")
        assertTrue(!tunerWaitExpired(start, start.plusSeconds(TUNER_WAIT_LIMIT_SECONDS - 1)))
        assertTrue(tunerWaitExpired(start, start.plusSeconds(TUNER_WAIT_LIMIT_SECONDS)))
    }

    @Test
    fun `a message with buttons is shown for a stream error, the wait or a failed list, not while loading`() {
        val base = PlayerUiState(loading = false)
        assertTrue(!playerMessageShown(base))
        assertTrue(playerMessageShown(base.copy(playbackError = PlaybackError.ChannelGone)))
        assertTrue(playerMessageShown(base.copy(waitingForTuner = true)))
        assertTrue(playerMessageShown(base.copy(lineupError = "Failed")))
        assertTrue(!playerMessageShown(base.copy(loading = true, lineupError = "Failed")))
    }

    @Test
    fun `the message key changes when an error turns into the wait, so focus moves to the new buttons`() {
        val busy = PlayerUiState(loading = false, playbackError = PlaybackError.AllTunersBusy())
        val waiting = busy.copy(playbackError = null, waitingForTuner = true)
        assertTrue(playerMessageKey(busy) != playerMessageKey(waiting))
        assertTrue(playerMessageKey(busy) != playerMessageKey(busy.copy(playbackError = PlaybackError.ChannelGone)))
        assertNull(playerMessageKey(PlayerUiState(loading = false)))
    }

    // ---- when the player refetches the guide ----

    @Test
    fun `the player refetches when the stored programme ends, not when the promoted one does`() {
        val fetchedAt = Instant.parse("2024-01-01T12:00:00Z")
        val stored = NowNext(
            now = Programme("A", fetchedAt.minusSeconds(600), fetchedAt.plusSeconds(600)),
            next = Programme("B", fetchedAt.plusSeconds(600), fetchedAt.plusSeconds(4200)),
        )
        // A's end, not B's (a whole programme later).
        assertEquals(fetchedAt.plusSeconds(600), guideRefetchAt(stored, fetchedAt))
        // After a refetch that still holds A (the server hadn't moved on), the next boundary is B's end, so no refetch loop.
        assertEquals(fetchedAt.plusSeconds(4200), guideRefetchAt(stored, fetchedAt.plusSeconds(600)))
        assertNull(guideRefetchAt(null, fetchedAt))
    }

    // ---- EPG refresh decision (spec 2.6) ----

    private val t0: Instant = Instant.parse("2024-01-01T12:00:00Z")

    @Test
    fun `minute boundary is crossed only when the wall-clock minute changes`() {
        assertTrue(minuteBoundaryPassed(t0.plusSeconds(60), t0))
        assertTrue(!minuteBoundaryPassed(t0.plusSeconds(1), t0))
        assertTrue(!minuteBoundaryPassed(t0.plusSeconds(30), t0))
        assertTrue(!minuteBoundaryPassed(t0, t0))
    }

    @Test
    fun `programme boundary passes at or after stop, not before, tolerating null`() {
        val stop = t0.plusSeconds(1800)
        assertTrue(programmeBoundaryPassed(stop, stop))
        assertTrue(programmeBoundaryPassed(stop.plusSeconds(1), stop))
        assertTrue(!programmeBoundaryPassed(stop.minusSeconds(1), stop))
        assertTrue(!programmeBoundaryPassed(t0, null))
    }

    @Test
    fun `foreground forces a refetch`() {
        assertEquals(
            EpgRefreshAction.REFETCH,
            epgRefreshAction(t0, t0, currentStop = t0.plusSeconds(600), foregrounded = true),
        )
    }

    @Test
    fun `a programme boundary forces a refetch even mid-minute`() {
        val stop = t0.plusSeconds(30)
        assertEquals(
            EpgRefreshAction.REFETCH,
            epgRefreshAction(stop, t0, currentStop = stop),
        )
    }

    @Test
    fun `a new minute recomputes, otherwise nothing`() {
        assertEquals(
            EpgRefreshAction.RECOMPUTE,
            epgRefreshAction(t0.plusSeconds(61), t0, currentStop = t0.plusSeconds(600)),
        )
        assertEquals(
            EpgRefreshAction.NONE,
            epgRefreshAction(t0.plusSeconds(30), t0, currentStop = t0.plusSeconds(600)),
        )
    }

    // ---- now/next resolution (spec 2.6) ----

    private fun programme(title: String, start: Instant, stop: Instant?) =
        Programme(title = title, start = start, stop = stop)

    @Test
    fun `a still-airing now is kept`() {
        val now = t0.plusSeconds(300)
        val stored = NowNext(
            now = programme("A", t0, t0.plusSeconds(600)),
            next = programme("B", t0.plusSeconds(600), t0.plusSeconds(1200)),
        )
        val resolved = resolveNowNext(stored, now)!!
        assertEquals("A", resolved.now?.title)
        assertEquals("B", resolved.next?.title)
    }

    @Test
    fun `a null-stop now never expires`() {
        val stored = NowNext(now = programme("Open", t0, null))
        val resolved = resolveNowNext(stored, t0.plusSeconds(99999))!!
        assertEquals("Open", resolved.now?.title)
    }

    @Test
    fun `an ended now promotes a started next`() {
        val stored = NowNext(
            now = programme("A", t0, t0.plusSeconds(600)),
            next = programme("B", t0.plusSeconds(600), t0.plusSeconds(1200)),
        )
        val resolved = resolveNowNext(stored, t0.plusSeconds(700))!!
        assertEquals("B", resolved.now?.title)
        assertNull(resolved.next)
    }

    @Test
    fun `an ended now with an unstarted next leaves a gap`() {
        val stored = NowNext(
            now = programme("A", t0, t0.plusSeconds(600)),
            next = programme("B", t0.plusSeconds(900), t0.plusSeconds(1200)),
        )
        val resolved = resolveNowNext(stored, t0.plusSeconds(700))!!
        assertNull(resolved.now)
        assertEquals("B", resolved.next?.title)
    }

    @Test
    fun `no stored entry resolves to null`() {
        assertNull(resolveNowNext(null, t0))
    }

    // ---- progress ----

    @Test
    fun `progress is the elapsed fraction, clamped`() {
        val p = programme("A", t0, t0.plusSeconds(600))
        assertEquals(0.5f, programmeProgress(p, t0.plusSeconds(300)), 0.0001f)
        assertEquals(0f, programmeProgress(p, t0.minusSeconds(60)), 0.0001f)
        assertEquals(1f, programmeProgress(p, t0.plusSeconds(900)), 0.0001f)
        assertEquals(0f, programmeProgress(programme("A", t0, null), t0.plusSeconds(300)), 0.0001f)
        assertEquals(0f, programmeProgress(null, t0), 0.0001f)
    }

    // ---- channel up/down within the launch Block (spec 2.6) ----

    private fun channel(id: String, name: String, blocks: List<String>) = Channel(
        portal = "1",
        channelId = id,
        name = name,
        url = "/play/1/$id",
        blocks = blocks,
    )

    private val news1 = channel("1", "BBC News", listOf("News"))
    private val news2 = channel("2", "Sky News", listOf("News"))
    private val news3 = channel("3", "CNN", listOf("News", "US"))
    private val kids = channel("4", "Cartoon Network", listOf("Kids"))
    private val channels = listOf(news1, news2, news3, kids)

    @Test
    fun `zap list is the launch block's channels`() {
        assertEquals(listOf(news1, news2, news3), zapList(channels, "News"))
        assertEquals(listOf(kids), zapList(channels, "Kids"))
    }

    @Test
    fun `a multi-block channel walks the launch block`() {
        // CNN is in News and US; launched from News it steps within News.
        assertEquals(news1, zapTarget(channels, "News", news3, delta = 1))
        assertEquals(news2, zapTarget(channels, "News", news3, delta = -1))
    }

    @Test
    fun `channel up and down wrap at both ends`() {
        assertEquals(news2, zapTarget(channels, "News", news1, delta = 1))
        assertEquals(news3, zapTarget(channels, "News", news1, delta = -1))
    }

    @Test
    fun `an empty block has no zap target`() {
        assertNull(zapTarget(channels, "Sports", news1, delta = 1))
        assertEquals(-1, zapIndex(0, 0, 1))
    }

    @Test
    fun `a channel outside the list steps from the first entry`() {
        assertEquals(news2, zapTarget(channels, "News", kids, delta = 1))
    }

    @Test
    fun `zap index wraps in both directions`() {
        assertEquals(0, zapIndex(3, 2, 1))
        assertEquals(2, zapIndex(3, 0, -1))
        assertEquals(1, zapIndex(3, 0, 1))
    }

    @Test
    fun `zap follows the genre group when in genre mode`() {
        val sports1 = Channel(portal = "1", channelId = "9", name = "ESPN", url = "/play/1/9", genre = "Sports")
        val sports2 = Channel(portal = "1", channelId = "10", name = "Fox Sports", url = "/play/1/10", genre = "Sports")
        val list = channels + listOf(sports1, sports2)
        assertEquals(listOf(sports1, sports2), zapList(list, "Sports", GroupMode.GENRES))
        assertEquals(sports2, zapTarget(list, "Sports", sports1, delta = 1, mode = GroupMode.GENRES))
    }

    // ---- zap scope (ticket 07) ----

    @Test
    fun `a group scope re-derives like today`() {
        val scope = ZapScope.Group("News", "News")
        assertEquals(listOf(news1, news2, news3), scopeZapList(channels, scope, GroupMode.BLOCKS, null))
    }

    @Test
    fun `a list scope walks the given order, filtering to the lineup`() {
        val scope = ZapScope.Channels(listOf("1:2", "1:9", "1:1"), "Results")
        assertEquals(listOf(news2, news1), scopeZapList(channels, scope, GroupMode.BLOCKS, null))
    }

    @Test
    fun `a list scope keeps the launched channel when absent from the set`() {
        val scope = ZapScope.Channels(listOf("1:2"), "Results")
        assertEquals(listOf(kids, news2), scopeZapList(channels, scope, GroupMode.BLOCKS, kids))
    }

    @Test
    fun `a group scope from a portal filter walks only that portal's channels`() {
        val backup = Channel(portal = "2", channelId = "1", name = "Backup News", url = "/play/2/1", blocks = listOf("News"))
        val lineup = channels + backup
        assertEquals(listOf(backup), scopeZapList(lineup, ZapScope.Group("News", "News", portal = "2"), GroupMode.BLOCKS, backup))
        assertEquals(listOf(news1, news2, news3), scopeZapList(lineup, ZapScope.Group("News", "News", portal = "1"), GroupMode.BLOCKS, news1))
        assertEquals(listOf(news1, news2, news3, backup), scopeZapList(lineup, ZapScope.Group("News", "News"), GroupMode.BLOCKS, news1))
    }

    @Test
    fun `a portal group scope keeps the launched channel even from another portal`() {
        val backup = Channel(portal = "2", channelId = "1", name = "Backup News", url = "/play/2/1", blocks = listOf("News"))
        val lineup = channels + backup
        assertEquals(listOf(news1, news2, news3, backup), scopeZapList(lineup, ZapScope.Group("News", "News", portal = "1"), GroupMode.BLOCKS, backup))
    }

    @Test
    fun `scope label falls back to the block for a group`() {
        assertEquals("News", scopeLabel(ZapScope.Group("News", "")))
        assertEquals("Search: x", scopeLabel(ZapScope.Channels(emptyList(), "Search: x")))
    }

    @Test
    fun `zapWithin steps through the whole lineup, wrapping`() {
        assertEquals(news1, zapWithin(channels, kids, 1))
        assertEquals(kids, zapWithin(channels, news1, -1))
        assertNull(zapWithin(emptyList(), news1, 1))
    }

    // ---- full-screen decision ----
    @Test
    fun `phone landscape starts full-screen`() {
        assertTrue(shouldAutoFullscreen(isTv = false, isLandscape = true))
    }

    @Test
    fun `phone portrait keeps the now-next sheet`() {
        assertTrue(!shouldAutoFullscreen(isTv = false, isLandscape = false))
    }

    @Test
    fun `TV is never auto-toggled`() {
        assertTrue(!shouldAutoFullscreen(isTv = true, isLandscape = true))
        assertTrue(!shouldAutoFullscreen(isTv = true, isLandscape = false))
    }
}
