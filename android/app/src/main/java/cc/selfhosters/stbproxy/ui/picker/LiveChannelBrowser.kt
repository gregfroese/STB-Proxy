package cc.selfhosters.stbproxy.ui.picker

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import cc.selfhosters.stbproxy.ui.common.focusLift
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.resolvedFor
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.ui.common.designSizes
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.common.showPortalFilter
import cc.selfhosters.stbproxy.ui.theme.Tokens
import kotlinx.coroutines.delay
import java.time.Instant

import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import cc.selfhosters.stbproxy.ui.common.BrowseHeader
import cc.selfhosters.stbproxy.ui.common.BrowseTabRow
import cc.selfhosters.stbproxy.ui.common.FilterOption
import cc.selfhosters.stbproxy.ui.common.FilterPanel
import cc.selfhosters.stbproxy.ui.common.FilterSection
import cc.selfhosters.stbproxy.ui.common.HeaderIcon
import cc.selfhosters.stbproxy.ui.common.TvPill
import cc.selfhosters.stbproxy.ui.common.rememberBrowseFocus
import cc.selfhosters.stbproxy.ui.common.tabStrip
import cc.selfhosters.stbproxy.ui.common.LiveFilters
import cc.selfhosters.stbproxy.ui.common.liveFiltersChanged
import cc.selfhosters.stbproxy.ui.common.ALL_PORTALS_LABEL
import cc.selfhosters.stbproxy.ui.common.ChannelTableRow
import cc.selfhosters.stbproxy.ui.common.ChannelTableHeader
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
/*
 * The pieces Live TV and Multiview's channel picker share: the channel list (a section per
 * group under All, else one list), a row per channel, on phones and TVs alike.
 */

/** The list's one column: Live TV and the picker lay their rows out in a grid for its span and state. */
internal val LiveColumns = GridCells.Fixed(1)

/**
 * The channels of a [view] as a table: under the All chip a section per group (Favourites
 * first) with its first [LIST_SHELF_ROWS] rows and "See all N" ([onSeeAll], with the tab
 * to open), otherwise one list or [emptyText], each under column heads. [focus] says which
 * row the screen seeds TV focus on; [shelfTile] and [gridTile] draw a row, told whether it
 * is that one. [seeAllReturn]: TV, the section (by its tab) whose See all focus returns to
 * (Back from its tab), with the requester.
 */
internal fun LazyGridScope.liveChannelItems(
    view: LiveChannelView,
    gutter: Dp,
    emptyText: String,
    onSeeAll: (String) -> Unit,
    focus: LiveFocusTarget,
    shelfTile: @Composable (shelf: LiveShelf, channel: Channel, focusHere: Boolean) -> Unit,
    gridTile: @Composable (channel: Channel, focusHere: Boolean) -> Unit,
    seeAllReturn: Pair<String, FocusRequester>? = null,
) {
    val empty = if (view.showAll) view.shelves.isEmpty() else view.grid.isEmpty()
    if (empty) {
        item(key = "__empty__") { EmptyNotice(if (view.showAll) NO_MATCH_NOTICE else emptyText) }
        return
    }
    if (!view.showAll) {
        item(key = "__heads__") { ChannelTableHeader(gutter, Modifier.rowBleed(gutter)) }
        itemsIndexed(view.grid, key = { _, c -> rowKey(c) }) { j, c -> gridTile(c, j == focus.index) }
        return
    }
    view.shelves.forEachIndexed { i, shelf ->
        val key = shelfTab(shelf)
        item(key = "title:$key") { ListSectionTitle(shelf.title, shelf.channels.size) }
        item(key = "heads:$key") { ChannelTableHeader(gutter, Modifier.rowBleed(gutter)) }
        itemsIndexed(shelf.channels.take(LIST_SHELF_ROWS), key = { _, c -> "$key/${rowKey(c)}" }) { j, c ->
            shelfTile(shelf, c, i == focus.shelf && j == focus.index)
        }
        if (shelf.channels.size > LIST_SHELF_ROWS) {
            item(key = "more:$key") {
                SeeAllLink(shelf.channels.size, seeAllReturn?.takeIf { it.first == key }?.second) { onSeeAll(key) }
            }
        }
    }
}

@Composable
private fun ListSectionTitle(title: String, count: Int) {
    val inset = if (isTvDevice()) 14.dp else 0.dp
    Row(Modifier.fillMaxWidth().padding(start = inset, end = inset, top = 22.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
        Text(title, color = Tokens.Text1, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text("$count", color = Tokens.Text3, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** "See all N ›" under a section; on TV a stop for the D-pad, with a ring while focused. */
@Composable
private fun SeeAllLink(count: Int, focusRequester: FocusRequester?, onClick: () -> Unit) {
    val tv = isTvDevice()
    val shape = RoundedCornerShape(8.dp)
    // The list stretches its items: the box takes the width, so the link (and its ring) hugs its text.
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            "See all $count ›",
            color = Tokens.Accent,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .then(if (tv) Modifier.focusLift(shape, scale = 1f, ring = 2.dp).clip(shape) else Modifier)
                .clickable(onClick = onClick)
                .padding(horizontal = if (tv) 14.dp else 0.dp, vertical = 8.dp),
        )
    }
}

/** A row runs edge to edge on a phone (under the list's side padding); on TV it stays inside it. */
@Composable
internal fun Modifier.rowBleed(gutter: Dp): Modifier = if (isTvDevice()) this else bleed(gutter)

@Composable
internal fun EmptyNotice(text: String) {
    val palette = pickerPalette()
    Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
        BasicText(text, style = TextStyle(color = palette.muted, fontSize = 14.sp, fontFamily = cc.selfhosters.stbproxy.ui.theme.Inter))
    }
}

internal const val NO_MATCH_NOTICE = "No channels"

/** Lets a full-width grid row run under the grid's side padding ([gutter] each side). */
internal fun Modifier.bleed(gutter: Dp): Modifier = layout { measurable, constraints ->
    val extra = gutter.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(
            minWidth = constraints.minWidth + extra * 2,
            maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + extra * 2 else constraints.maxWidth,
        ),
    )
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

/**
 * Multiview's channel picker (spec 2.7 Pick): Live TV over the whole screen, so one Tile's
 * channel can be chosen without leaving the grid. The same header, tabs (All, Favourites,
 * Recent, each Block or Genre, More), Filter (Blocks / Genres and the portal shared with
 * Live TV through [groupMode] / [portalPref], Block favourites) and channel rows, plus a
 * search field: the picker can't send you to the Search tab. The Tile's [current] channel
 * is outlined and focused first on TV. Choosing a channel hands it to [onSelect]; Back or
 * ✕ cancels.
 */
@Composable
fun ChannelPickerOverlay(
    title: String,
    blocks: List<String>,
    channels: List<Channel>,
    groupMode: GroupMode,
    nowNext: Map<String, NowNext>,
    portalPref: String?,
    onPortalChange: (String?) -> Unit,
    onGroupModeChange: (GroupMode) -> Unit,
    onSelect: (Channel) -> Unit,
    onDismiss: () -> Unit,
    current: Channel? = null,
    recentKeys: List<String> = emptyList(),
) {
    val palette = pickerPalette()
    val sizes = designSizes()
    val isTv = isTvDevice()
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf(ALL_GROUPS) }
    var blockFavouritesOnly by rememberSaveable { mutableStateOf(false) }
    var panel by remember { mutableStateOf<LivePanel?>(null) }
    val now by produceState(Instant.now()) {
        while (true) {
            delay(60_000)
            value = Instant.now()
        }
    }
    val view = remember(groupMode, blocks, channels, portalPref, tab, blockFavouritesOnly, query, recentKeys) {
        pickerTabView(groupMode, blocks, channels, portalPref, tab, blockFavouritesOnly, query, recentKeys)
    }
    val currentKey = current?.let(::rowKey)
    val focus = liveFocusTarget(view, currentKey)
    val gridState = rememberLazyGridState()
    val cardFocus = remember { FocusRequester() }
    val browseFocus = rememberBrowseFocus()
    // TV: set once the row focus is seeded on has taken it.
    var cardFocused by remember { mutableStateOf(false) }
    fun nn(c: Channel): NowNext? = nowNext.resolvedFor(c.epgId, now)

    @Composable
    fun PickRow(c: Channel, here: Boolean) = ChannelTableRow(
        channel = c,
        nowNext = nn(c),
        onClick = { onSelect(c) },
        gutter = sizes.gutter,
        now = now,
        current = rowKey(c) == currentKey,
        modifier = Modifier.rowBleed(sizes.gutter),
        focusRequester = if (isTv && here) cardFocus else null,
        onFocused = { if (here) cardFocused = true },
    )
    fun selectTab(key: String) {
        tab = key
        query = ""
    }
    fun closePanel() {
        val was = panel
        panel = null
        if (isTv) scope.launch { if (was == LivePanel.FILTER) browseFocus.focusFilter() else browseFocus.focusTabs() }
    }
    val groupByOffered = blocks.isNotEmpty()
    val strip = tabStrip(liveFixedTabs(), liveGroupTabs(view), view.activeGroup)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        if (isTv) {
            // TV: start on the Tile's channel (else the first row). The grid lays its
            // rows out a frame or two later, so try until focus is in.
            LaunchedEffect(Unit) {
                suspend fun tryFocus(): Boolean {
                    repeat(20) {
                        runCatching { cardFocus.requestFocus() }
                        if (cardFocused) return true
                        delay(50)
                    }
                    return false
                }
                if (!tryFocus()) {
                    // The row is not laid out yet (further down): bring it in, then focus it.
                    gridState.scrollToItem(liveListIndex(view, focus))
                    delay(100)
                    tryFocus()
                }
            }
        }
        when (panel) {
            LivePanel.FILTER -> FilterPanel(
                title = "Filter",
                sections = listOfNotNull(
                    FilterSection(
                        "Group channels by",
                        listOf(FilterOption(GroupMode.BLOCKS.name, "Blocks"), FilterOption(GroupMode.GENRES.name, "Genres")),
                        view.mode.name,
                        { onGroupModeChange(GroupMode.valueOf(it)) },
                    ).takeIf { groupByOffered },
                    FilterSection(
                        "Show",
                        listOf(FilterOption("all", "All channels"), FilterOption("block", "Block favourites")),
                        if (blockFavouritesOnly) "block" else "all",
                        { blockFavouritesOnly = it == "block" },
                    ),
                    FilterSection(
                        "Portal",
                        listOf(FilterOption("", ALL_PORTALS_LABEL)) + view.portals.map { FilterOption(it.id, it.name) },
                        view.portal.orEmpty(),
                        { onPortalChange(it.ifEmpty { null }) },
                    ).takeIf { showPortalFilter(view.portals) },
                ),
                onDismiss = ::closePanel,
            )
            LivePanel.MORE -> FilterPanel(
                title = if (view.mode == GroupMode.GENRES) "Genres" else "Blocks",
                sections = listOf(
                    FilterSection(null, strip.more.map { FilterOption(it.key, it.label, it.count) }, view.activeGroup, ::selectTab, list = true),
                ),
                onDismiss = ::closePanel,
                closeOnSelect = true,
            )
            null -> Unit
        }
        Column(
            Modifier
                .fillMaxSize()
                .background(palette.background)
                .safeDrawingPadding(),
        ) {
            BrowseHeader(
                title = title,
                meta = current?.let { "Now: ${it.name}" },
                filterChanged = liveFiltersChanged(LiveFilters(view.mode == GroupMode.GENRES, blockFavouritesOnly, view.portal), groupByOffered),
                onFilter = { panel = LivePanel.FILTER },
                focus = browseFocus,
                phoneActions = { HeaderIcon(Icons.Filled.Close, "Cancel", onDismiss) },
                tvActions = { TvPill("Cancel", onClick = onDismiss) },
            )
            SearchField(query = query, onQueryChange = { query = it }, palette = palette, mode = view.mode)
            BrowseTabRow(
                strip = strip,
                selected = view.activeGroup,
                onSelect = ::selectTab,
                onMore = { panel = LivePanel.MORE },
                focus = browseFocus,
                starred = FAVOURITES_TAB,
                modifier = Modifier.padding(top = if (isTv) 10.dp else 2.dp, bottom = if (isTv) 8.dp else 4.dp),
            )
            LazyVerticalGrid(
                state = gridState,
                columns = LiveColumns,
                modifier = Modifier.weight(1f).fillMaxWidth().focusGroup(),
                contentPadding = PaddingValues(start = sizes.gutter, end = sizes.gutter, top = if (view.showAll) 0.dp else 8.dp, bottom = 32.dp),
            ) {
                liveChannelItems(
                    view = view,
                    gutter = sizes.gutter,
                    emptyText = when {
                        view.searching -> "No channels match \"$query\""
                        view.activeGroup == RECENT_TAB -> RECENT_EMPTY_NOTICE
                        view.activeGroup == FAVOURITES_TAB -> FAVOURITES_EMPTY_NOTICE
                        else -> NO_MATCH_NOTICE
                    },
                    onSeeAll = ::selectTab,
                    focus = focus,
                    shelfTile = { _, c, here -> PickRow(c, here) },
                    gridTile = { c, here -> PickRow(c, here) },
                )
            }
        }
    }
}

internal const val RECENT_EMPTY_NOTICE = "Nothing yet. Channels you watch on this device show up here."
