package cc.selfhosters.stbproxy.ui.picker

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import android.widget.Toast
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cc.selfhosters.stbproxy.R
import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.RecentChannels
import cc.selfhosters.stbproxy.data.recentChannels
import cc.selfhosters.stbproxy.data.recentKey
import cc.selfhosters.stbproxy.ui.common.rememberRemovalFocus
import cc.selfhosters.stbproxy.ui.common.removedFromRecentText
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.network.NO_CHANNELS_NOTICE
import cc.selfhosters.stbproxy.data.network.SECURITY_OFF_NOTICE
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.common.AppChip
import cc.selfhosters.stbproxy.ui.common.LiveHero
import cc.selfhosters.stbproxy.ui.common.Shelf
import cc.selfhosters.stbproxy.ui.common.ShowTile
import cc.selfhosters.stbproxy.data.ZapScope
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed as lazyItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.layout.layout
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import cc.selfhosters.stbproxy.ui.common.PageHeader
import cc.selfhosters.stbproxy.ui.common.PortalChips
import cc.selfhosters.stbproxy.ui.common.PortalFilterChips
import cc.selfhosters.stbproxy.ui.common.PortalOption
import cc.selfhosters.stbproxy.ui.common.effectivePortal
import cc.selfhosters.stbproxy.ui.common.showPortalFilter
import cc.selfhosters.stbproxy.ui.theme.Tokens
import cc.selfhosters.stbproxy.ui.common.RoundIconButton
import cc.selfhosters.stbproxy.ui.common.designSizes
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.ui.unit.Dp
import cc.selfhosters.stbproxy.ui.common.ScreenGutter
import cc.selfhosters.stbproxy.ui.common.ScreenHeader
import cc.selfhosters.stbproxy.ui.common.TvEditable
import cc.selfhosters.stbproxy.ui.common.focusRing
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import coil.compose.AsyncImage

/** Focus ring colour for D-pad navigation (spec 2.10). */
internal val PickerFocusRing = Color(0xFFFFFFFF)

/** Colours the picker draws with, lifted from the app's Material theme. */
internal data class PickerPalette(
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val accent: Color,
    val onSurface: Color,
    val muted: Color,
    val focus: Color,
)

/**
 * Live TV (spec 2.5, laid out like On Demand: `.scratch/live-tv-polish` variant C). The
 * "All" chip shows a hero for something on now (a favourite when one is) and a row per
 * Block or Genre, Favourites first; a Block or Genre chip shows that group's grid. Every
 * channel is a [ShowTile]. Search spans every group and suspends the chips; Recent lists
 * the channels last watched here. With two or more portals a portal filter keeps the
 * screen (rows, chips, search, Recent) to one portal's channels, and the player opened
 * from it zaps through that portal's only. [onChannelClick] carries the zap scope: the
 * Favourites row walks the favourites, anything else the channel's group.
 */
@Composable
fun PickerScreen(
    onChannelClick: (Channel, ZapScope) -> Unit,
    onOpenGuide: (() -> Unit)? = null,
    viewModel: PickerViewModel = viewModel(
        factory = PickerViewModel.factory(
            LocalAppContainer.current.apiClient,
            LocalAppContainer.current.epgRepository,
            LocalAppContainer.current.sessionController,
            LocalAppContainer.current.viewerPreferences,
        ),
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isTv = isTvDevice()
    val container = LocalAppContainer.current
    val accounts by container.accountStore.state.collectAsStateWithLifecycle()
    val recentByAccount by container.recentChannels.byAccount.collectAsStateWithLifecycle()
    val recentKeys = recentByAccount[RecentChannels.accountKey(accounts.activeUsername)].orEmpty()
    val showingRecent = state.filter == ChannelFilter.RECENT
    // The channel last opened, so coming Back from the player lands on it again.
    var lastOpened by rememberSaveable { mutableStateOf<String?>(null) }
    var searchEditing by remember { mutableStateOf(false) }
    // Re-evaluate "now" every minute so the tiles and the hero move on.
    val now by produceState(Instant.now()) {
        while (true) {
            delay(60_000)
            value = Instant.now()
        }
    }

    val mode = effectiveGroupMode(state.groupMode, state.blocks)
    // The portal filter: everything below works on the chosen portal's channels only.
    val portals = remember(state.channels) { lineupPortals(state.channels) }
    val portal = effectivePortal(state.portalPref, portals)
    val channels = remember(state.channels, portal) { channelsOfPortal(state.channels, portal) }
    val rail = remember(state.blocks, state.channels, mode, portal) {
        portalGroupRail(mode, state.blocks, state.channels, portal)
    }
    val activeBlock = activeGroupIn(rail, state.activeBlock)
    val searching = state.query.isNotBlank()
    val showAll = activeBlock == ALL_GROUPS && !searching && !showingRecent
    val gridChannels = remember(channels, activeBlock, state.query, searching, state.filter, mode, recentKeys, showAll) {
        when {
            // Newest first, whatever group is selected; search narrows them.
            showingRecent -> recentChannels(recentKeys, channels).let { if (searching) searchChannels(it, state.query) else it }
            searching -> sortChannels(applyChannelFilter(searchChannels(channels, state.query), state.filter))
            showAll -> emptyList()
            else -> sortChannels(applyChannelFilter(channelsInGroup(mode, channels, activeBlock), state.filter))
        }
    }
    val shelves = remember(showAll, mode, rail, channels, state.filter) {
        if (showAll) liveShelves(mode, rail, channels, state.filter) else emptyList()
    }
    val hero = remember(showAll, channels, state.nowNext, now, state.filter) {
        if (showAll) liveHeroChannel(channels, state.nowNext, now, state.filter) else null
    }
    val blockCounts = remember(channels, rail, state.query, searching, mode) {
        if (searching) groupMatchCounts(mode, channels, rail.map { it.name }, state.query)
        else emptyMap()
    }
    fun nn(c: Channel): NowNext? = c.epgId?.let { state.nowNext[it] }
    fun launch(channel: Channel, scope: ZapScope) {
        lastOpened = rowKey(channel)
        onChannelClick(channel, scope)
    }

    val palette = pickerPalette()
    val sizes = designSizes()
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val heroFocus = remember { FocusRequester() }
    val cardFocus = remember { FocusRequester() }
    // Recent: a long press (holding OK) takes that channel out; TV focus moves to the
    // next card (or the one before), or back to the Recent chip once none are left.
    val recentChip = remember { FocusRequester() }
    val recentRemoval = rememberRemovalFocus()
    val context = LocalContext.current
    fun removeRecent(channel: Channel) {
        if (isTv) recentRemoval.moveOff(gridChannels.map(::recentKey), recentKey(channel), fallback = recentChip)
        container.recentChannels.remove(accounts.activeUsername, channel)
        Toast.makeText(context, removedFromRecentText(channel.name), Toast.LENGTH_SHORT).show()
    }
    var seeded by remember { mutableStateOf(false) }
    var contentFocused by remember { mutableStateOf(false) }
    val ready = !state.loading && state.error == null && state.channels.isNotEmpty()

    // Where focus lands (TV): the card last opened, else the hero, else the first card.
    val shelfTarget = shelves.withIndex().firstNotNullOfOrNull { (i, shelf) ->
        shelf.channels.indexOfFirst { rowKey(it) == lastOpened }.takeIf { it >= 0 }?.let { i to it }
    }
    val gridTarget = gridChannels.indexOfFirst { rowKey(it) == lastOpened }
    val reopened = if (showAll) shelfTarget != null else gridTarget >= 0
    val (targetShelf, targetInShelf) = shelfTarget ?: (0 to 0)
    val targetCard = gridTarget.coerceAtLeast(0)
    val headerItems = if (hero != null) 2 else 1
    if (isTv) {
        // Wait for the guide too: the hero it picks would push the first row out of view.
        LaunchedEffect(ready, state.epgLoaded) {
            if (!ready || !state.epgLoaded || seeded || searchEditing) return@LaunchedEffect
            seeded = true
            // The lazy grid lays its rows out a frame or two later: try until focus is in.
            suspend fun focus(target: FocusRequester): Boolean {
                repeat(20) {
                    runCatching { target.requestFocus() }
                    if (contentFocused) return true
                    delay(50)
                }
                return false
            }
            if (hero != null && !reopened) {
                focus(heroFocus)
                // Focusing scrolls the button into view; put the whole hero back on screen.
                delay(300)
                gridState.scrollToItem(0)
                return@LaunchedEffect
            }
            if (!focus(cardFocus)) {
                // The card is not laid out yet (scrolled away): bring its row in, then focus it.
                gridState.scrollToItem(headerItems + if (showAll) targetShelf else targetCard)
                delay(100)
                focus(cardFocus)
            }
        }
    }

    val subtitle = listOfNotNull(
        channels.size.takeIf { it > 0 }?.let { "$it channels" },
        channels.count { it.favourite }.takeIf { it > 0 }?.let { "$it favourites" },
        state.accountLabel,
    ).joinToString(" · ")
    val groupView = !showAll && !searching && !showingRecent
    val tools: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth()) {
            if (groupView) {
                val inGroup = channelsInGroup(mode, channels, activeBlock)
                PageHeader(
                    title = activeBlock,
                    subtitle = listOfNotNull(
                        "${inGroup.size} channels",
                        inGroup.count { it.favourite }.takeIf { it > 0 }?.let { "$it favourites" },
                    ).joinToString(" · "),
                ) { RoundIconButton(Icons.Filled.Refresh, "Refresh", viewModel::refresh) }
            } else if (hero == null) {
                PageHeader(title = stringResource(R.string.picker_title), subtitle = subtitle) {
                    RoundIconButton(Icons.Filled.Refresh, "Refresh", viewModel::refresh)
                }
            }
            // Under the hero there is no title row: Refresh moves up beside the search.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    SearchField(
                        query = state.query,
                        onQueryChange = viewModel::onQueryChange,
                        palette = palette,
                        mode = mode,
                        onEditingChange = { searchEditing = it },
                    )
                }
                if (hero != null && !groupView) {
                    RoundIconButton(
                        Icons.Filled.Refresh,
                        "Refresh",
                        viewModel::refresh,
                        modifier = Modifier.padding(end = sizes.gutter),
                    )
                }
            }
            // Phone: the portals get a row of their own (the filter chips already fill one).
            if (!isTv) {
                PortalFilterChips(
                    portals = portals,
                    selected = portal,
                    onSelect = viewModel::onPortalChange,
                    modifier = Modifier.padding(vertical = 4.dp),
                    contentPadding = PaddingValues(horizontal = sizes.gutter),
                )
            }
            FilterRow(
                filter = state.filter,
                onFilter = viewModel::onFilterChange,
                palette = palette,
                options = ChannelFilter.entries,
                recentChip = recentChip,
                // Right after the Recent chip, so a remote reaches it with one Right.
                onClearRecent = if (showingRecent && recentKeys.isNotEmpty()) {
                    { container.recentChannels.clear(accounts.activeUsername) }
                } else {
                    null
                },
                // Blocks / Genres, when the account has Blocks to group by.
                groupMode = mode.takeIf { state.blocks.isNotEmpty() },
                onGroupMode = viewModel::onGroupModeChange,
                // TV: the portals follow on the same row, after a divider.
                portals = if (isTv) portals else emptyList(),
                portal = portal,
                onPortal = viewModel::onPortalChange,
            )
            // Recent spans every group, so the group chips would only mislead.
            if (!showingRecent) {
                PhoneBlockChips(
                    rail = rail,
                    activeBlock = activeBlock,
                    searching = searching,
                    resultCount = gridChannels.size,
                    blockCounts = blockCounts,
                    palette = palette,
                    onSelect = viewModel::onBlockSelected,
                    allCount = channels.size,
                )
            }
            if (showingRecent && gridChannels.isNotEmpty()) {
                BasicLabel(
                    if (gridChannels.size == 1) "Last channel watched" else "Last ${gridChannels.size} channels watched",
                    palette.muted,
                    12.sp,
                    modifier = Modifier.padding(horizontal = sizes.gutter, vertical = 6.dp),
                )
            }
            if (state.credentialsUnverified) {
                BasicLabel(
                    text = SECURITY_OFF_NOTICE,
                    color = palette.muted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding(),
    ) {
        if (!ready) {
            Column(Modifier.fillMaxSize()) {
                tools()
                Box(Modifier.weight(1f)) {
                    when {
                        state.loading -> Centered { CircularProgressIndicator() }
                        state.error != null -> Centered {
                            BasicLabel(state.error.orEmpty(), MaterialTheme.colorScheme.error, 14.sp)
                            Button(onClick = viewModel::refresh) { M3Text("Retry") }
                        }
                        else -> Centered { BasicLabel(NO_CHANNELS_NOTICE, palette.muted, 14.sp) }
                    }
                }
            }
            return@Box
        }
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = if (isTv) 200.dp else 160.dp),
            modifier = Modifier
                .fillMaxSize()
                .onFocusChanged { contentFocused = it.hasFocus }
                .focusGroup(),
            // The gutter is for the grid's cards: full-width rows (hero, tools, shelves) bleed into it.
            contentPadding = PaddingValues(start = sizes.gutter, end = sizes.gutter, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(if (showAll) 4.dp else 22.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 18.dp else 14.dp),
        ) {
            if (hero != null) {
                item(key = "__hero__", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.bleed(sizes.gutter)) {
                    LiveHero(
                        channel = hero,
                        nowNext = nn(hero),
                        now = now,
                        focus = heroFocus,
                        onWatch = { launch(hero, liveLaunchScope(mode, hero, null, portal)) },
                        onGuide = onOpenGuide,
                        // Keep the whole hero in view while its buttons have focus.
                        onFocused = {
                            scope.launch {
                                // After the focus scroll that brings the button into view.
                                delay(250)
                                gridState.animateScrollToItem(0)
                            }
                        },
                        height = if (isTv) 300.dp else 380.dp,
                    )
                    }
                }
            }
            item(key = "__tools__", span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.bleed(sizes.gutter)) { tools() } }
            when {
                showAll && shelves.isEmpty() -> item(key = "__empty__", span = { GridItemSpan(maxLineSpan) }) {
                    EmptyNotice(NO_MATCH_NOTICE, palette)
                }
                showAll -> itemsIndexed(shelves, key = { _, shelf -> "shelf:${shelf.group ?: FAVOURITES_SHELF}" }, span = { _, _ -> GridItemSpan(maxLineSpan) }) { i, shelf ->
                    val rowState = rememberLazyListState(
                        initialFirstVisibleItemIndex = if (i == targetShelf) (targetInShelf - 1).coerceAtLeast(0) else 0,
                    )
                    Shelf(
                        title = "${shelf.title}  ·  ${shelf.channels.size}",
                        modifier = Modifier.bleed(sizes.gutter).padding(top = 14.dp),
                        onSeeAll = shelf.group?.let { group -> { viewModel.onBlockSelected(group) } },
                        state = rowState,
                    ) {
                        lazyItemsIndexed(shelf.channels, key = { _, c -> rowKey(c) }) { j, c ->
                            ShowTile(
                                channel = c,
                                nowNext = nn(c),
                                onClick = {
                                    launch(c, liveLaunchScope(mode, c, shelf.group, portal, shelf.channels.takeIf { shelf.group == null }))
                                },
                                now = now,
                                focusRequester = if (isTv && i == targetShelf && j == targetInShelf) cardFocus else null,
                            )
                        }
                    }
                }
                gridChannels.isEmpty() -> item(key = "__empty__", span = { GridItemSpan(maxLineSpan) }) {
                    EmptyNotice(
                        when {
                            showingRecent && !searching -> RECENT_EMPTY_NOTICE
                            searching -> "No channels match \"${state.query}\""
                            else -> NO_MATCH_NOTICE
                        },
                        palette,
                    )
                }
                else -> itemsIndexed(gridChannels, key = { _, c -> rowKey(c) }) { j, c ->
                    // Recent only: a long press takes the channel out of it.
                    val removable = if (showingRecent) recentRemoval.item(recentKey(c)) { removeRecent(c) } else null
                    ShowTile(
                        channel = c,
                        nowNext = nn(c),
                        onClick = { launch(c, liveLaunchScope(mode, c, activeBlock, portal)) },
                        width = Dp.Unspecified,
                        now = now,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(removable?.modifier ?: Modifier),
                        focusRequester = if (isTv && j == targetCard) cardFocus else null,
                        onLongClick = removable?.onLongClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyNotice(text: String, palette: PickerPalette) {
    Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
        BasicLabel(text, palette.muted, 14.sp)
    }
}

private const val NO_MATCH_NOTICE = "No channels"

/** Lets a full-width grid row run under the grid's side padding ([gutter] each side). */
private fun Modifier.bleed(gutter: Dp): Modifier = layout { measurable, constraints ->
    val extra = gutter.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(
            minWidth = constraints.minWidth + extra * 2,
            maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + extra * 2 else constraints.maxWidth,
        ),
    )
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}


@Composable
internal fun PickerList(
    channels: List<Channel>,
    nowNext: Map<String, NowNext>,
    activeBlock: String?,
    mode: GroupMode,
    searching: Boolean,
    isTv: Boolean,
    query: String,
    palette: PickerPalette,
    onChannelClick: (Channel) -> Unit,
    modifier: Modifier = Modifier,
    focusKey: String? = null,
    autoFocus: Boolean = true,
    emptyMessage: String? = null,
) {
    if (channels.isEmpty()) {
        val message = emptyMessage ?: if (searching) "No channels match \"$query\"" else "No channels"
        Centered(modifier) { BasicLabel(message, palette.muted, 14.sp) }
        return
    }
    // Compose for TV does not auto-focus; seed focus on the row last opened, else the
    // first (spec 2.10) — but never while the search box is being typed into.
    val targetIndex = channels.indexOfFirst { rowKey(it) == focusKey }.coerceAtLeast(0)
    val targetFocus = remember { FocusRequester() }
    if (isTv) {
        LaunchedEffect(Unit) { if (autoFocus) runCatching { targetFocus.requestFocus() } }
    }
    val sizes = designSizes()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = if (isTv) 200.dp else 160.dp),
        modifier = modifier.focusGroup(),
        contentPadding = PaddingValues(horizontal = sizes.gutter, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 18.dp else 14.dp),
    ) {
        itemsIndexed(channels, key = { _, channel -> rowKey(channel) }) { index, channel ->
            ShowTile(
                channel = channel,
                nowNext = channel.epgId?.let { nowNext[it] },
                onClick = { onChannelClick(channel) },
                width = Dp.Unspecified,
                modifier = Modifier.fillMaxWidth(),
                focusRequester = if (isTv && index == targetIndex) targetFocus else null,
            )
        }
    }
}

/**
 * One channel as a single row — logo, name (full width, so long names show),
 * number, a now/next teaser and its Block tags — rather than a grid box.
 */
@Composable
internal fun ChannelRow(
    channel: Channel,
    nowNext: NowNext?,
    activeBlock: String?,
    mode: GroupMode,
    searching: Boolean,
    palette: PickerPalette,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val extra = extraGroupCount(mode, channel, activeBlock, searching)
    val shape = RoundedCornerShape(12.dp)

    Row(
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surface)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) palette.focus else palette.surfaceVariant,
                shape = shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelLogo(channel = channel, palette = palette)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicLabel(
                    channel.name,
                    palette.onSurface,
                    15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false),
                )
                channel.number?.let {
                    Spacer(modifier = Modifier.width(8.dp))
                    BasicLabel("CH $it", palette.muted, 12.sp, maxLines = 1)
                }
            }
            val tags = if (mode == GroupMode.GENRES) {
                genreName(channel).takeIf { it != OTHER_BLOCK }.orEmpty()
            } else {
                channel.blocks.joinToString(" · ")
            }
            val teaser = nowNext?.now?.title?.let { "Now: $it" } ?: "No guide data"
            BasicLabel(
                listOfNotNull(teaser, tags.ifBlank { null }).joinToString("   •   "),
                palette.muted,
                11.sp,
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (extra > 0) {
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(palette.accent)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                BasicLabel("+$extra", palette.background, 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun BlockTag(text: String, color: Color, palette: PickerPalette) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(palette.surfaceVariant)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        BasicLabel(text, color, 10.sp)
    }
}

@Composable
private fun ChannelLogo(channel: Channel, palette: PickerPalette) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(shape)
            .background(palette.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        BasicLabel(initials(channel.name), palette.muted, 13.sp, fontWeight = FontWeight.Bold)
        if (!channel.logo.isNullOrBlank()) {
            AsyncImage(
                model = channel.logo,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * The search box. On TV it is reached with the D-pad like any button and OK opens
 * the keyboard (see [TvEditable]); the keyboard's Search key drops you on the results.
 */
@Composable
internal fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    palette: PickerPalette,
    mode: GroupMode = GroupMode.BLOCKS,
    placeholder: String? = null,
    onEditingChange: (Boolean) -> Unit = {},
) {
    val shape = RoundedCornerShape(50)
    val isTv = isTvDevice()
    TvEditable(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = designSizes().gutter, vertical = 6.dp),
        shape = shape,
        onEditingChange = onEditingChange,
    ) { hooks ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(palette.surfaceVariant)
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Search,
                contentDescription = null,
                tint = palette.muted,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    BasicLabel(
                        placeholder ?: if (mode == GroupMode.GENRES) "Search all Genres…" else "Search all Blocks…",
                        palette.muted,
                        14.sp,
                        maxLines = 1,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(color = palette.onSurface, fontSize = 14.sp, fontFamily = cc.selfhosters.stbproxy.ui.theme.Inter),
                    cursorBrush = SolidColor(palette.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { hooks.onImeAction() }),
                    modifier = hooks.modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "Clear search",
                    tint = palette.muted,
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .size(20.dp)
                        .clip(RoundedCornerShape(50))
                        // On TV the keyboard clears; a focus stop here would split the box.
                        .focusProperties { canFocus = !isTv }
                        .clickable { onQueryChange("") },
                )
            }
        }
    }
}

/**
 * All / Favourites / Block favourites (/ Recent) filter chips, then (given [groupMode])
 * Blocks / Genres, then (TV) the [portals] filter.
 */
@Composable
private fun FilterRow(
    filter: ChannelFilter,
    onFilter: (ChannelFilter) -> Unit,
    palette: PickerPalette,
    options: List<ChannelFilter> = ChannelFilter.entries - ChannelFilter.RECENT,
    /** On the Recent chip: Clear, and removing the last recent channel, focus it. */
    recentChip: FocusRequester = remember { FocusRequester() },
    onClearRecent: (() -> Unit)? = null,
    groupMode: GroupMode? = null,
    onGroupMode: (GroupMode) -> Unit = {},
    portals: List<PortalOption> = emptyList(),
    portal: String? = null,
    onPortal: (String?) -> Unit = {},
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

@Composable
private fun Centered(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun BasicLabel(
    text: String,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(color = color, fontSize = fontSize, fontWeight = fontWeight, fontFamily = cc.selfhosters.stbproxy.ui.theme.Inter),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun pickerPalette(): PickerPalette {
    val scheme = MaterialTheme.colorScheme
    return PickerPalette(
        background = scheme.background,
        surface = scheme.surface,
        surfaceVariant = scheme.surfaceVariant,
        accent = scheme.primary,
        onSurface = scheme.onSurface,
        muted = scheme.onSurfaceVariant,
        focus = PickerFocusRing,
    )
}

/** Stable identity of a channel row (list key and focus-restore key). */
internal fun rowKey(channel: Channel): String = "${channel.portal}/${channel.channelId}"

private fun initials(name: String): String =
    name.split(' ')
        .filter { it.isNotBlank() }
        .map { it.first().uppercaseChar() }
        .joinToString("")
        .take(2)

/**
 * The 2.5 picker re-presented as an overlay, so Multiview can choose one Tile's
 * channel without leaving the grid (spec 2.7 Pick). Reuses the picker's Block
 * rail (TV vertical rail / phone chip strip) and "Other" grouping, its search
 * and its tiles; selecting a channel hands it back and closes.
 */
@Composable
fun ChannelPickerOverlay(
    title: String,
    blocks: List<String>,
    channels: List<Channel>,
    groupMode: GroupMode,
    onSelect: (Channel) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = pickerPalette()
    val isTv = isTvDevice()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ChannelFilter.ALL) }
    val mode = effectiveGroupMode(groupMode, blocks)
    val rail = remember(blocks, channels, mode) { groupRail(mode, blocks, channels) }
    var activeBlock by remember(rail) { mutableStateOf(rail.firstOrNull()?.name) }
    val searching = query.isNotBlank()
    val visible = remember(channels, activeBlock, query, searching, filter, mode) {
        val base = if (searching) searchChannels(channels, query)
        else activeBlock?.let { channelsInGroup(mode, channels, it) }.orEmpty()
        sortChannels(applyChannelFilter(base, filter))
    }
    val blockCounts = remember(channels, rail, query, searching, mode) {
        if (searching) groupMatchCounts(mode, channels, rail.map { it.name }, query) else emptyMap()
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(palette.background)
                .border(1.dp, palette.surfaceVariant, RoundedCornerShape(16.dp)),
        ) {
            M3Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            )
            SearchField(
                query = query,
                onQueryChange = { query = it },
                palette = palette,
                mode = mode,
            )
            FilterRow(filter = filter, onFilter = { filter = it }, palette = palette)
            Box(modifier = Modifier.fillMaxWidth().height(420.dp)) {
                if (isTv) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        TvBlockRail(
                            rail = rail,
                            activeBlock = activeBlock,
                            searching = searching,
                            resultCount = visible.size,
                            blockCounts = blockCounts,
                            palette = palette,
                            onSelect = { activeBlock = it },
                        )
                        PickerList(
                            channels = visible,
                            nowNext = emptyMap(),
                            activeBlock = activeBlock,
                            mode = mode,
                            searching = searching,
                            isTv = true,
                            query = query,
                            palette = palette,
                            onChannelClick = onSelect,
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        PhoneBlockChips(
                            rail = rail,
                            activeBlock = activeBlock,
                            searching = searching,
                            resultCount = visible.size,
                            blockCounts = blockCounts,
                            palette = palette,
                            onSelect = { activeBlock = it },
                        )
                        PickerList(
                            channels = visible,
                            nowNext = emptyMap(),
                            activeBlock = activeBlock,
                            mode = mode,
                            searching = searching,
                            isTv = false,
                            query = query,
                            palette = palette,
                            onChannelClick = onSelect,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { M3Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

private const val RECENT_EMPTY_NOTICE = "Nothing yet. Channels you watch on this device show up here."
