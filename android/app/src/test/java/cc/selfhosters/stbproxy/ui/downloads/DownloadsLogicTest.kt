package cc.selfhosters.stbproxy.ui.downloads

import cc.selfhosters.stbproxy.data.model.OnDemandDownload
import cc.selfhosters.stbproxy.data.model.OnDemandDownloadBrief
import cc.selfhosters.stbproxy.data.model.OnDemandDownloadItem
import cc.selfhosters.stbproxy.data.model.OnDemandDownloadWaiting
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

class DownloadsLogicTest {

    private val zone = ZoneId.of("America/Toronto")

    private fun download(
        id: String,
        status: String = OnDemandDownloadBrief.QUEUED,
        progress: Int = 0,
        waiting: OnDemandDownloadWaiting? = null,
        sizeBytes: Long? = null,
        error: String? = null,
        createdAt: Double? = null,
        finishedAt: Double? = null,
        item: OnDemandDownloadItem = OnDemandDownloadItem(portal = "p1", id = "m$id"),
    ) = OnDemandDownload(
        id = id,
        item = item,
        title = "Title $id",
        status = status,
        progress = progress,
        waiting = waiting,
        sizeBytes = sizeBytes,
        error = error,
        createdAt = createdAt,
        finishedAt = finishedAt,
    )

    // ---- sections ----

    @Test
    fun `sections come in order and leave out empty ones`() {
        val items = listOf(
            download("1", OnDemandDownloadBrief.DONE),
            download("2", OnDemandDownloadBrief.QUEUED),
            download("3", OnDemandDownloadBrief.DOWNLOADING),
            download("4", "something-new"),
        )
        val sections = downloadSections(items)
        assertEquals(
            listOf(DownloadSection.DOWNLOADING, DownloadSection.WAITING, DownloadSection.DONE),
            sections.map { it.section },
        )
        // A status this app doesn't know waits, in the server's order.
        assertEquals(listOf("2", "4"), sections[1].items.map { it.id })
    }

    @Test
    fun `done is newest first, the rest keep the server's order`() {
        val items = listOf(
            download("old", OnDemandDownloadBrief.DONE, finishedAt = 100.0),
            download("new", OnDemandDownloadBrief.DONE, finishedAt = 300.0),
            download("mid", OnDemandDownloadBrief.DONE, createdAt = 200.0),
            download("f1", OnDemandDownloadBrief.FAILED),
            download("f2", OnDemandDownloadBrief.FAILED),
        )
        val sections = downloadSections(items).associate { it.section to it.items.map { d -> d.id } }
        assertEquals(listOf("new", "mid", "old"), sections[DownloadSection.DONE])
        assertEquals(listOf("f1", "f2"), sections[DownloadSection.FAILED])
    }

    @Test
    fun `polling runs only while something is unfinished`() {
        assertTrue(hasUnfinished(listOf(download("1", OnDemandDownloadBrief.QUEUED))))
        assertTrue(hasUnfinished(listOf(download("1", OnDemandDownloadBrief.DOWNLOADING))))
        assertFalse(hasUnfinished(listOf(download("1", OnDemandDownloadBrief.DONE), download("2", OnDemandDownloadBrief.FAILED))))
        assertFalse(hasUnfinished(emptyList()))
    }

    // ---- waiting, in words ----

    @Test
    fun `someone watching on its portal`() {
        val d = download("1", waiting = OnDemandDownloadWaiting(OnDemandDownloadWaiting.WATCHING))
        assertEquals("Waits until nobody is watching on Main", waitingText(d, "Main", zone))
    }

    @Test
    fun `another download's turn`() {
        val d = download("1", waiting = OnDemandDownloadWaiting(OnDemandDownloadWaiting.TURN))
        assertEquals("Waiting its turn", waitingText(d, "Main", zone))
    }

    @Test
    fun `a retry says when, as the device writes times`() {
        // 2026-12-01 15:05 in Toronto.
        val at = Instant.parse("2026-12-01T20:05:00Z").epochSecond.toDouble()
        val d = download("1", waiting = OnDemandDownloadWaiting(OnDemandDownloadWaiting.RETRY, retryAt = at))
        assertEquals("Trying again at 15:05", waitingText(d, "Main", zone, twentyFour = true))
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try {
            assertEquals("Trying again at 3:05 PM", waitingText(d, "Main", zone, twentyFour = false))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun `a retry without a time`() {
        val d = download("1", waiting = OnDemandDownloadWaiting(OnDemandDownloadWaiting.RETRY))
        assertEquals("Trying again soon", waitingText(d, "Main", zone))
    }

    @Test
    fun `no downloads folder`() {
        val d = download("1", waiting = OnDemandDownloadWaiting(OnDemandDownloadWaiting.NO_FOLDER))
        assertEquals("No downloads folder", waitingText(d, "Main", zone))
    }

    @Test
    fun `an older server gives no reason`() {
        assertEquals("Queued", waitingText(download("1"), "Main", zone))
        assertEquals("Paused at 40%", waitingText(download("1", progress = 40), "Main", zone))
        val unknown = download("1", waiting = OnDemandDownloadWaiting("something-new"))
        assertEquals("Queued", waitingText(unknown, "Main", zone))
    }

    // ---- each section's line ----

    @Test
    fun `downloading shows progress and size so far`() {
        val d = download("1", OnDemandDownloadBrief.DOWNLOADING, progress = 42, sizeBytes = 1_234_000_000)
        assertEquals("42% · 1.2 GB so far", downloadDetail(d, "Main", zone))
        assertEquals("7%", downloadDetail(download("2", OnDemandDownloadBrief.DOWNLOADING, progress = 7), "Main", zone))
    }

    @Test
    fun `failed shows the error`() {
        assertEquals(
            "The portal refused the stream",
            downloadDetail(download("1", OnDemandDownloadBrief.FAILED, error = "The portal refused the stream"), "Main", zone),
        )
        assertEquals("Download failed", downloadDetail(download("1", OnDemandDownloadBrief.FAILED), "Main", zone))
    }

    @Test
    fun `done shows size and date`() {
        val now = Instant.parse("2026-12-01T12:00:00Z")
        val finished = Instant.parse("2026-11-28T18:00:00Z").epochSecond.toDouble()
        val d = download("1", OnDemandDownloadBrief.DONE, sizeBytes = 820_000_000, finishedAt = finished)
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try {
            assertEquals("820 MB · Nov 28", downloadDetail(d, "Main", zone, now))
        } finally {
            Locale.setDefault(previous)
        }
        val lastYear = Instant.parse("2025-03-04T18:00:00Z").epochSecond.toDouble()
        assertEquals("Mar 4, 2025", dateText(lastYear, zone, now, Locale.US))
        assertEquals("Downloaded", downloadDetail(download("2", OnDemandDownloadBrief.DONE), "Main", zone, now))
    }

    @Test
    fun `sizes in decimal units`() {
        assertEquals("512 B", sizeText(512))
        assertEquals("96 KB", sizeText(96_000))
        assertEquals("1.5 MB", sizeText(1_500_000))
        assertEquals("820 MB", sizeText(820_000_000))
        assertEquals("2.0 GB", sizeText(2_000_000_000))
        assertEquals("1.1 TB", sizeText(1_100_000_000_000))
    }

    @Test
    fun `the portal's name comes from the server, else what the app knows, else its id`() {
        val named = download("1").copy(portalName = "Main")
        assertEquals("Main", portalNameOf(named, mapOf("p1" to "Other")))
        assertEquals("Backup", portalNameOf(download("1"), mapOf("p1" to "Backup")))
        assertEquals("p1", portalNameOf(download("1"), emptyMap()))
    }

    // ---- actions ----

    @Test
    fun `unfinished ones are cancelled, finished and failed ones leave the list`() {
        assertEquals(DownloadRemoval.CANCEL, removalOf(download("1", OnDemandDownloadBrief.QUEUED)))
        assertEquals(DownloadRemoval.CANCEL, removalOf(download("1", OnDemandDownloadBrief.DOWNLOADING)))
        assertEquals(DownloadRemoval.REMOVE, removalOf(download("1", OnDemandDownloadBrief.DONE)))
        assertEquals(DownloadRemoval.REMOVE, removalOf(download("1", OnDemandDownloadBrief.FAILED)))
        assertEquals("Remove from list", DownloadRemoval.REMOVE.label)
        assertEquals("Cancel", DownloadRemoval.CANCEL.label)
    }

    @Test
    fun `only a failed one can be tried again`() {
        assertTrue(canRetry(download("1", OnDemandDownloadBrief.FAILED)))
        assertFalse(canRetry(download("1", OnDemandDownloadBrief.DONE)))
        val unknownShape = download("1", OnDemandDownloadBrief.FAILED, item = OnDemandDownloadItem(portal = "p1"))
        assertFalse(canRetry(unknownShape))
    }

    @Test
    fun `a Movie opens its page, an Episode its Series'`() {
        val movie = titlePageOf(download("1"))
        assertEquals("p1", movie?.portal)
        assertEquals("m1", movie?.id)
        assertEquals(OnDemandItem.MOVIE, movie?.kind)
        val episode = titlePageOf(
            download("2", item = OnDemandDownloadItem(portal = "p2", seriesId = "s9", seasonId = "1", episodeId = "4")),
        )
        assertEquals("p2", episode?.portal)
        assertEquals("s9", episode?.id)
        assertEquals(OnDemandItem.SERIES, episode?.kind)
        assertNull(titlePageOf(download("3", item = OnDemandDownloadItem(portal = "p1"))))
    }

    @Test
    fun `the summary counts them`() {
        assertNull(downloadsSummary(emptyList()))
        assertEquals("1 download", downloadsSummary(listOf(download("1"))))
        assertEquals(
            "2 downloads · 1 downloading",
            downloadsSummary(listOf(download("1"), download("2", OnDemandDownloadBrief.DOWNLOADING))),
        )
    }
}
