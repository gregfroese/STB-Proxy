package cc.selfhosters.stbproxy.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseLogicTest {

    @Test
    fun `no failed portals, no notice`() {
        assertNull(failedPortalsNotice(emptyList()))
        assertNull(failedPortalsNotice(listOf(" ", "")))
    }

    @Test
    fun `one failed portal is named`() {
        assertEquals("Backup isn't answering — its channels are hidden", failedPortalsNotice(listOf("Backup")))
    }

    @Test
    fun `several failed portals are listed once each`() {
        assertEquals(
            "Backup and Spare aren't answering — their channels are hidden",
            failedPortalsNotice(listOf("Backup", "Spare", "Backup")),
        )
        assertEquals(
            "A, B and C aren't answering — their channels are hidden",
            failedPortalsNotice(listOf("A", "B", "C")),
        )
    }

    @Test
    fun `TV Back goes up to the hero first, then leaves`() {
        // Down the rows: back up to the hero.
        assertTrue(backReturnsToTop(hasHero = true, atTop = false, heroFocused = false))
        // Scrolled to the top but focus on a card (or scrolled with the hero focused): still the hero first.
        assertTrue(backReturnsToTop(hasHero = true, atTop = true, heroFocused = false))
        assertTrue(backReturnsToTop(hasHero = true, atTop = false, heroFocused = true))
        // On the hero at the top: Back leaves.
        assertFalse(backReturnsToTop(hasHero = true, atTop = true, heroFocused = true))
        // No hero to return to: Back leaves.
        assertFalse(backReturnsToTop(hasHero = false, atTop = false, heroFocused = false))
    }
}
