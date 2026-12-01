package cc.selfhosters.stbproxy.ui.guide

import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.GuideProgramme
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** Half an hour, the grid's time-slot width, in seconds. */
const val GRID_SLOT_SEC = 1800L

/** How much the grid shows at once: 6 hours. */
const val GRID_SPAN_SEC = 6 * 3600L

/** The grid's window: from half an hour ago (floored to the half hour), for 6 hours. */
data class GridWindow(val from: Long, val to: Long) {
    val minutes: Long get() = (to - from) / 60

    /** The start of every half-hour slot in the window. */
    val slots: List<Long> get() = (from until to step GRID_SLOT_SEC).toList()

    /** Where [epochSec] falls, in minutes from [from] (may be outside 0..[minutes]). */
    fun minuteOf(epochSec: Long): Float = (epochSec - from) / 60f
}

fun gridWindow(nowSec: Long): GridWindow {
    val from = ((nowSec - GRID_SLOT_SEC) / GRID_SLOT_SEC) * GRID_SLOT_SEC
    return GridWindow(from, from + GRID_SPAN_SEC)
}

/** How far ahead "Later" pages: two days past the window around now. */
const val GRID_AHEAD_SEC = 48 * 3600L

/** "Later" moves on by the window less half an hour, so the last half hour shown leads the next page. */
const val GRID_PAGE_SEC = GRID_SPAN_SEC - GRID_SLOT_SEC

/** "Tonight" starts at 6 PM. */
const val TONIGHT_HOUR = 18

/** A 6-hour window starting at [fromSec] (floored to the half hour). */
fun gridWindowFrom(fromSec: Long): GridWindow {
    val from = Math.floorDiv(fromSec, GRID_SLOT_SEC) * GRID_SLOT_SEC
    return GridWindow(from, from + GRID_SPAN_SEC)
}

/**
 * The window the grid shows: from the page chosen ([pageStart]), or around now when none
 * is (or when time has caught up with it).
 */
fun shownGridWindow(pageStart: Long?, nowSec: Long): GridWindow {
    val current = gridWindow(nowSec)
    return pageStart?.let(::gridWindowFrom)?.takeIf { it.from > current.from } ?: current
}

/** Today's 6 PM in [zone], when it's still far enough off to be worth a jump; else null. */
fun tonightStart(nowSec: Long, zone: ZoneId): Long? {
    val evening = Instant.ofEpochSecond(nowSec).atZone(zone).toLocalDate()
        .atTime(TONIGHT_HOUR, 0).atZone(zone).toEpochSecond()
    // Within two hours of the window around now, "Now" already shows tonight.
    return evening.takeIf { it >= gridWindow(nowSec).from + 4 * GRID_SLOT_SEC }
}

/** One of the Guide's jumps: Now, Tonight or Later; [start] null is the window around now. */
data class GuidePageChip(val label: String, val start: Long?, val selected: Boolean)

/**
 * The jumps past the 6 hours on screen: Now (back to the window around now), Tonight
 * (6 PM today, until that's near) and Later (the next window, up to two days ahead).
 */
fun guidePageChips(pageStart: Long?, nowSec: Long, zone: ZoneId): List<GuidePageChip> {
    val shown = shownGridWindow(pageStart, nowSec)
    val atNow = shown == gridWindow(nowSec)
    val tonight = tonightStart(nowSec, zone)
    val later = (shown.from + GRID_PAGE_SEC).takeIf { it <= gridWindow(nowSec).from + GRID_AHEAD_SEC }
    return listOfNotNull(
        GuidePageChip("Now", null, atNow),
        tonight?.let { GuidePageChip("Tonight", it, shown.from == gridWindowFrom(it).from) },
        later?.let { GuidePageChip("Later", it, false) },
    )
}

/** "Today", "Tomorrow", "Yesterday" or the weekday ("Wed") of [epochSec] in [zone]. */
fun dayWord(epochSec: Long, nowSec: Long, zone: ZoneId, locale: Locale = Locale.getDefault()): String {
    val day = Instant.ofEpochSecond(epochSec).atZone(zone).toLocalDate()
    val today = Instant.ofEpochSecond(nowSec).atZone(zone).toLocalDate()
    return when (day) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        today.minusDays(1) -> "Yesterday"
        else -> day.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
    }
}

/** "Today 18:00–0:00": the window shown, when it isn't the one around now; else null. */
fun gridWindowCaption(window: GridWindow, nowSec: Long, zone: ZoneId, time: (Long) -> String): String? {
    if (window == gridWindow(nowSec)) return null
    return "${dayWord(window.from, nowSec, zone)} ${time(window.from)}–${time(window.to)}"
}

/** True for a slot at local midnight, whose time label gets its day ("Wed 0:00"). */
fun startsDay(epochSec: Long, zone: ZoneId): Boolean {
    val at = Instant.ofEpochSecond(epochSec).atZone(zone)
    return at.hour == 0 && at.minute == 0
}

/** "Guide updated just now / 12 min ago / 3 h ago / 2 days ago", from the server's `loadedAt`. */
fun guideUpdatedLabel(loadedAt: Double?, nowSec: Long): String? {
    if (loadedAt == null || loadedAt <= 0) return null
    val minutes = ((nowSec - loadedAt.toLong()) / 60).coerceAtLeast(0)
    val ago = when {
        minutes < 1 -> return "Guide updated just now"
        minutes < 60 -> "$minutes min"
        minutes < 48 * 60 -> "${minutes / 60} h"
        else -> "${minutes / (24 * 60)} days"
    }
    return "Guide updated $ago ago"
}

/** The `portal:channelId` key the grid endpoint takes and answers with. */
fun gridKey(channel: Channel): String = "${channel.portal}:${channel.channelId}"

fun gridKey(portal: String, channelId: String): String = "$portal:$channelId"

/** One programme placed on the grid: its clipped start/end in minutes from the window start. */
data class GridCell(
    val programme: GuideProgramme,
    val startMin: Float,
    val endMin: Float,
    val airing: Boolean,
    val past: Boolean,
)

/** [programmes] clipped to [window], in order, each marked airing / past against [nowSec]. */
fun gridCells(programmes: List<GuideProgramme>, window: GridWindow, nowSec: Long): List<GridCell> =
    programmes
        .filter { it.stop > window.from && it.start < window.to && it.stop > it.start }
        .sortedBy { it.start }
        .map {
            GridCell(
                programme = it,
                startMin = window.minuteOf(maxOf(it.start, window.from)),
                endMin = window.minuteOf(minOf(it.stop, window.to)),
                airing = it.start <= nowSec && it.stop > nowSec,
                past = it.stop <= nowSec,
            )
        }

/** How far through [programme] we are at [nowSec], 0..1. */
fun programmeProgress(programme: GuideProgramme, nowSec: Long): Float {
    val total = programme.stop - programme.start
    if (total <= 0) return 0f
    return ((nowSec - programme.start).toFloat() / total).coerceIn(0f, 1f)
}
