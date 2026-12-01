package cc.selfhosters.stbproxy.ui.downloads

import cc.selfhosters.stbproxy.data.epg.ClockFormat
import cc.selfhosters.stbproxy.data.model.OnDemandDownload
import cc.selfhosters.stbproxy.data.model.OnDemandDownloadBrief
import cc.selfhosters.stbproxy.data.model.OnDemandDownloadWaiting
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Pure logic behind the Downloads screen: this login's server downloads (STB-Proxy saves
 * Movies and Episodes into its downloads folder for Plex and Jellyfin; nothing is stored
 * on the device) in four sections, each line in words. The wording matches the web viewer.
 */

/** How often the screen looks again while anything on it is unfinished. */
const val DOWNLOADS_POLL_MS = 5_000L

/** The screen's sections, in the order they show. */
enum class DownloadSection(val title: String) {
    DOWNLOADING("Downloading"),
    WAITING("Waiting"),
    FAILED("Failed"),
    DONE("Done"),
}

/** One section and its downloads. */
data class DownloadGroup(val section: DownloadSection, val items: List<OnDemandDownload>)

/** Which section [download] belongs in; a status this app doesn't know waits. */
fun sectionOf(download: OnDemandDownload): DownloadSection = when (download.status) {
    OnDemandDownloadBrief.DOWNLOADING -> DownloadSection.DOWNLOADING
    OnDemandDownloadBrief.FAILED -> DownloadSection.FAILED
    OnDemandDownloadBrief.DONE -> DownloadSection.DONE
    else -> DownloadSection.WAITING
}

/**
 * The non-empty sections in [DownloadSection] order. The server's order (oldest first)
 * is kept, except Done: the most recently finished first.
 */
fun downloadSections(items: List<OnDemandDownload>): List<DownloadGroup> {
    val bySection = items.groupBy(::sectionOf)
    return DownloadSection.entries.mapNotNull { section ->
        val list = bySection[section].orEmpty()
        if (list.isEmpty()) return@mapNotNull null
        val ordered = if (section == DownloadSection.DONE) {
            list.sortedByDescending { it.finishedAt ?: it.createdAt ?: 0.0 }
        } else {
            list
        }
        DownloadGroup(section, ordered)
    }
}

/** Something is queued or running, so the screen keeps looking. */
fun hasUnfinished(items: List<OnDemandDownload>): Boolean =
    items.any { sectionOf(it) == DownloadSection.DOWNLOADING || sectionOf(it) == DownloadSection.WAITING }

/**
 * Why a queued download waits, in words: "Waits until nobody is watching on Main",
 * "Waiting its turn", "Trying again at 3:05 PM", "No downloads folder". An older server
 * gives no reason: "Paused at 40%" or "Queued".
 */
fun waitingText(
    download: OnDemandDownload,
    portalName: String,
    zone: ZoneId = ZoneId.systemDefault(),
    twentyFour: Boolean = ClockFormat.is24Hour,
): String {
    val waiting = download.waiting
    return when (waiting?.reason) {
        OnDemandDownloadWaiting.WATCHING -> "Waits until nobody is watching on $portalName"
        OnDemandDownloadWaiting.TURN -> "Waiting its turn"
        OnDemandDownloadWaiting.RETRY -> waiting.retryAt
            ?.let { "Trying again at ${ClockFormat.format(Instant.ofEpochSecond(it.toLong()), zone, twentyFour)}" }
            ?: "Trying again soon"
        OnDemandDownloadWaiting.NO_FOLDER -> "No downloads folder"
        else -> if (download.progress > 0) "Paused at ${download.progress}%" else "Queued"
    }
}

/** "1.4 GB", "820 MB", "96 KB": decimal units, one place under 10. */
fun sizeText(bytes: Long): String {
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes / 1000.0
    var unit = 0
    while (value >= 1000 && unit < units.lastIndex) {
        value /= 1000
        unit++
    }
    if (bytes < 1000) return "$bytes B"
    val number = if (value < 10) String.format(Locale.US, "%.1f", value) else value.toLong().toString()
    return "$number ${units[unit]}"
}

/** A finish date: "Dec 1" this year, "Dec 1, 2025" before. */
fun dateText(epochSec: Double, zone: ZoneId = ZoneId.systemDefault(), now: Instant = Instant.now(), locale: Locale = Locale.getDefault()): String {
    val date = Instant.ofEpochSecond(epochSec.toLong()).atZone(zone).toLocalDate()
    val pattern = if (date.year == now.atZone(zone).year) "MMM d" else "MMM d, yyyy"
    return DateTimeFormatter.ofPattern(pattern, locale).format(date)
}

/** The line under a download's title, by its section. */
fun downloadDetail(
    download: OnDemandDownload,
    portalName: String,
    zone: ZoneId = ZoneId.systemDefault(),
    now: Instant = Instant.now(),
    twentyFour: Boolean = ClockFormat.is24Hour,
): String = when (sectionOf(download)) {
    DownloadSection.DOWNLOADING -> listOfNotNull(
        "${download.progress.coerceIn(0, 100)}%",
        download.sizeBytes?.takeIf { it > 0 }?.let { "${sizeText(it)} so far" },
    ).joinToString(" · ")
    DownloadSection.WAITING -> waitingText(download, portalName, zone, twentyFour)
    DownloadSection.FAILED -> download.error?.takeIf { it.isNotBlank() } ?: "Download failed"
    DownloadSection.DONE -> listOfNotNull(
        download.sizeBytes?.takeIf { it > 0 }?.let(::sizeText),
        (download.finishedAt ?: download.createdAt)?.let { dateText(it, zone, now) },
    ).joinToString(" · ").ifEmpty { "Downloaded" }
}

/** The name a download's portal goes by: the server's, else one the app knows, else its id. */
fun portalNameOf(download: OnDemandDownload, known: Map<String, String>): String =
    download.portalName?.takeIf { it.isNotBlank() }
        ?: known[download.item.portal]?.takeIf { it.isNotBlank() }
        ?: download.item.portal

/** How a download leaves the list: [CANCEL] while unfinished, [REMOVE] once done or failed. */
enum class DownloadRemoval(val label: String, val confirmTitle: String, val confirmText: String, val confirmButton: String) {
    CANCEL(
        "Cancel",
        "Cancel this download?",
        "It stops and leaves your list. Ask for it again any time.",
        "Cancel download",
    ),
    REMOVE(
        "Remove from list",
        "Remove it from your list?",
        "Only your list changes: a downloaded file stays on the server for Plex and Jellyfin.",
        "Remove from list",
    ),
}

fun removalOf(download: OnDemandDownload): DownloadRemoval = when (sectionOf(download)) {
    DownloadSection.DONE, DownloadSection.FAILED -> DownloadRemoval.REMOVE
    else -> DownloadRemoval.CANCEL
}

/** A failed download can be asked for again. */
fun canRetry(download: OnDemandDownload): Boolean =
    sectionOf(download) == DownloadSection.FAILED && download.item.key != null

/** The title page a download opens: its Movie, or the Series an Episode is from. */
fun titlePageOf(download: OnDemandDownload): OnDemandItem? {
    val item = download.item
    val id = item.id ?: item.seriesId ?: return null
    return OnDemandItem(
        portal = item.portal,
        id = id,
        kind = if (item.id != null) OnDemandItem.MOVIE else OnDemandItem.SERIES,
        name = download.title,
        poster = download.poster,
        portalName = download.portalName.orEmpty(),
    )
}

/** The page's empty state. */
fun emptyDownloadsText(canDownload: Boolean): String =
    if (canDownload) "Nothing here yet. Download a Movie or an Episode from its page." else "No downloads."

/** The count under the title: "3 downloads · 1 downloading". */
fun downloadsSummary(items: List<OnDemandDownload>): String? {
    if (items.isEmpty()) return null
    val running = items.count { sectionOf(it) == DownloadSection.DOWNLOADING }
    return listOfNotNull(
        if (items.size == 1) "1 download" else "${items.size} downloads",
        running.takeIf { it > 0 }?.let { "$it downloading" },
    ).joinToString(" · ")
}
