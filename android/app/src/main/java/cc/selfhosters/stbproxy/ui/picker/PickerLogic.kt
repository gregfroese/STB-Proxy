package cc.selfhosters.stbproxy.ui.picker

import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.ZapScope
import cc.selfhosters.stbproxy.data.recentChannels
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.ui.guide.channelKey
import cc.selfhosters.stbproxy.ui.home.featuredChannel
import java.time.Instant
import cc.selfhosters.stbproxy.ui.common.PortalOption
import cc.selfhosters.stbproxy.ui.common.distinctPortals
import cc.selfhosters.stbproxy.ui.common.effectivePortal
import cc.selfhosters.stbproxy.ui.common.BrowseTab

/** Rail entry for public channels that sit in no visible Block (`blocks: []`) or genre. */
const val OTHER_BLOCK = "Other"

/** The picker's favourites filter (spec follow-up). */
enum class ChannelFilter(val label: String) {
    ALL("All"),
    FAVOURITES("★ Favourites"),
    BLOCK_FAVOURITES("★ Block faves"),

    /** The channels last watched on this device, across every group (newest first). */
    RECENT("↺ Recent"),
}

/** Keep only the channels the [filter] selects. */
fun applyChannelFilter(channels: List<Channel>, filter: ChannelFilter): List<Channel> = when (filter) {
    ChannelFilter.ALL -> channels
    ChannelFilter.FAVOURITES -> channels.filter { it.favourite }
    ChannelFilter.BLOCK_FAVOURITES -> channels.filter { it.blockFavourites.isNotEmpty() }
    ChannelFilter.RECENT -> channels
}

/** Favourites first (overall, then block favourites), then by number and name. */
fun sortChannels(channels: List<Channel>): List<Channel> = channels.sortedWith(
    compareBy({ !it.favourite }, { it.blockFavourites.isEmpty() }, { it.number ?: "" }, { it.name }),
)

/** One entry of the Block rail: a name plus its current channel count. */
data class BlockEntry(val name: String, val count: Int)

/**
 * The Block rail in `/api/lineup` `blocks` order (alphabetical), with an
 * "Other" entry appended **last** when any channel has no visible Block
 * (spec 2.5).
 */
fun blockRail(blocks: List<String>, channels: List<Channel>): List<BlockEntry> {
    val entries = blocks.map { name -> BlockEntry(name, channels.count { name in it.blocks }) }
    val ungrouped = channels.count { it.blocks.isEmpty() }
    return if (ungrouped > 0) entries + BlockEntry(OTHER_BLOCK, ungrouped) else entries
}

/** Channels belonging to [block]; "Other" means the ungrouped public channels. */
fun channelsInBlock(channels: List<Channel>, block: String): List<Channel> =
    if (block == OTHER_BLOCK) channels.filter { it.blocks.isEmpty() }
    else channels.filter { block in it.blocks }

/**
 * Case-insensitive search across every Block, matching a channel's name or
 * number. A blank query returns all channels.
 */
fun searchChannels(channels: List<Channel>, query: String): List<Channel> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return channels
    return channels.filter { channel ->
        channel.name.lowercase().contains(needle) ||
            channel.number?.contains(needle) == true
    }
}

/** Per-Block match counts for the search rail, keyed by rail entry name. */
fun blockMatchCounts(
    channels: List<Channel>,
    blockNames: List<String>,
    query: String,
): Map<String, Int> {
    val matched = searchChannels(channels, query)
    return blockNames.associateWith { block -> channelsInBlock(matched, block).size }
}

/**
 * The `+N` badge count: how many *other* Blocks this channel is in, beyond the
 * active rail entry. Zero while searching (all tags are shown) and on "Other".
 */
fun extraBlockCount(channel: Channel, activeBlock: String?, searching: Boolean): Int {
    if (searching || activeBlock == null || activeBlock == OTHER_BLOCK) return 0
    return channel.blocks.count { it != activeBlock }
}

/**
 * The Block a channel is launched into the player from (its zap list): the
 * active rail entry when the channel belongs to it, else the channel's first
 * Block, else "Other".
 */
fun launchBlockFor(channel: Channel, activeBlock: String?): String {
    if (activeBlock == OTHER_BLOCK && channel.blocks.isEmpty()) return OTHER_BLOCK
    if (activeBlock != null && activeBlock != OTHER_BLOCK && activeBlock in channel.blocks) {
        return activeBlock
    }
    return channel.blocks.firstOrNull() ?: OTHER_BLOCK
}

/**
 * The mode actually used: a preference of [GroupMode.BLOCKS] still falls back to
 * [GroupMode.GENRES] when the account has no visible Blocks, so nothing is
 * dumped into a lone "Other" bucket.
 */
fun effectiveGroupMode(pref: GroupMode, blocks: List<String>): GroupMode =
    if (blocks.isEmpty()) GroupMode.GENRES else pref

/** A channel's Genre as a rail name, or [OTHER_BLOCK] when the portal gave none. */
fun genreName(channel: Channel): String {
    val genre = channel.genre?.trim().orEmpty()
    return genre.ifEmpty { OTHER_BLOCK }
}

/** The Genre rail: distinct genres (case-insensitively sorted), "Other" last. */
fun genreRail(channels: List<Channel>): List<BlockEntry> {
    val canonical = linkedMapOf<String, String>()
    channels.forEach { channel ->
        val genre = channel.genre?.trim().orEmpty()
        if (genre.isNotEmpty()) canonical.putIfAbsent(genre.lowercase(), genre)
    }
    val entries = canonical.values
        .sortedBy { it.lowercase() }
        .map { name ->
            val count = channels.count { it.genre?.trim().orEmpty().lowercase() == name.lowercase() }
            BlockEntry(name, count)
        }
    val other = channels.count { it.genre?.trim().orEmpty().isEmpty() }
    return if (other > 0) entries + BlockEntry(OTHER_BLOCK, other) else entries
}

/** The rail for [mode]: Blocks in operator order, or Genres alphabetically. */
fun groupRail(mode: GroupMode, blocks: List<String>, channels: List<Channel>): List<BlockEntry> =
    if (mode == GroupMode.GENRES) genreRail(channels) else blockRail(blocks, channels)

/** Channels belonging to [group], interpreted by [mode]. */
fun channelsInGroup(mode: GroupMode, channels: List<Channel>, group: String): List<Channel> {
    if (mode == GroupMode.BLOCKS) return channelsInBlock(channels, group)
    val target = group.lowercase()
    return channels.filter { channel ->
        val genre = channel.genre?.trim().orEmpty()
        if (group == OTHER_BLOCK) genre.isEmpty() else genre.lowercase() == target
    }
}

/** Per-group match counts for the search rail, keyed by rail entry name. */
fun groupMatchCounts(
    mode: GroupMode,
    channels: List<Channel>,
    groupNames: List<String>,
    query: String,
): Map<String, Int> {
    val matched = searchChannels(channels, query)
    return groupNames.associateWith { group -> channelsInGroup(mode, matched, group).size }
}

/**
 * The `+N` badge: how many other groups the channel belongs to. Always 0 in
 * genre mode — a channel has exactly one genre.
 */
fun extraGroupCount(mode: GroupMode, channel: Channel, activeGroup: String?, searching: Boolean): Int =
    if (mode == GroupMode.GENRES) 0 else extraBlockCount(channel, activeGroup, searching)

/** The group a channel is launched into the player from (its zap list). */
fun launchGroupFor(mode: GroupMode, channel: Channel, activeGroup: String?): String =
    if (mode == GroupMode.GENRES) genreName(channel) else launchBlockFor(channel, activeGroup)

/** The lineup's portals, in lineup order: what Live TV's portal filter offers. */
fun lineupPortals(channels: List<Channel>): List<PortalOption> =
    distinctPortals(channels.map { it.portal to it.portalName })

/** The channels from [portal]; every channel when it is null (all portals). */
fun channelsOfPortal(channels: List<Channel>, portal: String?): List<Channel> =
    if (portal == null) channels else channels.filter { it.portal == portal }

/**
 * The rail for [mode] over [portal]'s channels: with a portal chosen, a Block or Genre
 * with nothing from it is left out.
 */
fun portalGroupRail(mode: GroupMode, blocks: List<String>, channels: List<Channel>, portal: String?): List<BlockEntry> {
    val rail = groupRail(mode, blocks, channelsOfPortal(channels, portal))
    return if (portal == null) rail else rail.filter { it.count > 0 }
}

/**
 * Live TV's "All" chip: a hero and a row per Block or Genre instead of one group's grid.
 * Not a name any Block or Genre can have.
 */
const val ALL_GROUPS = "\u0000all"

/** The chip shown selected: [active] while the rail still has it (or it is [ALL_GROUPS]), else All. */
fun activeGroupIn(rail: List<BlockEntry>, active: String?): String =
    active?.takeIf { name -> name == ALL_GROUPS || rail.any { it.name == name } } ?: ALL_GROUPS

/** A channel's portal name for its tag, falling back to the portal's id. */
fun portalLabel(channel: Channel): String = channel.portalName.ifBlank { channel.portal }

/** The title of Live TV's first row, the favourites. */
const val FAVOURITES_SHELF = "Favourites"

/** The title of Live TV's Recent row, the channels last watched. */
const val RECENT_SHELF = "Recent"

/**
 * One row of Live TV's All view: [group] is the Block or Genre it opens, null for
 * Favourites and Recent; [recent] marks the Recent row (its cards can be removed).
 */
data class LiveShelf(val title: String, val group: String?, val channels: List<Channel>, val recent: Boolean = false)

/**
 * Live TV's All view: Recent first, then Favourites (both only under the All filter: the
 * other filters already narrow every row), then one row per [rail] entry, each [filter]ed
 * and sorted. [recent] is the history as channels, newest first, already kept to the
 * chosen portal. Rows with nothing left are left out.
 */
fun liveShelves(
    mode: GroupMode,
    rail: List<BlockEntry>,
    channels: List<Channel>,
    filter: ChannelFilter,
    recent: List<Channel> = emptyList(),
): List<LiveShelf> {
    val all = filter == ChannelFilter.ALL
    val favourites = if (all) sortChannels(channels.filter { it.favourite }) else emptyList()
    val head = listOfNotNull(
        recent.takeIf { all && it.isNotEmpty() }?.let { LiveShelf(RECENT_SHELF, null, it, recent = true) },
        favourites.takeIf { it.isNotEmpty() }?.let { LiveShelf(FAVOURITES_SHELF, null, it) },
    )
    return head + rail.mapNotNull { entry ->
        sortChannels(applyChannelFilter(channelsInGroup(mode, channels, entry.name), filter))
            .takeIf { it.isNotEmpty() }
            ?.let { LiveShelf(entry.name, entry.name, it) }
    }
}

/**
 * What a Live TV style channel browser shows for one set of choices: Live TV itself and
 * Multiview's channel picker. [channels] are the chosen [portal]'s (all of them when it
 * is null); [rail] is the Block or Genre chips with something from that portal; with the
 * All chip ([showAll]) the [shelves] show, otherwise one [grid] (a group, search results
 * across every group, or Recent). [groupCounts] are the chips' match counts while searching.
 */
data class LiveChannelView(
    val mode: GroupMode,
    val portals: List<PortalOption>,
    val portal: String?,
    val channels: List<Channel>,
    val rail: List<BlockEntry>,
    val activeGroup: String,
    val searching: Boolean,
    val showingRecent: Boolean,
    val showAll: Boolean,
    val shelves: List<LiveShelf>,
    val grid: List<Channel>,
    val groupCounts: Map<String, Int>,
)

/**
 * Works out a [LiveChannelView] from the lineup and the viewer's choices: the Blocks /
 * Genres preference, the saved portal (see [effectivePortal]), the selected chip, the
 * search text, the favourites [filter] and (for [ChannelFilter.RECENT]) the [recentKeys].
 */
fun liveChannelView(
    groupMode: GroupMode,
    blocks: List<String>,
    lineup: List<Channel>,
    portalPref: String?,
    activeGroup: String?,
    query: String,
    filter: ChannelFilter,
    recentKeys: List<String> = emptyList(),
): LiveChannelView {
    val mode = effectiveGroupMode(groupMode, blocks)
    val portals = lineupPortals(lineup)
    val portal = effectivePortal(portalPref, portals)
    val channels = channelsOfPortal(lineup, portal)
    val rail = portalGroupRail(mode, blocks, lineup, portal)
    val active = activeGroupIn(rail, activeGroup)
    val searching = query.isNotBlank()
    val showingRecent = filter == ChannelFilter.RECENT
    val showAll = active == ALL_GROUPS && !searching && !showingRecent
    val grid = when {
        // Newest first, whatever group is selected; search narrows them.
        showingRecent -> recentChannels(recentKeys, channels).let { if (searching) searchChannels(it, query) else it }
        searching -> sortChannels(applyChannelFilter(searchChannels(channels, query), filter))
        showAll -> emptyList()
        else -> sortChannels(applyChannelFilter(channelsInGroup(mode, channels, active), filter))
    }
    return LiveChannelView(
        mode = mode,
        portals = portals,
        portal = portal,
        channels = channels,
        rail = rail,
        activeGroup = active,
        searching = searching,
        showingRecent = showingRecent,
        showAll = showAll,
        shelves = if (showAll) liveShelves(mode, rail, channels, filter, recentChannels(recentKeys, channels)) else emptyList(),
        grid = grid,
        groupCounts = if (searching) groupMatchCounts(mode, channels, rail.map { it.name }, query) else emptyMap(),
    )
}

/**
 * Where TV focus lands in a [view]: the card of the channel with [key] (`portal/channelId`)
 * when it is shown, else the first card. [shelf] is the row in the All view (0 in a grid);
 * [found] says whether [key]'s card is there.
 */
data class LiveFocusTarget(val shelf: Int, val index: Int, val found: Boolean)

fun liveFocusTarget(view: LiveChannelView, key: String?): LiveFocusTarget {
    fun keyOf(c: Channel) = "${c.portal}/${c.channelId}"
    if (view.showAll) {
        view.shelves.forEachIndexed { i, shelf ->
            val j = shelf.channels.indexOfFirst { keyOf(it) == key }
            if (j >= 0) return LiveFocusTarget(i, j, true)
        }
        return LiveFocusTarget(0, 0, false)
    }
    val j = view.grid.indexOfFirst { keyOf(it) == key }
    return LiveFocusTarget(0, j.coerceAtLeast(0), j >= 0)
}

/** Live TV's hero: something on now among the [filter]ed channels, a favourite when one is on. */
fun liveHeroChannel(
    channels: List<Channel>,
    nowNext: Map<String, NowNext>,
    now: Instant,
    filter: ChannelFilter,
): Channel? = featuredChannel(applyChannelFilter(channels, filter), nowNext, now)

/**
 * What a Live TV card zaps through: a Favourites row walks its own channels, in order;
 * anything else walks the channel's group ([group] when it is in it), kept to [portal].
 */
fun liveLaunchScope(
    mode: GroupMode,
    channel: Channel,
    group: String?,
    portal: String?,
    favourites: List<Channel>? = null,
): ZapScope {
    if (favourites != null) return ZapScope.Channels(favourites.map(::channelKey), FAVOURITES_SHELF)
    val launch = launchGroupFor(mode, channel, group?.takeIf { it != ALL_GROUPS })
    return ZapScope.Group(launch, launch, portal)
}

// ---- show tiles ----

const val NO_GUIDE_DATA = "No guide data"

/** "1h 50m left" / "12 min left" until [stop]; null without one. */
fun timeLeftLabel(stop: Instant?, now: Instant): String? {
    stop ?: return null
    val mins = ((stop.epochSecond - now.epochSecond) / 60).coerceAtLeast(0)
    return if (mins >= 60) "${mins / 60}h ${mins % 60}m left" else "$mins min left"
}

/** The big line on a show tile: the programme on now, else the channel's name. */
fun showTileHeadline(channel: Channel, nowNext: NowNext?): String =
    nowNext?.now?.title?.takeIf { it.isNotBlank() } ?: channel.name

/** The line under a show tile's channel name: "1h 50m left · Next <title>", or "No guide data". */
fun showTileMeta(nowNext: NowNext?, now: Instant): String {
    val programme = nowNext?.now ?: return NO_GUIDE_DATA
    return listOfNotNull(
        timeLeftLabel(programme.stop, now),
        nowNext.next?.title?.takeIf { it.isNotBlank() }?.let { "Next $it" },
    ).joinToString(" · ").ifEmpty { "On now" }
}

// ---- Live TV's tabs (`.scratch/ui-filters-prototype`, variant A) ----

/** Live TV's ★ Favourites tab: every favourite, in a grid. Not a name a Block or Genre can have. */
const val FAVOURITES_TAB = "\u0000favourites"

/** Live TV's Recent tab: the channels last watched here, newest first. */
const val RECENT_TAB = "\u0000recent"

/** The tab shown selected: [tab] while it is All, Favourites, Recent or still in the [rail], else All. */
fun activeTabIn(rail: List<BlockEntry>, tab: String?): String = when (tab) {
    FAVOURITES_TAB, RECENT_TAB -> tab
    else -> activeGroupIn(rail, tab)
}

/**
 * What Live TV shows for a [tab] (see [activeTabIn]): All is the hero and a row per group
 * (Recent and Favourites first), any other tab one grid — the favourites, the recent
 * channels (newest first) or one Block or Genre. [blockFavouritesOnly] (the Filter's
 * "Block favourites") keeps every tab to channels that are a favourite in some Block;
 * the portal keeps everything to that portal's channels.
 */
fun liveTabView(
    groupMode: GroupMode,
    blocks: List<String>,
    lineup: List<Channel>,
    portalPref: String?,
    tab: String?,
    blockFavouritesOnly: Boolean,
    recentKeys: List<String> = emptyList(),
): LiveChannelView {
    val mode = effectiveGroupMode(groupMode, blocks)
    val portals = lineupPortals(lineup)
    val portal = effectivePortal(portalPref, portals)
    val channels = channelsOfPortal(lineup, portal)
    val rail = portalGroupRail(mode, blocks, lineup, portal)
    val active = activeTabIn(rail, tab)
    val show = if (blockFavouritesOnly) ChannelFilter.BLOCK_FAVOURITES else ChannelFilter.ALL
    val recent = recentChannels(recentKeys, channels)
    val showAll = active == ALL_GROUPS
    val grid = when (active) {
        ALL_GROUPS -> emptyList()
        FAVOURITES_TAB -> sortChannels(applyChannelFilter(channels.filter { it.favourite }, show))
        RECENT_TAB -> applyChannelFilter(recent, show)
        else -> sortChannels(applyChannelFilter(channelsInGroup(mode, channels, active), show))
    }
    return LiveChannelView(
        mode = mode,
        portals = portals,
        portal = portal,
        channels = channels,
        rail = rail,
        activeGroup = active,
        searching = false,
        showingRecent = active == RECENT_TAB,
        showAll = showAll,
        shelves = if (showAll) liveShelves(mode, rail, channels, show, recent) else emptyList(),
        grid = grid,
        groupCounts = rail.associate { entry ->
            entry.name to applyChannelFilter(channelsInGroup(mode, channels, entry.name), show).size
        },
    )
}

/** Live TV's fixed tabs: All, ★ Favourites, Recent. */
fun liveFixedTabs(): List<BrowseTab> = listOf(
    BrowseTab(ALL_GROUPS, "All"),
    BrowseTab(FAVOURITES_TAB, "Favourites"),
    BrowseTab(RECENT_TAB, "Recent"),
)

/** A tab per Block or Genre of the [view], with its channel count (for the More list). */
fun liveGroupTabs(view: LiveChannelView): List<BrowseTab> =
    view.rail.map { BrowseTab(it.name, it.name, view.groupCounts[it.name] ?: it.count) }

/**
 * The count on Live TV's title line: the channels of a tab's grid, or under All every
 * channel the rows can show (each once, however many groups it is in).
 */
fun liveTabCount(view: LiveChannelView): Int =
    if (view.showAll) {
        view.shelves.filter { !it.recent && it.group != null }
            .flatMap { it.channels }
            .distinctBy { "${it.portal}/${it.channelId}" }
            .size
    } else {
        view.grid.size
    }
