package cc.selfhosters.stbproxy.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Search's recent searches: per Account, on this device, newest first, the last eight. */
class RecentSearchesTest {

    @Test
    fun `a search goes to the front, and the same one again moves up rather than repeating`() {
        var list = pushRecentSearch(emptyList(), "news")
        list = pushRecentSearch(list, "sports")
        list = pushRecentSearch(list, "  NEWS ")
        assertEquals(listOf("NEWS", "sports"), list)
    }

    @Test
    fun `blank searches are not kept, and inner spaces are tidied`() {
        assertEquals(emptyList<String>(), pushRecentSearch(emptyList(), "   "))
        assertEquals(listOf("news at ten"), pushRecentSearch(emptyList(), "news   at  ten"))
    }

    @Test
    fun `only the last eight are kept`() {
        val list = (1..10).fold(emptyList<String>()) { acc, i -> pushRecentSearch(acc, "q$i") }
        assertEquals(RECENT_SEARCHES_KEPT, list.size)
        assertEquals("q10", list.first())
        assertEquals("q3", list.last())
    }

    @Test
    fun `each Account has its own list, kept across restarts`() {
        val storage = FakeAccountStorage(usernames = listOf("fam", "kid"))
        val searches = RecentSearches(storage)
        searches.record("fam", "news")
        searches.record("kid", "cartoons")
        searches.record(null, "sports")
        assertEquals(listOf("news"), searches.searches("fam"))
        assertEquals(listOf("cartoons"), searches.searches("kid"))
        assertEquals(listOf("sports"), searches.searches(null))

        val again = RecentSearches(storage)
        assertEquals(listOf("news"), again.searches("fam"))
        assertEquals(listOf("cartoons"), again.searches("kid"))
    }

    @Test
    fun `Clear empties one Account's list only, and one search can be removed`() {
        val storage = FakeAccountStorage(usernames = listOf("fam", "kid"))
        val searches = RecentSearches(storage)
        searches.record("fam", "news")
        searches.record("fam", "film")
        searches.record("kid", "cartoons")
        searches.remove("fam", "news")
        assertEquals(listOf("film"), searches.searches("fam"))
        searches.clear("fam")
        assertTrue(searches.searches("fam").isEmpty())
        assertTrue(RecentSearches(storage).searches("fam").isEmpty())
        assertEquals(listOf("cartoons"), searches.searches("kid"))
    }
}
