package cc.selfhosters.stbproxy.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemovalLogicTest {

    private val row = listOf("a", "b", "c")

    @Test
    fun `focus goes to the next item`() {
        assertEquals("b", focusAfterRemoval(row, "a"))
        assertEquals("c", focusAfterRemoval(row, "b"))
    }

    @Test
    fun `the last item hands focus to the one before it`() {
        assertEquals("b", focusAfterRemoval(row, "c"))
    }

    @Test
    fun `the only item leaves nothing to focus`() {
        assertNull(focusAfterRemoval(listOf("a"), "a"))
    }

    @Test
    fun `an item not in the list leaves nothing to focus`() {
        assertNull(focusAfterRemoval(row, "z"))
        assertNull(focusAfterRemoval(emptyList<String>(), "a"))
    }

    @Test
    fun `confirmation names the channel`() {
        assertEquals("Removed News 24 from Recent", removedFromRecentText("News 24"))
    }
}
