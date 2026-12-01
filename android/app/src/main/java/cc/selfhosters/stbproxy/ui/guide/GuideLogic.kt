package cc.selfhosters.stbproxy.ui.guide

import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.resolvedFor
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.model.GuideHit
import cc.selfhosters.stbproxy.ui.common.BrowseTab
import cc.selfhosters.stbproxy.ui.common.PortalOption
import cc.selfhosters.stbproxy.ui.picker.ALL_GROUPS
import cc.selfhosters.stbproxy.ui.picker.BlockEntry
import cc.selfhosters.stbproxy.ui.picker.FAVOURITES_TAB
import cc.selfhosters.stbproxy.ui.picker.activeGroupIn
import cc.selfhosters.stbproxy.ui.picker.channelsInGroup
import cc.selfhosters.stbproxy.ui.picker.channelsOfPortal
import cc.selfhosters.stbproxy.ui.picker.effectiveGroupMode
import cc.selfhosters.stbproxy.ui.common.effectivePortal
import cc.selfhosters.stbproxy.ui.picker.lineupPortals
import cc.selfhosters.stbproxy.ui.picker.portalGroupRail
import java.time.Instant
import java.time.ZoneId

/** The operator's five match modes (ticket 09), defaulting to prefix. */
enum class GuideMode(val wire: String) {
    PREFIX("prefix"),
    WORDS("words"),
    CONTAINS("contains"),
    EXACT("exact"),
    REGEX("regex"),
}

const val GUIDE_LIMIT_DEFAULT = 200
const val GUIDE_LIMIT_MAX = 500
const val GUIDE_LIMIT_STEP = 200
const val GUIDE_DEBOUNCE_MS = 300L

/** "Showing first N of Y" while more results exist, else a plain count. */
fun resultCountLabel(shown: Int, total: Int): String = when {
    total > shown -> "Showing first $shown of $total"
    total == 1 -> "1 result"
    else -> "$total results"
}

/** The next page size for "Load more", capped at the maximum. */
fun nextGuideLimit(current: Int): Int = (current + GUIDE_LIMIT_STEP).coerceAtMost(GUIDE_LIMIT_MAX)

/** A Channel's identity — the GLOSSARY's `(portal, channelId)` pair, as one key. */
fun channelKey(channel: Channel): String = "${channel.portal}:${channel.channelId}"

/** The distinct Channels a set of hits airs on, in first-seen order (search zap scope). */
fun hitChannels(hits: List<GuideHit>, channels: List<Channel>): List<Channel> {
    val wanted = channels.associateBy { channelKey(it) }
    val seen = mutableSetOf<String>()
    val out = mutableListOf<Channel>()
    for (hit in hits) {
        val key = "${hit.portal}:${hit.channelId}"
        val channel = wanted[key] ?: continue
        if (seen.add(key)) out.add(channel)
    }
    return out
}

/**
 * The portal name a search hit's tag shows: hits carry only the portal's id, so its name
 * comes from a lineup channel of that portal; the id itself when none is listed.
 */
fun hitPortalName(hit: GuideHit, channels: List<Channel>): String =
    channels.firstOrNull { it.portal == hit.portal }?.portalName?.takeIf { it.isNotBlank() } ?: hit.portal

/** The channels whose current Programme is airing at [now] (the "On now" filter). */
fun airingChannels(
    channels: List<Channel>,
    nowNext: Map<String, NowNext>,
    now: Instant,
): List<Channel> = channels.filter { channel ->
    val current = nowNext.resolvedFor(channel.epgId, now)?.now ?: return@filter false
    val stop = current.stop
    !current.start.isAfter(now) && (stop == null || now.isBefore(stop))
}

/** The channel-name/number sub-filter. */
fun filterGuideChannels(channels: List<Channel>, text: String): List<Channel> {
    val needle = text.trim().lowercase()
    if (needle.isEmpty()) return channels
    return channels.filter {
        it.name.lowercase().contains(needle) || it.number?.contains(needle) == true
    }
}

/** True while a guide programme is on air at [now] (epoch seconds). */
fun programmeAiring(start: Long, stop: Long, now: Long): Boolean = start <= now && stop > now

/** The partial/unavailable-portals note shown above results, or null. */
fun guideNotice(failed: List<String>, partial: List<String>): String? {
    val parts = buildList {
        if (failed.isNotEmpty()) add("Guide unavailable for ${failed.joinToString(", ")}")
        if (partial.isNotEmpty()) add("Partial guide for ${partial.joinToString(", ")}")
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

// ---- the Guide's tabs (All, ★ Favourites, each Block or Genre) ----

/** What the Guide shows for its Filter and tab: the grid's channels, and the tabs to offer. */
data class GuideTabView(
    val mode: GroupMode,
    val portals: List<PortalOption>,
    /** The portal kept to (null: every portal). */
    val portal: String?,
    val rail: List<BlockEntry>,
    /** The tab selected: [ALL_GROUPS], [FAVOURITES_TAB] or a Block or Genre. */
    val active: String,
    /** The grid's channels, in lineup order. */
    val channels: List<Channel>,
)

/**
 * The Guide for [tab]: All is every channel (of the [portalPref] portal, while the lineup
 * has it), Favourites the starred ones, a Block or Genre its channels. A tab the lineup
 * no longer has falls back to All.
 */
fun guideTabView(
    groupMode: GroupMode,
    blocks: List<String>,
    lineup: List<Channel>,
    portalPref: String?,
    tab: String?,
): GuideTabView {
    val mode = effectiveGroupMode(groupMode, blocks)
    val portals = lineupPortals(lineup)
    val portal = effectivePortal(portalPref, portals)
    val channels = channelsOfPortal(lineup, portal)
    val rail = portalGroupRail(mode, blocks, lineup, portal)
    val active = if (tab == FAVOURITES_TAB) FAVOURITES_TAB else activeGroupIn(rail, tab)
    val shown = when (active) {
        ALL_GROUPS -> channels
        FAVOURITES_TAB -> channels.filter { it.favourite }
        else -> channelsInGroup(mode, channels, active)
    }
    return GuideTabView(mode, portals, portal, rail, active, shown)
}

/** The Guide's fixed tabs: All, ★ Favourites. */
fun guideFixedTabs(): List<BrowseTab> = listOf(BrowseTab(ALL_GROUPS, "All"), BrowseTab(FAVOURITES_TAB, "Favourites"))

/** A tab per Block or Genre, with its channel count (for the More list). */
fun guideGroupTabs(view: GuideTabView): List<BrowseTab> = view.rail.map { BrowseTab(it.name, it.name, it.count) }

/**
 * The Filter's "Channels without a guide: Hide": [channels] less those the grid had no
 * programmes for in its window ([grid] by [gridKey], an empty list or one of [empty]).
 * Channels not loaded yet stay until they are.
 */
fun withGuide(channels: List<Channel>, grid: Map<String, List<*>>, empty: Set<String>): List<Channel> =
    channels.filter { channel ->
        val key = gridKey(channel)
        key !in empty && grid[key]?.isEmpty() != true
    }

/**
 * The time control's label: "Now" around now, "Tonight" at 6 PM today, else the day and
 * time the page starts ("Tomorrow 0:00").
 */
fun guideTimeLabel(pageStart: Long?, nowSec: Long, zone: ZoneId, time: (Long) -> String): String {
    guidePageChips(pageStart, nowSec, zone).firstOrNull { it.selected }?.let { return it.label }
    val window = shownGridWindow(pageStart, nowSec)
    return "${dayWord(window.from, nowSec, zone)} ${time(window.from)}"
}

/** The Guide's title line: "45 channels · Updated 2 min ago" (either part when known). */
fun guideMeta(count: Int?, loadedAt: Double?, nowSec: Long): String? = listOfNotNull(
    count?.let { if (it == 1) "1 channel" else "$it channels" },
    guideUpdatedLabel(loadedAt, nowSec)?.replaceFirst("Guide updated", "Updated"),
).joinToString(" · ").ifEmpty { null }
