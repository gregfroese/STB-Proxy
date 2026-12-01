package cc.selfhosters.stbproxy.ui.ondemand

import cc.selfhosters.stbproxy.data.model.OnDemandCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** On Demand's tabs: All (the shelves), Movies, Series, each category; and its title line. */
class OnDemandTabsTest {

    @Test
    fun `Movies and Series keep the list to one kind, with no category`() {
        val movies = listQuery(MOVIES_ID, "", null)
        assertEquals("movie", movies.kind)
        assertNull(movies.category)
        assertEquals("series", listQuery(SERIES_ID, "", OnDemandSort.NAME).kind)
        assertNull(listQuery("drama", "", null).kind)
        assertNull(listQuery(ALL_ID, "", null).kind)
    }

    @Test
    fun `only All shows the shelves, and Movies and Series are grids titled by their kind`() {
        assertTrue(showsShelves(ALL_ID, listQuery(ALL_ID, "", null), allGrid = false))
        assertFalse(showsShelves(MOVIES_ID, listQuery(MOVIES_ID, "", null), allGrid = false))
        assertEquals("Movies", gridTitle(listQuery(MOVIES_ID, "", null), "Movies"))
        assertEquals("Series", gridTitle(listQuery(SERIES_ID, "", null), "Series"))
    }

    @Test
    fun `the tabs are All, Movies, Series, then each category with its count`() {
        assertEquals(listOf(ALL_ID, MOVIES_ID, SERIES_ID), onDemandFixedTabs().map { it.key })
        val tabs = onDemandCategoryTabs(listOf(OnDemandCategory(id = "drama", name = "Drama", count = 12)))
        assertEquals(listOf(Triple("drama", "Drama", 12)), tabs.map { Triple(it.key, it.label, it.count) })
    }

    @Test
    fun `the title line counts titles and names the sort of a grid`() {
        assertEquals("312 titles", onDemandMeta(312, null))
        assertEquals("1 title · Recently added", onDemandMeta(1, OnDemandSort.ADDED))
        assertNull(onDemandMeta(null, OnDemandSort.ADDED))
    }
}
