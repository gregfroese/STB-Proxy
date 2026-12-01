package cc.selfhosters.stbproxy.data.epg

import cc.selfhosters.stbproxy.data.model.GuideProgramme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class EpisodeTextTest {

    @Test
    fun `a numbered episode reads S and E`() {
        assertEquals("S2 E5", episodeNumberLabel(2, 5))
        assertNull(episodeNumberLabel(2, null))
        assertNull(episodeNumberLabel(null, 5))
        assertNull(episodeNumberLabel(0, 5))
    }

    @Test
    fun `the episode line joins the number and the title`() {
        assertEquals("S2 E5 · Lucky Shot", episodeLine(2, 5, "Lucky Shot"))
        assertEquals("S2 E5", episodeLine(2, 5, null))
        assertEquals("Lucky Shot", episodeLine(null, null, " Lucky Shot "))
        assertNull(episodeLine(null, null, "  "))
        assertNull(episodeLine(null, null, null))
    }

    @Test
    fun `the plain-text teaser leads with NEW`() {
        assertEquals("NEW · S2 E5", episodeTeaser(true, "S2 E5"))
        assertEquals("NEW", episodeTeaser(true, null))
        assertEquals("S2 E5", episodeTeaser(false, "S2 E5"))
        assertNull(episodeTeaser(false, null))
    }

    @Test
    fun `programmes from the guide and the XMLTV read the same`() {
        val guide = GuideProgramme(start = 0, stop = 1, title = "Show", season = 3, number = 1, episodeTitle = "Pilot")
        val xmltv = Programme(title = "Show", start = Instant.EPOCH, season = 3, number = 1, episodeTitle = "Pilot")
        assertEquals("S3 E1 · Pilot", guide.episodeLine)
        assertEquals("S3 E1 · Pilot", xmltv.episodeLine)
        assertNull(GuideProgramme(start = 0, stop = 1, title = "Show").episodeLine)
    }
}
