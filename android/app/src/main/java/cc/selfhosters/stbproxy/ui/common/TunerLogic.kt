package cc.selfhosters.stbproxy.ui.common

import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.TunerStatus

/*
 * Pure logic behind Tuner availability (`GET /api/tuners`): the "2 of 4 tuners free"
 * line, the all-busy notice and the marks on show cards. Only this viewer's own channels
 * get a mark of their own; no card says another viewer's channel is busy.
 */

const val PLAYING_ELSEWHERE = "Playing on another screen"

const val ALL_TUNERS_BUSY_NOTICE = "All tuners are in use. A channel that's already playing may still work."

/** "2 of 4 tuners free" ("1 of 1 tuner free"); null without a status or any Tuners. */
fun tunersFreeText(status: TunerStatus?): String? {
    val total = status?.total?.takeIf { it > 0 } ?: return null
    val free = status.free.coerceIn(0, total)
    return "$free of $total ${if (total == 1) "tuner" else "tuners"} free"
}

/** The notice for when every Tuner is in use; null otherwise. */
fun allTunersBusyNotice(status: TunerStatus?): String? =
    ALL_TUNERS_BUSY_NOTICE.takeIf { status != null && status.total > 0 && status.free <= 0 }

/** What a card shows about its channel's Tuner: [PLAYING_ELSEWHERE] or "Main is full". */
sealed interface TunerMark {
    val text: String

    /** This viewer plays it already (another device or Tile): joining it needs no Tuner. */
    data object Mine : TunerMark {
        override val text = PLAYING_ELSEWHERE
    }

    /** Its portal has no room for another channel while Tuners are free elsewhere. */
    data class PortalFull(val portalName: String) : TunerMark {
        override val text = "$portalName is full"
    }
}

/** `portal:channelId`, the key [TunerMarks.here] and the marks use. */
fun tunerKey(portal: String, channelId: String): String = "$portal:$channelId"

/**
 * A screen's [status] and the channels it is itself playing ([here], e.g. Multiview's
 * Tiles), which aren't "on another screen".
 */
data class TunerMarks(val status: TunerStatus?, val here: Set<String> = emptySet()) {

    private val mine: Set<String> = status?.mine.orEmpty().map { tunerKey(it.portal, it.channelId) }.toSet()

    /**
     * [channel]'s mark: [TunerMark.Mine] when this viewer plays it somewhere else (not
     * when it is [current] or [here]); else [TunerMark.PortalFull] when Tuners are free
     * but its portal has none; else nothing (all Tuners busy shows one notice instead).
     */
    fun markFor(channel: Channel, current: Boolean = false): TunerMark? {
        val status = status ?: return null
        val key = tunerKey(channel.portal, channel.channelId)
        if (key in mine) {
            return if (current || key in here) null else TunerMark.Mine
        }
        if (status.free <= 0) return null
        val portal = status.portals.firstOrNull { it.portal == channel.portal } ?: return null
        if (portal.free > 0) return null
        val name = portal.name.ifBlank { channel.portalName.ifBlank { channel.portal } }
        return TunerMark.PortalFull(name)
    }
}
