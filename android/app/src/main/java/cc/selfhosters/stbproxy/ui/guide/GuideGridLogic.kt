package cc.selfhosters.stbproxy.ui.guide

import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.GuideProgramme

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
