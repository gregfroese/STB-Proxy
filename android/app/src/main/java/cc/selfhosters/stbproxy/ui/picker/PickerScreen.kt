package cc.selfhosters.stbproxy.ui.picker

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import cc.selfhosters.stbproxy.data.ZapScope
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.episodeLine
import cc.selfhosters.stbproxy.data.epg.episodeTeaser
import cc.selfhosters.stbproxy.data.epg.resolvedFor
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.network.NO_CHANNELS_NOTICE
import cc.selfhosters.stbproxy.data.network.SECURITY_OFF_NOTICE
import cc.selfhosters.stbproxy.data.recentKey
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.LocalNavRail
import cc.selfhosters.stbproxy.ui.common.ALL_PORTALS_LABEL
import cc.selfhosters.stbproxy.ui.common.AllTunersBusyBanner
import cc.selfhosters.stbproxy.ui.common.BrowseHeader
import cc.selfhosters.stbproxy.ui.common.BrowseMetaLine
import cc.selfhosters.stbproxy.ui.common.BrowseRefresh
import cc.selfhosters.stbproxy.ui.common.BrowseRequests
import cc.selfhosters.stbproxy.ui.common.BrowseTabRow
import cc.selfhosters.stbproxy.ui.common.FilterOption
import cc.selfhosters.stbproxy.ui.common.FilterPanel
import cc.selfhosters.stbproxy.ui.common.FilterSection
import cc.selfhosters.stbproxy.ui.common.HeaderIcon
import cc.selfhosters.stbproxy.ui.common.LiveFilters
import cc.selfhosters.stbproxy.ui.common.LiveHero
import cc.selfhosters.stbproxy.ui.common.LocalTunerMarks
import cc.selfhosters.stbproxy.ui.common.MetaTextButton
import cc.selfhosters.stbproxy.ui.common.MultiviewIcon
import cc.selfhosters.stbproxy.ui.common.NoticeBanner
import cc.selfhosters.stbproxy.ui.common.LogoCard
import cc.selfhosters.stbproxy.ui.common.TvEditable
import cc.selfhosters.stbproxy.ui.common.TvPill
import cc.selfhosters.stbproxy.ui.common.countLabel
import cc.selfhosters.stbproxy.ui.common.designSizes
import cc.selfhosters.stbproxy.ui.common.failedPortalsNotice
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.common.liveFiltersChanged
import cc.selfhosters.stbproxy.ui.common.rememberBrowseFocus
import cc.selfhosters.stbproxy.ui.common.rememberRemovalFocus
import cc.selfhosters.stbproxy.ui.common.removedFromRecentText
import cc.selfhosters.stbproxy.ui.common.showPortalFilter
import cc.selfhosters.stbproxy.ui.common.tabStrip
import cc.selfhosters.stbproxy.ui.common.tunersFreeText
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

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

/** Which sheet / panel Live TV has open. */
internal enum class LivePanel { FILTER, MORE }

/**
 * Live TV (`.scratch/ui-filters-prototype`, variant A): the title with the Filter, one row
 * of tabs — All, ★ Favourites, Recent, then each Block or Genre (past eight, behind More) —
 * and the channels. All shows a hero for something on now (a favourite when one is) and a
 * row per group, Recent and Favourites first; any other tab that one grid (a row's See all
 * selects its tab). Every channel is a [LogoCard] (`.scratch/live-tv-cards`, variant B). The Filter groups by Blocks or Genres,
 * keeps to Block favourites, and (with two or more portals) to one portal's channels, which
 * the player opened from here zaps through too. Search is its own screen. [onChannelClick]
 * carries the zap scope: Favourites walk the favourites, anything else the channel's group.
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
    // The channel last opened, so coming Back from the player lands on it again.
    var lastOpened by rememberSaveable { mutableStateOf<String?>(null) }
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

    val view = remember(state.groupMode, state.blocks, state.channels, state.portalPref, state.activeBlock, state.blockFavouritesOnly, recentKeys) {
        liveTabView(state.groupMode, state.blocks, state.channels, state.portalPref, state.activeBlock, state.blockFavouritesOnly, recentKeys)
    }
    val mode = view.mode
    val portal = view.portal
    val channels = view.channels
    val activeTab = view.activeGroup
    val showAll = view.showAll
    val showingRecent = view.showingRecent
    val gridChannels = view.grid
    val heroFilter = if (state.blockFavouritesOnly) ChannelFilter.BLOCK_FAVOURITES else ChannelFilter.ALL
    val hero = remember(showAll, channels, state.nowNext, now, heroFilter) {
        if (showAll) liveHeroChannel(channels, state.nowNext, now, heroFilter) else null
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
    val browseFocus = rememberBrowseFocus()
    // Phone: the hero arrives after the rows (it waits for the guide), and the grid keeps
    // its first item in place, so it would land above the top: bring it into view.
    LaunchedEffect(hero != null) {
        if (!isTv && hero != null && gridState.firstVisibleItemIndex == 1 && gridState.firstVisibleItemScrollOffset == 0) {
            gridState.scrollToItem(0)
        }
    }
    val cardFocus = remember { FocusRequester() }
    // Recent: a long press (holding OK) takes that channel out; TV focus moves to the
    // next card (or the one before), or back to the tabs once none are left.
    val recentRemoval = rememberRemovalFocus()
    val context = LocalContext.current
    /** Takes [channel] out of Recent; TV focus moves to its neighbour in [shown] first. */
    fun removeRecent(channel: Channel, shown: List<Channel> = gridChannels) {
        if (isTv) recentRemoval.moveOff(shown.map(::recentKey), recentKey(channel), fallback = browseFocus.tabs)
        container.recentChannels.remove(accounts.activeUsername, channel)
        Toast.makeText(context, removedFromRecentText(channel.name), Toast.LENGTH_SHORT).show()
    }
    fun clearRecent() {
        if (isTv) scope.launch { browseFocus.focusTabs() }
        container.recentChannels.clear(accounts.activeUsername)
    }
    var seeded by remember { mutableStateOf(false) }
    var contentFocused by remember { mutableStateOf(false) }
    val ready = !state.loading && state.error == null && state.channels.isNotEmpty()

    // A Home "See all": Favourites, or one Block (on TV, focus then goes to its first card).
    val request by BrowseRequests.live.collectAsState()
    var focusCardNext by remember { mutableStateOf(false) }
    LaunchedEffect(request) {
        request?.let {
            viewModel.open(it)
            focusCardNext = true
            seeded = true
            BrowseRequests.live.value = null
        }
    }

    // TV: the content swaps (rows for a grid, or back) while focus waits on the tabs: a
    // focused card that vanished would drop focus onto the nav rail, which keeps it.
    val rail = LocalNavRail.current
    var returnGroup by remember { mutableStateOf<String?>(null) }
    val returnFocus = remember { FocusRequester() }
    fun parkFocusThen(swap: () -> Unit) {
        if (!isTv) return swap()
        scope.launch {
            browseFocus.focusTabs()
            swap()
        }
    }
    // A row's See all: its tab, focus on the first card.
    fun openGroup(group: String) = parkFocusThen {
        focusCardNext = true
        viewModel.onTabSelected(group)
    }
    // Back from another tab: to All's rows; from a group's grid, on TV onto the See all
    // card of the row it came from (from the tabs, onto All).
    BackHandler(enabled = !showAll) {
        val from = activeTab.takeIf { contentFocused && it != FAVOURITES_TAB && it != RECENT_TAB }
        parkFocusThen {
            returnGroup = from
            seeded = true
            viewModel.backToShelves()
            if (isTv && from == null) scope.launch {
                delay(50)
                browseFocus.focusTabs()
            }
        }
    }
    // TV Back on All (its rows or the tabs): to the nav rail.
    BackHandler(enabled = isTv && showAll && (contentFocused || browseFocus.tabsFocused) && rail != null) {
        runCatching { rail?.requestFocus() }
    }
    if (isTv) {
        // A grid opened from a row's See all (or Home): from the tabs onto its first card.
        LaunchedEffect(showAll, activeTab, focusCardNext, gridChannels.isNotEmpty()) {
            if (showAll || !focusCardNext || gridChannels.isEmpty()) return@LaunchedEffect
            focusCardNext = false
            gridState.scrollToItem(0)
            for (attempt in 0 until 20) {
                runCatching { cardFocus.requestFocus() }
                if (contentFocused) break
                delay(50)
            }
        }
        LaunchedEffect(showAll, returnGroup) {
            val group = returnGroup ?: return@LaunchedEffect
            if (!showAll) return@LaunchedEffect
            val shelf = view.shelves.indexOfFirst { it.group == group }
            if (shelf >= 0) {
                gridState.scrollToItem((if (hero != null) 1 else 0) + shelf)
                for (attempt in 0 until 20) {
                    runCatching { returnFocus.requestFocus() }
                    if (contentFocused) break
                    delay(50)
                }
            }
            returnGroup = null
        }
    }

    // Where focus lands (TV): the card last opened, else the hero, else the first card.
    val focusTarget = liveFocusTarget(view, lastOpened)
    val reopened = focusTarget.found
    val headerItems = if (hero != null) 1 else 0
    if (isTv) {
        // Wait for the guide too: the hero it picks would push the first row out of view.
        LaunchedEffect(ready, state.epgLoaded) {
            if (!ready || !state.epgLoaded || seeded) return@LaunchedEffect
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

    // The Filter, and More (the groups past the eighth). TV: focus returns to what opened it.
    var panel by remember { mutableStateOf<LivePanel?>(null) }
    fun closePanel() {
        val was = panel
        panel = null
        if (isTv) scope.launch { if (was == LivePanel.FILTER) browseFocus.focusFilter() else browseFocus.focusTabs() }
    }
    val groupByOffered = state.blocks.isNotEmpty()
    val strip = tabStrip(liveFixedTabs(), liveGroupTabs(view), activeTab)
    when (panel) {
        LivePanel.FILTER -> FilterPanel(
            title = "Filter",
            sections = listOfNotNull(
                FilterSection(
                    "Group channels by",
                    listOf(FilterOption(GroupMode.BLOCKS.name, "Blocks"), FilterOption(GroupMode.GENRES.name, "Genres")),
                    mode.name,
                    { viewModel.onGroupModeChange(GroupMode.valueOf(it)) },
                ).takeIf { groupByOffered },
                FilterSection(
                    "Show",
                    listOf(FilterOption("all", "All channels"), FilterOption("block", "Block favourites")),
                    if (state.blockFavouritesOnly) "block" else "all",
                    { viewModel.onBlockFavouritesOnly(it == "block") },
                ),
                FilterSection(
                    "Portal",
                    listOf(FilterOption("", ALL_PORTALS_LABEL)) + view.portals.map { FilterOption(it.id, it.name) },
                    portal.orEmpty(),
                    { viewModel.onPortalChange(it.ifEmpty { null }) },
                ).takeIf { showPortalFilter(view.portals) },
            ),
            onDismiss = ::closePanel,
        )
        LivePanel.MORE -> FilterPanel(
            title = if (mode == GroupMode.GENRES) "Genres" else "Blocks",
            sections = listOf(
                FilterSection(null, strip.more.map { FilterOption(it.key, it.label, it.count) }, activeTab, { viewModel.onTabSelected(it) }, list = true),
            ),
            onDismiss = ::closePanel,
            closeOnSelect = true,
        )
        null -> Unit
    }

    // "45 channels · 2 of 4 tuners free" (the Tuner poll this screen runs, see TunerAware).
    val tunerText = tunersFreeText(LocalTunerMarks.current?.status)
    val meta = listOfNotNull(
        countLabel(liveTabCount(view), "channel", "channels").takeIf { ready },
        tunerText,
    ).joinToString(" · ").ifEmpty { null }
    val canClearRecent = showingRecent && recentKeys.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding(),
    ) {
        BrowseHeader(
            title = stringResource(R.string.picker_title),
            meta = meta,
            filterChanged = liveFiltersChanged(LiveFilters(mode == GroupMode.GENRES, state.blockFavouritesOnly, portal), groupByOffered),
            onFilter = { panel = LivePanel.FILTER },
            focus = browseFocus,
            phoneActions = {
                if (onOpenMultiview != null) HeaderIcon(MultiviewIcon, "Multiview", onOpenMultiview)
            },
            tvActions = {
                if (canClearRecent) TvPill("Clear recent", onClick = ::clearRecent)
            },
        )
        BrowseTabRow(
            strip = strip,
            selected = activeTab,
            onSelect = viewModel::onTabSelected,
            onMore = { panel = LivePanel.MORE },
            focus = browseFocus,
            starred = FAVOURITES_TAB,
            modifier = Modifier.padding(top = if (isTv) 10.dp else 2.dp, bottom = if (isTv) 8.dp else 0.dp),
        )
        if (!isTv) {
            BrowseMetaLine(meta) {
                if (canClearRecent) MetaTextButton("Clear", ::clearRecent)
            }
        }
        failedPortalsNotice(state.failedPortals)?.let { NoticeBanner(it, Modifier.padding(vertical = 4.dp)) }
        AllTunersBusyBanner(Modifier.padding(vertical = 4.dp))
        if (state.credentialsUnverified) {
            BasicLabel(
                text = SECURITY_OFF_NOTICE,
                color = palette.muted,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = sizes.gutter, vertical = 4.dp),
            )
        }
        Box(Modifier.weight(1f)) {
            if (!ready) {
                when {
                    state.loading -> Centered { CircularProgressIndicator() }
                    state.error != null -> Centered {
                        BasicLabel(state.error.orEmpty(), MaterialTheme.colorScheme.error, 14.sp)
                        Button(onClick = { viewModel.refresh() }) { M3Text("Retry") }
                    }
                    else -> Centered { BasicLabel(NO_CHANNELS_NOTICE, palette.muted, 14.sp) }
                }
                return@Box
            }
            BrowseRefresh(refreshing = state.refreshing, onRefresh = viewModel::pullRefresh) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = liveGridColumns(),
                    modifier = Modifier
                        .fillMaxSize()
                        .onFocusChanged { contentFocused = it.hasFocus }
                        .focusGroup(),
                    // The gutter is for the grid's cards: full-width rows (hero, shelves) bleed into it.
                    contentPadding = PaddingValues(start = sizes.gutter, end = sizes.gutter, top = if (showAll) 0.dp else 8.dp, bottom = 32.dp),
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
                                    height = if (isTv) 280.dp else 360.dp,
                                )
                            }
                        }
                    }
                    liveChannelItems(
                        view = view,
                        gutter = sizes.gutter,
                        emptyText = when (activeTab) {
                            RECENT_TAB -> RECENT_EMPTY_NOTICE
                            FAVOURITES_TAB -> FAVOURITES_EMPTY_NOTICE
                            else -> NO_MATCH_NOTICE
                        },
                        onSeeAll = ::openGroup,
                        focus = focusTarget,
                        shelfTile = { shelf, c, here ->
                            // The Recent row: a long press takes the channel out of it.
                            val removable = if (shelf.recent) recentRemoval.item(recentKey(c)) { removeRecent(c, shelf.channels) } else null
                            LogoCard(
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
                            LogoCard(
                                channel = c,
                                nowNext = nn(c),
                                onClick = {
                                    val favourites = gridChannels.takeIf { activeTab == FAVOURITES_TAB }
                                    launch(c, liveLaunchScope(mode, c, activeTab, portal, favourites))
                                },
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
    }
}

internal const val FAVOURITES_EMPTY_NOTICE = "No favourites yet. Channels you star show up here."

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
