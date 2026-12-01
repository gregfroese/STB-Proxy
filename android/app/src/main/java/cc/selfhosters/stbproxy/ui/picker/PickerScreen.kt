package cc.selfhosters.stbproxy.ui.picker

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import cc.selfhosters.stbproxy.ui.LocalNavRail
import cc.selfhosters.stbproxy.ui.common.BrowseRequests
import cc.selfhosters.stbproxy.ui.common.MultiviewIcon
import cc.selfhosters.stbproxy.ui.common.NoticeBanner
import cc.selfhosters.stbproxy.ui.common.AllTunersBusyBanner
import cc.selfhosters.stbproxy.ui.common.LocalTunerMarks
import cc.selfhosters.stbproxy.ui.common.TunersFreeLine
import cc.selfhosters.stbproxy.ui.common.tunersFreeText
import cc.selfhosters.stbproxy.ui.common.failedPortalsNotice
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cc.selfhosters.stbproxy.R
import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.RecentChannels
import cc.selfhosters.stbproxy.data.recentChannels
import cc.selfhosters.stbproxy.data.recentKey
import cc.selfhosters.stbproxy.ui.common.rememberRemovalFocus
import cc.selfhosters.stbproxy.ui.common.removedFromRecentText
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.episodeLine
import cc.selfhosters.stbproxy.data.epg.episodeTeaser
import cc.selfhosters.stbproxy.data.epg.resolvedFor
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.network.NO_CHANNELS_NOTICE
import cc.selfhosters.stbproxy.data.network.SECURITY_OFF_NOTICE
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.common.LiveHero
import cc.selfhosters.stbproxy.ui.common.ShowTile
import cc.selfhosters.stbproxy.data.ZapScope
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import cc.selfhosters.stbproxy.ui.common.PageHeader
import cc.selfhosters.stbproxy.ui.common.RoundIconButton
import cc.selfhosters.stbproxy.ui.common.designSizes
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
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
    /** Phone: Multiview isn't in the bottom bar, so Live TV's header opens it. */
    onOpenMultiview: (() -> Unit)? = null,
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
    // While this screen shows, keep its guide (and channel list) current.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.keepFresh() }
    }
    // A Home "See all": Favourites, or one Block.
    val request by BrowseRequests.live.collectAsState()
    LaunchedEffect(request) {
        request?.let {
            viewModel.open(it)
            BrowseRequests.live.value = null
        }
    }

    // The portal filter: everything below works on the chosen portal's channels only.
    val view = remember(state.groupMode, state.blocks, state.channels, state.portalPref, state.activeBlock, state.query, state.filter, recentKeys) {
        liveChannelView(state.groupMode, state.blocks, state.channels, state.portalPref, state.activeBlock, state.query, state.filter, recentKeys)
    }
    val mode = view.mode
    val portal = view.portal
    val channels = view.channels
    val activeBlock = view.activeGroup
    val searching = view.searching
    val showAll = view.showAll
    val gridChannels = view.grid
    val hero = remember(showAll, channels, state.nowNext, now, state.filter) {
        if (showAll) liveHeroChannel(channels, state.nowNext, now, state.filter) else null
    }
    fun nn(c: Channel): NowNext? = state.nowNext.resolvedFor(c.epgId, now)
    fun launch(channel: Channel, scope: ZapScope) {
        lastOpened = rowKey(channel)
        onChannelClick(channel, scope)
    }

    val palette = pickerPalette()
    val sizes = designSizes()
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val heroFocus = remember { FocusRequester() }
    // Phone: the hero arrives after the rows (it waits for the guide), and the grid keeps
    // its first item in place, so it would land above the top: bring it into view.
    LaunchedEffect(hero != null) {
        if (!isTv && hero != null && gridState.firstVisibleItemIndex == 1 && gridState.firstVisibleItemScrollOffset == 0) {
            gridState.scrollToItem(0)
        }
    }
    val cardFocus = remember { FocusRequester() }
    // Recent: a long press (holding OK) takes that channel out; TV focus moves to the
    // next card (or the one before), or back to the Recent chip once none are left.
    val recentChip = remember { FocusRequester() }
    val recentRemoval = rememberRemovalFocus()
    val context = LocalContext.current
    /** Takes [channel] out of Recent; TV focus moves to its neighbour in [shown] first. */
    fun removeRecent(channel: Channel, shown: List<Channel> = gridChannels) {
        if (isTv) recentRemoval.moveOff(shown.map(::recentKey), recentKey(channel), fallback = recentChip)
        container.recentChannels.remove(accounts.activeUsername, channel)
        Toast.makeText(context, removedFromRecentText(channel.name), Toast.LENGTH_SHORT).show()
    }
    var seeded by remember { mutableStateOf(false) }
    var contentFocused by remember { mutableStateOf(false) }
    val ready = !state.loading && state.error == null && state.channels.isNotEmpty()

    // Back from a group's (or Recent's) grid: to the All view's rows, on TV onto the See all
    // card of the group it came from. Back on the rows (TV): to the nav rail.
    val rail = LocalNavRail.current
    var returnGroup by remember { mutableStateOf<String?>(null) }
    val returnFocus = remember { FocusRequester() }
    // TV: a focused card that vanishes (the rows swapped for a grid, or back) would drop
    // focus onto the nav rail, which keeps it; so focus waits in the search box (scrolled
    // in first: the focused card stays composed meanwhile) while they swap.
    val searchFocus = remember { FocusRequester() }
    var searchParked by remember { mutableStateOf(false) }
    fun parkFocusThen(swap: () -> Unit) {
        if (!isTv) return swap()
        scope.launch {
            gridState.scrollToItem(if (hero != null) 1 else 0)
            for (attempt in 0 until 10) {
                if (runCatching { searchFocus.requestFocus() }.isSuccess && searchParked) break
                delay(16)
            }
            swap()
        }
    }
    fun openGroup(group: String) = parkFocusThen { viewModel.onBlockSelected(group) }
    BackHandler(enabled = !showAll && !searching) {
        val from = activeBlock.takeIf { it != ALL_GROUPS }
        parkFocusThen {
            returnGroup = from
            seeded = true
            viewModel.backToShelves()
        }
    }
    BackHandler(enabled = isTv && showAll && contentFocused && rail != null) { runCatching { rail?.requestFocus() } }
    if (isTv) {
        // A group's grid opened from its row's See all: from the search box onto its first card.
        LaunchedEffect(showAll, activeBlock) {
            if (showAll || !searchParked || searchEditing) return@LaunchedEffect
            for (attempt in 0 until 20) {
                runCatching { cardFocus.requestFocus() }
                if (!searchParked) break
                delay(50)
            }
        }
        LaunchedEffect(showAll, returnGroup) {
            val group = returnGroup ?: return@LaunchedEffect
            if (!showAll) return@LaunchedEffect
            val shelf = view.shelves.indexOfFirst { it.group == group }
            if (shelf >= 0) {
                gridState.scrollToItem((if (hero != null) 2 else 1) + shelf)
                for (attempt in 0 until 20) {
                    runCatching { returnFocus.requestFocus() }
                    if (!searchParked) break
                    delay(50)
                }
            }
            returnGroup = null
        }
    }

    // Where focus lands (TV): the card last opened, else the hero, else the first card.
    val focusTarget = liveFocusTarget(view, lastOpened)
    val reopened = focusTarget.found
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
                gridState.scrollToItem(headerItems + if (showAll) focusTarget.shelf else focusTarget.index)
                delay(100)
                focus(cardFocus)
            }
        }
    }

    // "2 of 4 tuners free", from the Tuner poll this screen runs (see TunerAware).
    val tunerText = tunersFreeText(LocalTunerMarks.current?.status)
    val subtitle = listOfNotNull(
        channels.size.takeIf { it > 0 }?.let { "$it channels" },
        channels.count { it.favourite }.takeIf { it > 0 }?.let { "$it favourites" },
        tunerText,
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
                        tunerText,
                    ).joinToString(" · "),
                ) { RoundIconButton(Icons.Filled.Refresh, "Refresh", viewModel::refresh) }
            } else if (hero == null) {
                PageHeader(title = stringResource(R.string.picker_title), subtitle = subtitle) {
                    if (onOpenMultiview != null && !isTv) RoundIconButton(MultiviewIcon, "Multiview", onOpenMultiview)
                    RoundIconButton(Icons.Filled.Refresh, "Refresh", viewModel::refresh)
                }
            }
            // Under the hero there is no title row: Refresh (and Multiview) move up beside the search.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = if (hero != null) 6.dp else 0.dp)) {
                Box(Modifier.weight(1f).onFocusChanged { searchParked = it.hasFocus }) {
                    SearchField(
                        query = state.query,
                        onQueryChange = viewModel::onQueryChange,
                        palette = palette,
                        mode = mode,
                        onEditingChange = { searchEditing = it },
                        focusRequester = searchFocus,
                    )
                }
                if (hero != null && !groupView && onOpenMultiview != null && !isTv) {
                    RoundIconButton(MultiviewIcon, "Multiview", onOpenMultiview, modifier = Modifier.padding(end = 8.dp))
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
            // Phone: the portals get a row of their own (the filter chips already fill one);
            // TV: they follow on the filter row, after a divider.
            LiveChannelFilters(
                view = view,
                filter = state.filter,
                onFilter = viewModel::onFilterChange,
                onGroup = viewModel::onBlockSelected,
                // Blocks / Genres, when the account has Blocks to group by.
                onGroupMode = (viewModel::onGroupModeChange).takeIf { state.blocks.isNotEmpty() },
                onPortal = viewModel::onPortalChange,
                palette = palette,
                recentChip = recentChip,
                // Right after the Recent chip, so a remote reaches it with one Right.
                onClearRecent = if (showingRecent && recentKeys.isNotEmpty()) {
                    { container.recentChannels.clear(accounts.activeUsername) }
                } else {
                    null
                },
                // Under All each group has its own row (with See all): no chip row for them.
                showGroups = !showAll,
            )
            // Under the hero there is no title row for it: the tuner line goes here.
            if (hero != null && !groupView) {
                TunersFreeLine(Modifier.padding(horizontal = sizes.gutter, vertical = 2.dp))
            }
            failedPortalsNotice(state.failedPortals)?.let { NoticeBanner(it, Modifier.padding(vertical = 6.dp)) }
            AllTunersBusyBanner(Modifier.padding(vertical = 6.dp))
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
            columns = liveGridColumns(),
            modifier = Modifier
                .fillMaxSize()
                .onFocusChanged { contentFocused = it.hasFocus }
                .focusGroup(),
            // The gutter is for the grid's cards: full-width rows (hero, tools, shelves) bleed into it.
            contentPadding = PaddingValues(start = sizes.gutter, end = sizes.gutter, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(liveRowSpacing(view)),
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
            liveChannelItems(
                view = view,
                gutter = sizes.gutter,
                emptyText = when {
                    showingRecent && !searching -> RECENT_EMPTY_NOTICE
                    searching -> "No channels match \"${state.query}\""
                    else -> NO_MATCH_NOTICE
                },
                onSeeAll = ::openGroup,
                focus = focusTarget,
                shelfTile = { shelf, c, here ->
                    // The Recent row: a long press takes the channel out of it.
                    val removable = if (shelf.recent) recentRemoval.item(recentKey(c)) { removeRecent(c, shelf.channels) } else null
                    ShowTile(
                        channel = c,
                        nowNext = nn(c),
                        onClick = {
                            // Favourites zap through the row; Recent and the groups through the channel's group.
                            val favourites = shelf.channels.takeIf { shelf.group == null && !shelf.recent }
                            launch(c, liveLaunchScope(mode, c, shelf.group, portal, favourites))
                        },
                        now = now,
                        modifier = removable?.modifier ?: Modifier,
                        focusRequester = if (isTv && here) cardFocus else null,
                        onLongClick = removable?.onLongClick,
                    )
                },
                gridTile = { c, here ->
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
                        focusRequester = if (isTv && here) cardFocus else null,
                        onLongClick = removable?.onLongClick,
                    )
                },
                seeAllReturn = returnGroup?.takeIf { isTv }?.let { it to returnFocus },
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
            val teaser = nowNext?.now
                ?.let { p -> "Now: " + listOfNotNull(p.title, episodeTeaser(p.isNew, p.episodeLine)).joinToString(" · ") }
                ?: "No guide data"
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
    /** Lets a screen park TV focus here while the cards below are swapped. */
    focusRequester: FocusRequester? = null,
) {
    val shape = RoundedCornerShape(50)
    val isTv = isTvDevice()
    TvEditable(
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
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
