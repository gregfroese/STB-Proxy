package cc.selfhosters.stbproxy.data

import cc.selfhosters.stbproxy.data.model.OnDemandDownload
import cc.selfhosters.stbproxy.data.model.OnDemandDownloadItem
import cc.selfhosters.stbproxy.data.model.OnDemandDownloads
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadsAvailabilityTest {

    private val one = OnDemandDownload(id = "d1", item = OnDemandDownloadItem(portal = "p1", id = "m1"), title = "A Movie")

    @Test
    fun `offered when On Demand is on and the login may download`() {
        assertTrue(showDownloads(true, DownloadsAvailability.Known(canDownload = true)))
    }

    @Test
    fun `offered when the list has something, even with downloads switched off`() {
        assertTrue(showDownloads(true, DownloadsAvailability.Known(canDownload = false, hasItems = true)))
    }

    @Test
    fun `never without On Demand, nor with nothing to show or ask for`() {
        assertFalse(showDownloads(false, DownloadsAvailability.Known(canDownload = true, hasItems = true)))
        assertFalse(showDownloads(true, DownloadsAvailability.Known()))
    }

    @Test
    fun `follows the list, a request and a reset`() {
        val availability = DownloadsAvailability()
        availability.onList(OnDemandDownloads(canDownload = false, items = listOf(one)))
        assertTrue(showDownloads(true, availability.known.value))
        availability.onList(OnDemandDownloads(canDownload = false, items = emptyList()))
        assertFalse(showDownloads(true, availability.known.value))
        availability.onRequested()
        assertTrue(showDownloads(true, availability.known.value))
        availability.reset()
        assertFalse(showDownloads(true, availability.known.value))
    }
}
