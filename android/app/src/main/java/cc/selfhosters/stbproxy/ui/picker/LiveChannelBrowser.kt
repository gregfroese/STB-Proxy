package cc.selfhosters.stbproxy.ui.picker

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed as lazyItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import cc.selfhosters.stbproxy.ui.common.AppChip
import cc.selfhosters.stbproxy.ui.common.PageHeader
import cc.selfhosters.stbproxy.ui.common.PortalChips
import cc.selfhosters.stbproxy.ui.common.PortalFilterChips
import cc.selfhosters.stbproxy.ui.common.PortalOption
import cc.selfhosters.stbproxy.ui.common.RoundIconButton
import cc.selfhosters.stbproxy.ui.common.Shelf
import cc.selfhosters.stbproxy.ui.common.ShowTile
import cc.selfhosters.stbproxy.ui.common.designSizes
import cc.selfhosters.stbproxy.ui.common.showTileArtHeight
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.common.showPortalFilter
import cc.selfhosters.stbproxy.ui.theme.Tokens
import kotlinx.coroutines.delay
import java.time.Instant

/*
 * The pieces Live TV and Multiview's channel picker share: the filter rows (portal,
 * All / Favourites / Block faves / Recent, Blocks / Genres, the group chips) and the
 * channel area (a row per group under the All chip, else one grid of show tiles).
 * What they show comes from [liveChannelView].
 */

/** Columns of show tiles: as many as fit at this width. */
@Composable
internal fun liveGridColumns(): GridCells = GridCells.Adaptive(minSize = if (isTvDevice()) 200.dp else 160.dp)

/**
 * The filter rows over the channels. Phone: the portal filter gets a row of its own;
 * TV: it follows the other chips. [onGroupMode] is null when there are no Blocks to
 * group by. The group chips (All, then each Block or Genre with something from the
 * chosen portal) are left out for Recent, which spans every group.
 */
@Composable
internal fun LiveChannelFilters(
    view: LiveChannelView,
    filter: ChannelFilter,
    onFilter: (ChannelFilter) -> Unit,
    onGroup: (String) -> Unit,
    onGroupMode: ((GroupMode) -> Unit)?,
    onPortal: (String?) -> Unit,
    palette: PickerPalette,
    recentChip: FocusRequester = remember { FocusRequester() },
    onClearRecent: (() -> Unit)? = null,
    /** False under Live TV's All view: each group has its row there, with See all. */
    showGroups: Boolean = true,
) {
    val isTv = isTvDevice()
    if (!isTv) {
        PortalFilterChips(
            portals = view.portals,
            selected = view.portal,
            onSelect = onPortal,
            modifier = Modifier.padding(vertical = 4.dp),
            contentPadding = PaddingValues(horizontal = designSizes().gutter),
        )
    }
    FilterRow(
        filter = filter,
        onFilter = onFilter,
        options = ChannelFilter.entries,
        recentChip = recentChip,
        onClearRecent = onClearRecent,
        groupMode = view.mode.takeIf { onGroupMode != null },
        onGroupMode = onGroupMode ?: {},
        portals = if (isTv) view.portals else emptyList(),
        portal = view.portal,
        onPortal = onPortal,
    )
    if (!view.showingRecent && showGroups) {
        PhoneBlockChips(
            rail = view.rail,
            activeBlock = view.activeGroup,
            searching = view.searching,
            resultCount = view.grid.size,
            blockCounts = view.groupCounts,
            palette = palette,
            onSelect = onGroup,
            allCount = view.channels.size,
        )
    }
}

/**
 * All / Favourites / Block favourites / Recent filter chips, then (given [groupMode])
 * Blocks / Genres, then the [portals] filter (TV).
 */
@Composable
private fun FilterRow(
    filter: ChannelFilter,
    onFilter: (ChannelFilter) -> Unit,
    options: List<ChannelFilter>,
    /** On the Recent chip: Clear, and removing the last recent channel, focus it. */
    recentChip: FocusRequester,
    onClearRecent: (() -> Unit)?,
    groupMode: GroupMode?,
    onGroupMode: (GroupMode) -> Unit,
    portals: List<PortalOption>,
    portal: String?,
    onPortal: (String?) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = designSizes().gutter, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Clear vanishes once pressed: the remote's focus goes back to Recent, not the nav rail.
        options.forEach { option ->
            AppChip(
                label = option.label,
                selected = option == filter,
                onClick = { onFilter(option) },
                modifier = if (option == ChannelFilter.RECENT) Modifier.focusRequester(recentChip) else Modifier,
            )
            if (option == ChannelFilter.RECENT && onClearRecent != null) {
                AppChip(
                    label = "✕ Clear",
                    selected = false,
                    onClick = {
                        runCatching { recentChip.requestFocus() }
                        onClearRecent()
                    },
                )
            }
        }
        if (groupMode != null) {
            FilterDivider()
            GroupMode.entries.forEach { option ->
                AppChip(label = option.label, selected = option == groupMode, onClick = { onGroupMode(option) })
            }
        }
        if (showPortalFilter(portals)) {
            FilterDivider()
            PortalChips(portals = portals, selected = portal, onSelect = onPortal)
        }
    }
}

/** The thin rule between the filter row's chip groups. */
@Composable
private fun RowScope.FilterDivider() {
    Box(
        Modifier
            .align(Alignment.CenterVertically)
            .padding(horizontal = 6.dp)
            .width(1.dp)
            .height(22.dp)
            .background(Tokens.Line2),
    )
}

/**
 * The channels of a [view] in a grid: under the All chip a row per group (Favourites
 * first), each opening its group with "See all" ([onSeeAll]); otherwise one grid of
 * tiles, or [emptyText]. [focus] says which card the screen seeds TV focus on (its row
 * starts scrolled to it); [shelfTile] and [gridTile] draw a card, told whether it is that one.
 */
internal fun LazyGridScope.liveChannelItems(
    view: LiveChannelView,
    gutter: Dp,
    emptyText: String,
    onSeeAll: (String) -> Unit,
    focus: LiveFocusTarget,
    shelfTile: @Composable (shelf: LiveShelf, channel: Channel, focusHere: Boolean) -> Unit,
    gridTile: @Composable (channel: Channel, focusHere: Boolean) -> Unit,
    /** TV: the row whose See all card focus returns to (Back from its grid), with the requester. */
    seeAllReturn: Pair<String, FocusRequester>? = null,
) {
    when {
        view.showAll && view.shelves.isEmpty() -> item(key = "__empty__", span = { GridItemSpan(maxLineSpan) }) {
            EmptyNotice(NO_MATCH_NOTICE)
        }
        view.showAll -> itemsIndexed(
            view.shelves,
            key = { _, shelf -> if (shelf.recent) "__recent__" else shelf.group?.let { "shelf:$it" } ?: "__favourites__" },
            span = { _, _ -> GridItemSpan(maxLineSpan) },
        ) { i, shelf ->
            val rowState = rememberLazyListState(
                initialFirstVisibleItemIndex = if (i == focus.shelf) (focus.index - 1).coerceAtLeast(0) else 0,
            )
            val seeAllFocus = seeAllReturn?.takeIf { it.first == shelf.group }?.second
            if (seeAllFocus != null) {
                // See all sits after the channels: bring it in so focus can land on it.
                LaunchedEffect(Unit) {
                    if (rowState.layoutInfo.visibleItemsInfo.none { it.index == shelf.channels.size }) {
                        rowState.scrollToItem((shelf.channels.size - 2).coerceAtLeast(0))
                    }
                }
            }
            Shelf(
                title = shelf.title,
                modifier = Modifier.bleed(gutter).padding(top = 14.dp),
                onSeeAll = shelf.group?.let { group -> { onSeeAll(group) } },
                state = rowState,
                seeAllHeight = showTileArtHeight(),
                seeAllFocus = seeAllFocus,
            ) {
                lazyItemsIndexed(shelf.channels, key = { _, c -> rowKey(c) }) { j, c ->
                    shelfTile(shelf, c, i == focus.shelf && j == focus.index)
                }
            }
        }
        view.grid.isEmpty() -> item(key = "__empty__", span = { GridItemSpan(maxLineSpan) }) {
            EmptyNotice(emptyText)
        }
        else -> itemsIndexed(view.grid, key = { _, c -> rowKey(c) }) { j, c ->
            gridTile(c, j == focus.index)
        }
    }
}

/** The grid's spacing: rows sit close under the All chip, cards further apart in a grid. */
internal fun liveRowSpacing(view: LiveChannelView): Dp = if (view.showAll) 4.dp else 22.dp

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
 * Multiview's channel picker (spec 2.7 Pick): Live TV's browser over the whole screen,
 * so one Tile's channel can be chosen without leaving the grid. The same search, chips,
 * favourites filter, Recent and portal filter (sharing Live TV's remembered portal
 * through [portalPref] / [onPortalChange], and its Blocks / Genres choice), and the
 * same show tiles, the Tile's [current] channel outlined and focused first on TV.
 * Choosing a channel hands it to [onSelect]; Back or ✕ cancels.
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
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(ChannelFilter.ALL) }
    var activeGroup by rememberSaveable { mutableStateOf(ALL_GROUPS) }
    val now by produceState(Instant.now()) {
        while (true) {
            delay(60_000)
            value = Instant.now()
        }
    }
    val view = remember(groupMode, blocks, channels, portalPref, activeGroup, query, filter, recentKeys) {
        liveChannelView(groupMode, blocks, channels, portalPref, activeGroup, query, filter, recentKeys)
    }
    val currentKey = current?.let(::rowKey)
    val focus = liveFocusTarget(view, currentKey)
    val gridState = rememberLazyGridState()
    val cardFocus = remember { FocusRequester() }
    // TV: set once the card focus is seeded on has taken it.
    var cardFocused by remember { mutableStateOf(false) }
    fun nn(c: Channel): NowNext? = nowNext.resolvedFor(c.epgId, now)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        if (isTv) {
            // TV: start on the Tile's channel (else the first card). The grid lays its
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
                val item = 1 + if (view.showAll) focus.shelf else focus.index
                if (!tryFocus()) {
                    // The card is not laid out yet (further down): bring its row in, then focus it.
                    gridState.scrollToItem(item)
                    delay(100)
                    tryFocus()
                }
                // Focusing scrolls the card's row to the top; with it in the first row,
                // bring the title, search and chips back into view above it.
                delay(300)
                if (gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == item }?.row == 1) {
                    gridState.scrollToItem(0)
                }
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(palette.background)
                .safeDrawingPadding(),
        ) {
            LazyVerticalGrid(
                state = gridState,
                columns = liveGridColumns(),
                modifier = Modifier
                    .fillMaxSize()
                    .focusGroup(),
                contentPadding = PaddingValues(start = sizes.gutter, end = sizes.gutter, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(liveRowSpacing(view)),
                horizontalArrangement = Arrangement.spacedBy(if (isTv) 18.dp else 14.dp),
            ) {
                item(key = "__tools__", span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.bleed(sizes.gutter)) {
                        PageHeader(
                            title = title,
                            subtitle = current?.let { "Now: ${it.name}" },
                        ) { RoundIconButton(Icons.Filled.Close, "Cancel", onDismiss) }
                        SearchField(query = query, onQueryChange = { query = it }, palette = palette, mode = view.mode)
                        LiveChannelFilters(
                            view = view,
                            filter = filter,
                            onFilter = { filter = it },
                            onGroup = { if (!view.searching) activeGroup = it },
                            onGroupMode = onGroupModeChange.takeIf { blocks.isNotEmpty() },
                            onPortal = onPortalChange,
                            palette = palette,
                        )
                    }
                }
                liveChannelItems(
                    view = view,
                    gutter = sizes.gutter,
                    emptyText = when {
                        view.showingRecent && !view.searching -> RECENT_EMPTY_NOTICE
                        view.searching -> "No channels match \"$query\""
                        else -> NO_MATCH_NOTICE
                    },
                    onSeeAll = { activeGroup = it },
                    focus = focus,
                    shelfTile = { _, c, here ->
                        ShowTile(
                            channel = c,
                            nowNext = nn(c),
                            onClick = { onSelect(c) },
                            now = now,
                            current = rowKey(c) == currentKey,
                            focusRequester = if (isTv && here) cardFocus else null,
                            onFocused = { if (here) cardFocused = true },
                        )
                    },
                    gridTile = { c, here ->
                        ShowTile(
                            channel = c,
                            nowNext = nn(c),
                            onClick = { onSelect(c) },
                            width = Dp.Unspecified,
                            now = now,
                            current = rowKey(c) == currentKey,
                            modifier = Modifier.fillMaxWidth(),
                            focusRequester = if (isTv && here) cardFocus else null,
                            onFocused = { if (here) cardFocused = true },
                        )
                    },
                )
            }
        }
    }
}

internal const val RECENT_EMPTY_NOTICE = "Nothing yet. Channels you watch on this device show up here."
