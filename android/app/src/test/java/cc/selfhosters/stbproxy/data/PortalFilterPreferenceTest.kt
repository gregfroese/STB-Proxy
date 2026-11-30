package cc.selfhosters.stbproxy.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PortalFilterPreferenceTest {

    @Test
    fun `no choice means all portals`() {
        val prefs = ViewerPreferences(FakeAccountStorage())
        assertNull(prefs.portalFilter(PortalScreen.LIVE).value)
        assertNull(prefs.portalFilter(PortalScreen.ON_DEMAND).value)
    }

    @Test
    fun `each screen's portal filter persists on its own`() {
        val storage = FakeAccountStorage()
        val prefs = ViewerPreferences(storage)
        prefs.setPortalFilter(PortalScreen.LIVE, "p2")
        prefs.setPortalFilter(PortalScreen.ON_DEMAND, "p1")
        assertEquals("p2", prefs.portalFilter(PortalScreen.LIVE).value)

        val reopened = ViewerPreferences(storage)
        assertEquals("p2", reopened.portalFilter(PortalScreen.LIVE).value)
        assertEquals("p1", reopened.portalFilter(PortalScreen.ON_DEMAND).value)
    }

    @Test
    fun `choosing all portals forgets the choice`() {
        val storage = FakeAccountStorage()
        ViewerPreferences(storage).setPortalFilter(PortalScreen.LIVE, "p2")
        ViewerPreferences(storage).setPortalFilter(PortalScreen.LIVE, null)
        assertNull(ViewerPreferences(storage).portalFilter(PortalScreen.LIVE).value)
    }
}
