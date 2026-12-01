package cc.selfhosters.stbproxy.ui.multiview

import cc.selfhosters.stbproxy.data.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Multiview remembering each Account's grid, and the player's channel getting a Tile. */
class MultiviewGridMemoryTest {

    private fun channel(id: String, portal: String = "1") =
        Channel(portal = portal, channelId = id, name = "CH $id", url = "/play/$portal/$id")

    private val a = channel("1")
    private val b = channel("2")
    private val c = channel("3", portal = "2")

    private fun grid(vararg channels: Channel?): List<MultiviewTile> =
        emptyTiles().map { it.copy(channel = channels.getOrNull(it.slot)) }

    @Test
    fun `a grid survives encoding, empty slots and all`() {
        val saved = savedGrid(grid(a, null, c), MultiviewLayout.TWO_BY_TWO, audio = 2)
        assertEquals("TWO_BY_TWO|1:1,,2:3,|2", encodeGrid(saved))
        assertEquals(saved, decodeGrid(encodeGrid(saved)))
    }

    @Test
    fun `nothing saved, or something unreadable, restores nothing`() {
        assertNull(decodeGrid(null))
        assertNull(decodeGrid(""))
        assertNull(decodeGrid("NINE_BY_NINE|1:1|0"))
    }

    @Test
    fun `restored Tiles keep the channels still in the lineup`() {
        val saved = decodeGrid("TWO_BY_ONE|1:1,1:9,2:3,|")!!
        val tiles = restoreTiles(saved, listOf(a, b, c))
        assertEquals(listOf(a, null, c, null), tiles.map { it.channel })
        assertNull(saved.audio)
    }

    @Test
    fun `the player's channel takes the first empty Tile shown`() {
        val (tiles, slot) = seedTiles(grid(a, null, null, null), MultiviewLayout.TWO_BY_TWO, b)
        assertEquals(1, slot)
        assertEquals(listOf(a, b, null, null), tiles.map { it.channel })
    }

    @Test
    fun `a channel already in the grid stays where it is`() {
        val start = grid(a, b, null, null)
        val (tiles, slot) = seedTiles(start, MultiviewLayout.TWO_BY_TWO, b)
        assertEquals(1, slot)
        assertEquals(start, tiles)
    }

    @Test
    fun `a full grid gives the player's channel the first Tile`() {
        val (tiles, slot) = seedTiles(grid(a, b), MultiviewLayout.TWO_BY_ONE, c)
        assertEquals(0, slot)
        assertEquals(c, tiles.first { it.slot == 0 }.channel)
    }
}
