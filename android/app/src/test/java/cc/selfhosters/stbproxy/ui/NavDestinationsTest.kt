package cc.selfhosters.stbproxy.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavDestinationsTest {

    @Test
    fun `TV rail has Home first and On Demand between Guide and Multiview when offered`() {
        assertEquals(
            listOf(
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
    fun `phone bar leaves Multiview to Home and the player`() {
        assertEquals(
            listOf(
                Destination.HOME,
                Destination.CHANNELS,
                Destination.GUIDE,
                Destination.ON_DEMAND,
                Destination.SETTINGS,
            ),
            visibleDestinations(onDemand = true, tv = false),
        )
    }

    @Test
    fun `On Demand is hidden otherwise`() {
        assertFalse(Destination.ON_DEMAND in visibleDestinations(onDemand = false, tv = true))
        assertEquals(5, visibleDestinations(onDemand = false, tv = true).size)
        assertEquals(4, visibleDestinations(onDemand = false, tv = false).size)
    }

    @Test
    fun `On Demand's own screens are left when it is switched off`() {
        assertTrue(leavesOnDemand(route = Routes.ON_DEMAND, onDemand = false))
        assertTrue(leavesOnDemand(route = Routes.ON_DEMAND_CATEGORY_ROUTE, onDemand = false))
        assertTrue(leavesOnDemand(route = Routes.ON_DEMAND_ITEM_ROUTE, onDemand = false))
        assertFalse(leavesOnDemand(route = Routes.ON_DEMAND, onDemand = true))
        assertFalse(leavesOnDemand(route = Routes.GUIDE, onDemand = false))
        assertFalse(leavesOnDemand(route = null, onDemand = false))
    }

    @Test
    fun `a category screen is not a top-level destination, so the bottom bar hides`() {
        assertEquals(Destination.ON_DEMAND, Destination.of(Routes.ON_DEMAND))
        assertEquals(null, Destination.of(Routes.ON_DEMAND_CATEGORY_ROUTE))
    }

    @Test
    fun `Home is its own destination`() {
        assertEquals(Destination.HOME, Destination.of(Routes.HOME))
    }

    @Test
    fun `TV rail has Downloads after On Demand when offered`() {
        assertEquals(
            listOf(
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
