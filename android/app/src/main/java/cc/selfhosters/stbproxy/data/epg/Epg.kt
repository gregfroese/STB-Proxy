package cc.selfhosters.stbproxy.data.epg

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * How the app writes a time of day. It follows the device's 12/24-hour setting:
 * [is24Hour] is set from it when the app starts or comes back to the foreground
 * (`MainActivity`), so "19:45" reads "7:45 PM" on a 12-hour device.
 */
object ClockFormat {
    @Volatile
    var is24Hour: Boolean = true

    private val H24: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm")
    private fun h12(): DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())

    /** [instant] as a time of day in [zone]: "19:45", or "7:45 PM" in 12-hour mode. */
    fun format(instant: Instant, zone: ZoneId = ZoneId.systemDefault(), twentyFour: Boolean = is24Hour): String =
        (if (twentyFour) H24 else h12()).format(instant.atZone(zone))
}

/**
 * One XMLTV programme (spec 2.8). [stop] is nullable: the `getShortEpg`
 * fallback may omit it. The episode fields come from TVmaze when the server matched
 * the programme (`<sub-title>`, `<episode-num>`, `<new/>`, `<icon>`); null otherwise.
 */
data class Programme(
    val title: String,
    val start: Instant,
    val stop: Instant? = null,
    val description: String? = null,
    val season: Int? = null,
    val number: Int? = null,
    val episodeTitle: String? = null,
    val isNew: Boolean = false,
    val showImage: String? = null,
) {
    /** `start–stop` (or just the start when [stop] is missing) in [zone]. */
    fun timeRange(zone: ZoneId): String {
        val startText = ClockFormat.format(start, zone)
        val stopText = stop?.let { ClockFormat.format(it, zone) }
        return if (stopText != null) "$startText–$stopText" else startText
    }
}

/**
 * The only two programmes the picker/player needs per channel (spec 2.6/2.8):
 * the one airing now and the earliest one still to come.
 */
data class NowNext(
    val now: Programme? = null,
    val next: Programme? = null,
)

/**
 * Re-derives the now/next to display at [now] from a stored snapshot. While the
 * stored `now` is still airing it is kept; once it has ended, the stored `next`
 * is promoted if it has started. A programme with a null `stop` never expires.
 * Every screen that shows what's on goes through this, so a guide fetched an hour
 * ago never shows a programme that has ended.
 */
fun resolveNowNext(stored: NowNext?, now: Instant): NowNext? {
    val snapshot = stored ?: return null
    val current = snapshot.now
    val stillAiring = current != null &&
        !current.start.isAfter(now) &&
        (current.stop == null || now.isBefore(current.stop))
    if (stillAiring) return snapshot

    val promoted = snapshot.next?.takeIf { !it.start.isAfter(now) }
    return if (promoted != null) {
        NowNext(now = promoted, next = null)
    } else {
        NowNext(now = null, next = snapshot.next)
    }
}

/** The now/next of the channel with [epgId] at [now], resolved; null when the guide has nothing for it. */
fun Map<String, NowNext>.resolvedFor(epgId: String?, now: Instant): NowNext? =
    epgId?.let { resolveNowNext(this[it], now) }

/**
 * When a guide snapshot goes stale: the earliest moment after [after] at which a
 * stored programme ends or the next one starts. Screens refetch the guide then, so
 * "next" is filled in again. Null when the snapshot holds no future boundary.
 */
fun nextGuideBoundary(snapshot: Map<String, NowNext>, after: Instant): Instant? =
    snapshot.values.asSequence()
        .flatMap { sequenceOf(it.now?.stop, it.next?.start, it.next?.stop) }
        .filterNotNull()
        .filter { it.isAfter(after) }
        .minOrNull()

/** The longest a screen keeps a guide snapshot before fetching it again, boundary or not. */
const val GUIDE_MAX_AGE_SECONDS = 30 * 60L

/** The longest a screen keeps its channel list before fetching it again while it shows. */
const val LINEUP_MAX_AGE_SECONDS = 10 * 60L

/**
 * Whether a screen showing [snapshot] (fetched at [fetchedAt], null if never) should
 * fetch the guide again at [now]: never fetched, past one of its programme boundaries,
 * or older than [GUIDE_MAX_AGE_SECONDS].
 */
fun guideRefreshDue(snapshot: Map<String, NowNext>, fetchedAt: Instant?, now: Instant): Boolean {
    if (olderThan(fetchedAt, now, GUIDE_MAX_AGE_SECONDS)) return true
    val boundary = nextGuideBoundary(snapshot, fetchedAt!!) ?: return false
    return !now.isBefore(boundary)
}

/**
 * How long to wait before checking [guideRefreshDue] again: until the snapshot's next
 * boundary (or its maximum age), but at least 30 s and at most 5 min, so a burst of
 * boundaries doesn't hammer the server and a device waking from sleep catches up soon.
 */
fun guideRecheckDelayMs(snapshot: Map<String, NowNext>, fetchedAt: Instant?, now: Instant): Long {
    val min = 30_000L
    val max = 5 * 60_000L
    if (fetchedAt == null) return min
    val due = listOfNotNull(nextGuideBoundary(snapshot, fetchedAt), fetchedAt.plusSeconds(GUIDE_MAX_AGE_SECONDS)).min()
    return (due.toEpochMilli() - now.toEpochMilli()).coerceIn(min, max)
}

/** True when something fetched at [fetchedAt] (null if never) is [maxAgeSeconds] old or more at [now]. */
fun olderThan(fetchedAt: Instant?, now: Instant, maxAgeSeconds: Long): Boolean =
    fetchedAt == null || !now.isBefore(fetchedAt.plusSeconds(maxAgeSeconds))
