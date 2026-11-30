package cc.selfhosters.stbproxy.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortalFilterLogicTest {

    private val a = PortalOption("p1", "Main")
    private val b = PortalOption("p2", "Backup")

    @Test
    fun `the filter shows only with two or more portals`() {
        assertFalse(showPortalFilter(emptyList()))
        assertFalse(showPortalFilter(listOf(a)))
        assertTrue(showPortalFilter(listOf(a, b)))
    }

    @Test
    fun `a saved portal that is still offered is kept`() {
        assertEquals("p2", effectivePortal("p2", listOf(a, b)))
    }

    @Test
    fun `no choice, a portal that has gone, or a lone portal mean all`() {
        assertNull(effectivePortal(null, listOf(a, b)))
        assertNull(effectivePortal("p3", listOf(a, b)))
        assertNull(effectivePortal("p1", listOf(a)))
    }

    @Test
    fun `portals are distinct, in first-seen order, a blank name reading as the id`() {
        assertEquals(
            listOf(PortalOption("p2", "Backup"), PortalOption("p1", "p1")),
            distinctPortals(listOf("p2" to "Backup", "p1" to "", "p2" to "Backup", "p1" to "Main")),
        )
    }
}
