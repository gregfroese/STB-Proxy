package cc.selfhosters.stbproxy.ui.ondemand

import cc.selfhosters.stbproxy.data.model.OnDemandEpisode
import cc.selfhosters.stbproxy.data.model.OnDemandProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Marking Episodes (and a whole Season) watched from a Series page. */
class EpisodeMarkLogicTest {

    private val fresh = OnDemandEpisode(id = "e1", seasonId = "s1", number = 1)
    private val started = OnDemandEpisode(
        id = "e2", seasonId = "s1", number = 2, progress = OnDemandProgress(positionSec = 60, durationSec = 3000),
    )
    private val done = OnDemandEpisode(id = "e3", seasonId = "s1", number = 3, progress = OnDemandProgress(watched = true))

    @Test
    fun `marking watched keeps the other Episodes as they were`() {
        val marked = markEpisodes(listOf(fresh, started, done), setOf("e1", "e2"), watched = true)
        assertEquals(listOf(true, true, true), marked.map { it.progress?.watched })
        assertEquals(60, marked[1].progress?.positionSec)
    }

    @Test
    fun `marking unwatched clears the Episode's progress`() {
        val marked = markEpisodes(listOf(started, done), setOf("e3"), watched = false)
        assertNull(marked[1].progress)
        assertEquals(started, marked[0])
    }

    @Test
    fun `the Season clears once every Episode is watched`() {
        assertFalse(seasonAllWatched(null))
        assertFalse(seasonAllWatched(emptyList()))
        assertFalse(seasonAllWatched(listOf(fresh, done)))
        assertTrue(seasonAllWatched(listOf(done)))
        assertEquals("Mark Season watched", seasonMarkLabel(false))
        assertEquals("Mark Season unwatched", seasonMarkLabel(true))
        assertEquals("Mark unwatched", episodeMarkLabel(true))
    }
}
