package cc.selfhosters.stbproxy.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionInfoTest {

    @Test
    fun `live shows what's on with the channel under it`() {
        val info = liveSessionInfo("News 1", "101", "Evening News", "https://logos.example/news1.png")
        assertEquals(SessionInfo("Evening News", "101 · News 1", "https://logos.example/news1.png"), info)
    }

    @Test
    fun `live with no Guide data shows the channel`() {
        assertEquals(SessionInfo("News 1", "CH 101", null), liveSessionInfo("News 1", "101", null, null))
        assertEquals(SessionInfo("News 1", null, null), liveSessionInfo("News 1", null, " ", ""))
    }

    @Test
    fun `only absolute web artwork is offered`() {
        assertNull(liveSessionInfo("News 1", null, null, "/logo/1.png").artworkUrl)
        assertNull(liveSessionInfo("News 1", null, null, "file:///sdcard/x.png").artworkUrl)
    }

    @Test
    fun `On Demand shows the title and its Episode line`() {
        assertEquals(
            SessionInfo("Some Series", "S2 E3 · Pilot", "http://proxy.example/api/ondemand/poster/a/1"),
            onDemandSessionInfo("Some Series", "S2 E3 · Pilot", "http://proxy.example/api/ondemand/poster/a/1"),
        )
        assertEquals(SessionInfo("A Movie"), onDemandSessionInfo("A Movie", "", null))
    }
}
