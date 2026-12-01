package cc.selfhosters.stbproxy.ui.common

import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.Programme
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.ui.picker.FAVOURITES_TAB
import cc.selfhosters.stbproxy.ui.picker.LiveShelf
import cc.selfhosters.stbproxy.ui.picker.NO_GUIDE_DATA
import cc.selfhosters.stbproxy.ui.picker.RECENT_TAB
import cc.selfhosters.stbproxy.ui.picker.channelRowLine
import cc.selfhosters.stbproxy.ui.picker.shelfTab
import cc.selfhosters.stbproxy.ui.picker.logoCardMeta
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/** Which plate a logo card puts a logo on, from the logo's pixels; the card's meta line; a phone row's line. */
class LogoPlateTest {

    private val clear = 0x00000000
    private val black = 0xFF111111.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val red = 0xFFDD2222.toInt()
    private val navy = 0xFF14285A.toInt()

    /** A logo of [n] pixels: [inkShare] of them [ink], the rest see-through. */
    private fun logo(ink: Int, inkShare: Double, n: Int = 100): IntArray =
        IntArray(n) { if (it < (n * inkShare).toInt()) ink else clear }

    @Test
    fun `a dark wordmark on a see-through background goes on the light plate`() {
        assertEquals(LogoPlate.LIGHT, logoPlate(logo(black, 0.3)))
        assertEquals(LogoPlate.LIGHT, logoPlate(logo(navy, 0.4)))
    }

    @Test
    fun `a white or bright logo stays on the dark plate`() {
        assertEquals(LogoPlate.DARK, logoPlate(logo(white, 0.3)))
        assertEquals(LogoPlate.DARK, logoPlate(logo(red, 0.5)))
        assertEquals(LogoPlate.DARK, logoPlate(logo(0xFF777777.toInt(), 0.5)))
        assertEquals(LogoPlate.LIGHT, logoPlate(logo(0xFF444444.toInt(), 0.5)))
    }

    @Test
    fun `a logo with its own background stays on the dark plate, whatever its colour`() {
        assertEquals(LogoPlate.DARK, logoPlate(logo(black, 0.95)))
        assertEquals(LogoPlate.DARK, logoPlate(logo(black, 1.0)))
    }

    @Test
    fun `nothing to go on means the dark plate`() {
        assertEquals(LogoPlate.DARK, logoPlate(IntArray(0)))
        assertEquals(LogoPlate.DARK, logoPlate(IntArray(50) { clear }))
    }

    @Test
    fun `faint pixels don't count as ink`() {
        val faintBlack = 0x40111111
        val pixels = IntArray(100) { if (it < 30) faintBlack else if (it < 40) white else clear }
        assertEquals(LogoPlate.DARK, logoPlate(pixels))
    }

    @Test
    fun `contrast and luminance follow WCAG`() {
        assertEquals(1.0, relativeLuminance(white), 1e-9)
        assertEquals(0.0, relativeLuminance(0xFF000000.toInt()), 1e-9)
        assertEquals(21.0, contrast(1.0, 0.0), 1e-9)
    }

    private val channel = Channel(portal = "p1", channelId = "7", name = "News 7", url = "/play/p1/7")
    private val now = Instant.parse("2026-12-01T18:00:00Z")

    @Test
    fun `the meta line is the channel and the time left`() {
        val nn = NowNext(now = Programme("News at Six", now.minusSeconds(600), now.plusSeconds(23 * 60)))
        assertEquals("News 7 · 23 min left", logoCardMeta(channel, nn, now))
    }

    @Test
    fun `without guide data the meta line says so`() {
        assertEquals(NO_GUIDE_DATA, logoCardMeta(channel, null, now))
        assertEquals(NO_GUIDE_DATA, logoCardMeta(channel, NowNext(now = Programme(" ", now, now.plusSeconds(60))), now))
    }

    @Test
    fun `a programme with no end gives just the channel`() {
        assertEquals("News 7", logoCardMeta(channel, NowNext(now = Programme("Open air", now)), now))
    }

    @Test
    fun `a phone row's line is what's on and the time left`() {
        val nn = NowNext(now = Programme("News at Six", now.minusSeconds(600), now.plusSeconds(23 * 60)))
        assertEquals("News at Six · 23 min left", channelRowLine(nn, now))
        assertEquals("Open air", channelRowLine(NowNext(now = Programme("Open air", now)), now))
        assertEquals(NO_GUIDE_DATA, channelRowLine(null, now))
    }

    @Test
    fun `a phone section's See all opens Recent, Favourites or its group`() {
        assertEquals(RECENT_TAB, shelfTab(LiveShelf("Recent", null, emptyList(), recent = true)))
        assertEquals(FAVOURITES_TAB, shelfTab(LiveShelf("Favourites", null, emptyList())))
        assertEquals("News", shelfTab(LiveShelf("News", "News", emptyList())))
    }
}
