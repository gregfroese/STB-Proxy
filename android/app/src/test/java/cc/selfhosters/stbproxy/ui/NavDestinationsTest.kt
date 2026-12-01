package cc.selfhosters.stbproxy.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavDestinationsTest {

    @Test
    fun `TV rail opens with Search, then Home, and has On Demand between Guide and Multiview when offered`() {
        assertEquals(
            listOf(
                Destination.SEARCH,
                Destination.HOME,
                Destination.CHANNELS,
                Destination.GUIDE,
                Destination.ON_DEMAND,
                Destination.MULTIVIEW,
                Destination.SETTINGS,
            ),
            visibleDestinations(onDemand = true, tv = true),
        )
    }

    @Test
    fun `phone bar is Home, Live TV, Guide, On Demand and Search`() {
        assertEquals(
            listOf(
                Destination.HOME,
                Destination.CHANNELS,
                Destination.GUIDE,
                Destination.ON_DEMAND,
                Destination.SEARCH,
            ),
            visibleDestinations(onDemand = true, tv = false),
        )
    }

    @Test
    fun `phone bar leaves Multiview to Live TV and Settings to Home's gear`() {
        val phone = visibleDestinations(onDemand = true, tv = false, downloads = true)
        assertFalse(Destination.MULTIVIEW in phone)
        assertFalse(Destination.SETTINGS in phone)
    }

    @Test
    fun `On Demand is hidden otherwise`() {
        assertFalse(Destination.ON_DEMAND in visibleDestinations(onDemand = false, tv = true))
        assertEquals(6, visibleDestinations(onDemand = false, tv = true).size)
        assertEquals(4, visibleDestinations(onDemand = false, tv = false).size)
    }

    @Test
    fun `On Demand's own screens are left when it is switched off`() {
        assertTrue(leavesOnDemand(route = Routes.ON_DEMAND, onDemand = false))
        assertTrue(leavesOnDemand(route = Routes.ON_DEMAND_ITEM_ROUTE, onDemand = false))
        assertFalse(leavesOnDemand(route = Routes.ON_DEMAND, onDemand = true))
        assertFalse(leavesOnDemand(route = Routes.GUIDE, onDemand = false))
        assertFalse(leavesOnDemand(route = Routes.SEARCH, onDemand = false))
        assertFalse(leavesOnDemand(route = null, onDemand = false))
    }

    @Test
    fun `a title page is not a top-level destination, so the bottom bar hides`() {
        assertEquals(Destination.ON_DEMAND, Destination.of(Routes.ON_DEMAND))
        assertEquals(null, Destination.of(Routes.ON_DEMAND_ITEM_ROUTE))
    }

    @Test
    fun `Home and Search are their own destinations`() {
        assertEquals(Destination.HOME, Destination.of(Routes.HOME))
        assertEquals(Destination.SEARCH, Destination.of(Routes.SEARCH))
    }

    @Test
    fun `TV rail has Downloads after On Demand when offered`() {
        assertEquals(
            listOf(
                Destination.SEARCH,
                Destination.HOME,
                Destination.CHANNELS,
                Destination.GUIDE,
                Destination.ON_DEMAND,
                Destination.DOWNLOADS,
                Destination.MULTIVIEW,
                Destination.SETTINGS,
            ),
            visibleDestinations(onDemand = true, tv = true, downloads = true),
        )
    }

    @Test
    fun `Downloads stays off the phone bar and goes with On Demand`() {
        assertFalse(Destination.DOWNLOADS in visibleDestinations(onDemand = true, tv = false, downloads = true))
        assertFalse(Destination.DOWNLOADS in visibleDestinations(onDemand = false, tv = true, downloads = true))
        assertFalse(Destination.DOWNLOADS in visibleDestinations(onDemand = true, tv = true, downloads = false))
    }

    @Test
    fun `Downloads is left with the rest of On Demand`() {
        assertEquals(Destination.DOWNLOADS, Destination.of(Routes.DOWNLOADS))
        assertTrue(leavesOnDemand(route = Routes.DOWNLOADS, onDemand = false))
        assertFalse(leavesOnDemand(route = Routes.DOWNLOADS, onDemand = true))
    }
}
