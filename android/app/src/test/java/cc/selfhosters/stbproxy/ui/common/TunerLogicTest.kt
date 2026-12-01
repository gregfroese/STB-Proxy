package cc.selfhosters.stbproxy.ui.common

import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.PortalTuners
import cc.selfhosters.stbproxy.data.model.TunerChannel
import cc.selfhosters.stbproxy.data.model.TunerStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TunerLogicTest {

    private fun channel(portal: String, id: String, portalName: String = "") =
        Channel(portal = portal, channelId = id, name = "News $id", url = "/play/$portal/$id", portalName = portalName)

    private val status = TunerStatus(
        total = 4,
        used = 2,
        free = 2,
        portals = listOf(PortalTuners("p1", "Main", 0), PortalTuners("p2", "Backup", 2)),
        mine = listOf(TunerChannel("p2", "7")),
    )

    @Test
    fun `the free line counts tuners, singular for one`() {
        assertEquals("2 of 4 tuners free", tunersFreeText(status))
        assertEquals("1 of 1 tuner free", tunersFreeText(TunerStatus(total = 1, free = 1)))
        assertEquals("0 of 3 tuners free", tunersFreeText(TunerStatus(total = 3, used = 3, free = 0)))
    }

    @Test
    fun `no line without a status or any tuners`() {
        assertNull(tunersFreeText(null))
        assertNull(tunersFreeText(TunerStatus(total = 0)))
    }

    @Test
    fun `free is kept within the total`() {
        assertEquals("2 of 2 tuners free", tunersFreeText(TunerStatus(total = 2, free = 5)))
        assertEquals("0 of 2 tuners free", tunersFreeText(TunerStatus(total = 2, free = -1)))
    }

    @Test
    fun `the all-busy notice shows only when nothing is free`() {
        assertEquals(ALL_TUNERS_BUSY_NOTICE, allTunersBusyNotice(TunerStatus(total = 2, used = 2, free = 0)))
        assertNull(allTunersBusyNotice(status))
        assertNull(allTunersBusyNotice(null))
        assertNull(allTunersBusyNotice(TunerStatus(total = 0, free = 0)))
    }

    @Test
    fun `the viewer's own channel is playing on another screen`() {
        assertEquals(TunerMark.Mine, TunerMarks(status).markFor(channel("p2", "7")))
        assertEquals(PLAYING_ELSEWHERE, TunerMarks(status).markFor(channel("p2", "7"))?.text)
    }

    @Test
    fun `not when it is the one playing here`() {
        assertNull(TunerMarks(status).markFor(channel("p2", "7"), current = true))
        assertNull(TunerMarks(status, here = setOf("p2:7")).markFor(channel("p2", "7")))
    }

    @Test
    fun `a full portal's cards say so while tuners are free elsewhere`() {
        assertEquals(TunerMark.PortalFull("Main"), TunerMarks(status).markFor(channel("p1", "3")))
        assertEquals("Main is full", TunerMarks(status).markFor(channel("p1", "3"))?.text)
        assertNull(TunerMarks(status).markFor(channel("p2", "8")))
    }

    @Test
    fun `a portal without a name falls back to the channel's portal name, then its id`() {
        val unnamed = status.copy(portals = listOf(PortalTuners("p1", "", 0)))
        assertEquals("Main is full", TunerMarks(unnamed).markFor(channel("p1", "3", portalName = "Main"))?.text)
        assertEquals("p1 is full", TunerMarks(unnamed).markFor(channel("p1", "3"))?.text)
    }

    @Test
    fun `with every tuner busy no card is marked but the viewer's own`() {
        val busy = status.copy(used = 4, free = 0)
        assertNull(TunerMarks(busy).markFor(channel("p1", "3")))
        assertNull(TunerMarks(busy).markFor(channel("p2", "8")))
        assertEquals(TunerMark.Mine, TunerMarks(busy).markFor(channel("p2", "7")))
    }

    @Test
    fun `nothing without a status, or for a portal it doesn't list`() {
        assertNull(TunerMarks(null).markFor(channel("p1", "3")))
        assertNull(TunerMarks(status).markFor(channel("p9", "3")))
    }
}
