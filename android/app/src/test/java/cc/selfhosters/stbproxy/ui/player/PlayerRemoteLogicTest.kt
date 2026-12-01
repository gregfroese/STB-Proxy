package cc.selfhosters.stbproxy.ui.player

import cc.selfhosters.stbproxy.data.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The player's early start, quiet restarts and typed channel numbers. */
class PlayerRemoteLogicTest {

    private fun channel(id: String, number: String?, portal: String = "1") =
        Channel(portal = portal, channelId = id, name = "CH $id", url = "/play/$portal/$id", number = number)

    // ---- early start ----

    @Test
    fun `the lineup's spinner covers the picture only while there's no stream`() {
        assertTrue(lineupBlocksPicture(PlayerUiState(loading = true)))
        assertFalse(lineupBlocksPicture(PlayerUiState(loading = true, streamUrl = "http://x/play/1/2")))
        assertTrue(lineupBlocksPicture(PlayerUiState(loading = false, lineupError = PlayerViewModel.CHANNEL_NOT_FOUND)))
        assertFalse(lineupBlocksPicture(PlayerUiState(loading = false, lineupError = "offline", streamUrl = "http://x/play/1/2")))
    }

    @Test
    fun `a channel playing while the lineup loads shows no message, a missing one shows the lineup's`() {
        assertNull(playerMessageKey(PlayerUiState(loading = true, streamUrl = "http://x/play/1/2")))
        assertNull(playerMessageKey(PlayerUiState(loading = true)))
        assertEquals(
            "lineup",
            playerMessageKey(PlayerUiState(loading = false, lineupError = PlayerViewModel.CHANNEL_NOT_FOUND)),
        )
    }

    // ---- quiet recovery ----

    @Test
    fun `a stream that dropped after playing is restarted quietly`() {
        assertTrue(quietRestartWanted(PlaybackError.Unreachable, played = true))
        assertTrue(quietRestartWanted(PlaybackError.ServerFailed(502), played = true))
        assertTrue(quietRestartWanted(PlaybackError.CantPlay, played = true))
    }

    @Test
    fun `a channel that never started, or a refusal, gets its error at once`() {
        assertFalse(quietRestartWanted(PlaybackError.Unreachable, played = false))
        assertFalse(quietRestartWanted(PlaybackError.AllTunersBusy(null), played = true))
        assertFalse(quietRestartWanted(PlaybackError.ChannelGone, played = true))
        assertFalse(quietRestartWanted(PlaybackError.Refused(403), played = true))
        assertFalse(quietRestartWanted(PlaybackError.Refused(401), played = true))
    }

    @Test
    fun `two quiet restarts in two minutes, then the error`() {
        assertTrue(restartAllowed(emptyList(), now = 1_000))
        assertTrue(restartAllowed(listOf(1_000), now = 2_000))
        assertFalse(restartAllowed(listOf(1_000, 2_000), now = 3_000))
        // An old restart no longer counts.
        assertTrue(restartAllowed(listOf(1_000, 2_000), now = 1_000 + PLAYER_AUTO_RESTART_WINDOW_MS))
    }

    // ---- channel numbers ----

    @Test
    fun `digits build the number, keeping the last few`() {
        assertEquals("1", appendChannelDigit(null, '1'))
        assertEquals("12", appendChannelDigit("1", '2'))
        assertEquals("23456", appendChannelDigit("12345", '6'))
    }

    @Test
    fun `remote and number-pad digits are read, other keys aren't`() {
        assertEquals('0', digitForKeyCode(7))
        assertEquals('9', digitForKeyCode(16))
        assertEquals('4', digitForKeyCode(148))
        assertNull(digitForKeyCode(19)) // D-pad up
        assertNull(digitForKeyCode(66)) // Enter
    }

    @Test
    fun `a number finds the zap list's channel first, then the lineup's, ignoring leading zeros`() {
        val inList = channel("a", "12")
        val elsewhere = channel("b", "12", portal = "2")
        val seven = channel("c", "7")
        assertEquals(inList, channelForNumber(listOf(inList), listOf(elsewhere, inList), "12"))
        assertEquals(elsewhere, channelForNumber(emptyList(), listOf(elsewhere), "012"))
        assertEquals(seven, channelForNumber(emptyList(), listOf(seven), "007"))
        assertNull(channelForNumber(listOf(inList), listOf(inList, channel("d", null)), "99"))
    }
}
