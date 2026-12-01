package cc.selfhosters.stbproxy.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import cc.selfhosters.stbproxy.ui.common.HeaderIcon
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cc.selfhosters.stbproxy.data.RecentChannels
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.resolvedFor
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.data.recentChannels
import cc.selfhosters.stbproxy.data.recentKey
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.common.ChannelCircle
import cc.selfhosters.stbproxy.ui.common.ChannelLogoTile
import cc.selfhosters.stbproxy.ui.common.LandscapeCard
import cc.selfhosters.stbproxy.ui.common.LiveBadge
import cc.selfhosters.stbproxy.ui.common.LiveHero
import cc.selfhosters.stbproxy.ui.common.ShowTile
import cc.selfhosters.stbproxy.ui.common.PillButton
import cc.selfhosters.stbproxy.ui.common.PosterCard
import cc.selfhosters.stbproxy.ui.common.ProgressBar
import cc.selfhosters.stbproxy.ui.common.Shelf
import cc.selfhosters.stbproxy.ui.common.artBrush
import cc.selfhosters.stbproxy.ui.common.clock
import cc.selfhosters.stbproxy.ui.common.designSizes
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.common.nowFraction
import cc.selfhosters.stbproxy.ui.common.rememberRemovalFocus
import cc.selfhosters.stbproxy.ui.common.removedFromRecentText
import cc.selfhosters.stbproxy.ui.ondemand.ContinueRemoveDialog
import cc.selfhosters.stbproxy.ui.ondemand.OnDemandPlayStart
import cc.selfhosters.stbproxy.ui.common.BrowseRequests
import cc.selfhosters.stbproxy.ui.common.LiveRequest
import cc.selfhosters.stbproxy.ui.common.NoticeBanner
import cc.selfhosters.stbproxy.ui.common.LocalTunerMarks
import cc.selfhosters.stbproxy.ui.common.allTunersBusyNotice
import cc.selfhosters.stbproxy.ui.common.OnDemandRequest
import cc.selfhosters.stbproxy.ui.common.backReturnsToTop
import cc.selfhosters.stbproxy.ui.common.failedPortalsNotice
import cc.selfhosters.stbproxy.ui.common.posterArtHeight
import cc.selfhosters.stbproxy.ui.common.showTileArtHeight
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import cc.selfhosters.stbproxy.ui.ondemand.itemKey
import cc.selfhosters.stbproxy.ui.ondemand.continueSubtitle
import cc.selfhosters.stbproxy.ui.ondemand.factsLine
import cc.selfhosters.stbproxy.ui.ondemand.rowProgress
import cc.selfhosters.stbproxy.ui.common.PortalTag
import cc.selfhosters.stbproxy.ui.picker.portalLabel
import cc.selfhosters.stbproxy.ui.picker.rowKey
import cc.selfhosters.stbproxy.ui.theme.Tokens
import kotlinx.coroutines.delay
import java.time.Instant

/**
 * The landing screen: a featured live programme up top, then rows — Continue
 * watching, favourites on now, recent channels, new On Demand, and on now per Block.
 * Rows with nothing to show are left out. A Continue watching card plays at once
 * ([onPlayTitle]); a long press (holding OK on a remote) offers Details and "Remove…".
 * On a recent channel a long press leaves Recent at once. Each "See all" opens Live TV
 * or On Demand on what its row is a taste of. On TV, Back first returns to the hero.
 */
@Composable
fun HomeScreen(
    onPlayChannel: (Channel, block: String) -> Unit,
    onOpenGuide: () -> Unit,
    onOpenLive: () -> Unit,
    onOpenTitle: (OnDemandItem) -> Unit,
    onOpenOnDemand: () -> Unit,
    onPlayTitle: (OnDemandPlayStart) -> Unit,
    /** Phone: Home's gear opens Settings (null on TV, whose rail has it). */
    onOpenSettings: (() -> Unit)? = null,
    viewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(
            LocalAppContainer.current.apiClient,
            LocalAppContainer.current.epgRepository,
            LocalAppContainer.current.sessionController,
            LocalAppContainer.current.onDemandChanges,
        ),
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val container = LocalAppContainer.current
    val accounts by container.accountStore.state.collectAsStateWithLifecycle()
    val recentByAccount by container.recentChannels.byAccount.collectAsStateWithLifecycle()
    val recentKeys = recentByAccount[RecentChannels.accountKey(accounts.activeUsername)].orEmpty()
    val isTv = isTvDevice()
    val context = LocalContext.current
    // Re-evaluate "now" every minute so progress bars and the hero move on.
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
    val playTitle by rememberUpdatedState(onPlayTitle)
    LaunchedEffect(viewModel) { viewModel.quick.starts.collect { playTitle(it) } }
    LaunchedEffect(viewModel) {
        viewModel.quick.errors.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }

    if (state.loading && state.channels.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    state.error?.takeIf { state.channels.isEmpty() }?.let { error ->
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error, color = Tokens.Text2)
                Spacer(Modifier.height(16.dp))
                PillButton("Try again", onClick = viewModel::refresh, primary = true)
            }
        }
        return
    }

    val featured = remember(state.channels, state.nowNext, now) { featuredChannel(state.channels, state.nowNext, now) }
    val favourites = remember(state.channels, state.nowNext, now) { favouritesOnNow(state.channels, state.nowNext, now) }
    val byBlock = remember(state.blocks, state.channels, state.nowNext, now) {
        onNowByBlock(state.blocks, state.channels, state.nowNext, now)
    }
    val recent = remember(recentKeys, state.channels) { recentChannels(recentKeys, state.channels) }
    val (movies, series) = remember(state.recentlyAdded) { splitByKind(state.recentlyAdded) }
    fun nn(c: Channel): NowNext? = state.nowNext.resolvedFor(c.epgId, now)

    val heroFocus = remember { FocusRequester() }
    // TV: where focus goes when a long press removes the focused card (its neighbour,
    // else the hero), so it is never lost.
    val continueRemoval = rememberRemovalFocus()
    val recentRemoval = rememberRemovalFocus()
    var removing by remember { mutableStateOf<OnDemandItem?>(null) }
    removing?.let { item ->
        ContinueRemoveDialog(
            item = item,
            onRemove = { action ->
                viewModel.remove(item, action)
                if (isTv) {
                    continueRemoval.moveOff(state.continueWatching.map(::itemKey), itemKey(item), fallback = heroFocus)
                }
            },
            onDismiss = { removing = null },
            onDetails = { onOpenTitle(item) },
        )
    }
    fun removeRecent(channel: Channel) {
        if (isTv) recentRemoval.moveOff(recent.map(::recentKey), recentKey(channel), fallback = heroFocus)
        container.recentChannels.remove(accounts.activeUsername, channel)
        Toast.makeText(context, removedFromRecentText(channel.name), Toast.LENGTH_SHORT).show()
    }
    var seeded by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var heroFocused by remember { mutableStateOf(false) }
    // "See all": the screen it opens picks the request up (see BrowseRequests).
    fun openLive(request: LiveRequest) {
        BrowseRequests.live.value = request
        onOpenLive()
    }
    fun openOnDemand(request: OnDemandRequest) {
        BrowseRequests.onDemand.value = request
        onOpenOnDemand()
    }
    val atTop by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 } }
    // TV Back: first up to the hero (from anywhere down the rows); from the hero, leave.
    BackHandler(enabled = isTv && backReturnsToTop(featured != null, atTop, heroFocused)) {
        scope.launch {
            // The hero may be scrolled away (not composed): bring it back, then focus it.
            listState.scrollToItem(0)
            for (attempt in 0 until 20) {
                runCatching { heroFocus.requestFocus() }
                if (heroFocused) break
                delay(50)
            }
            // Focusing scrolls the button into view; put the whole hero back on screen.
            delay(300)
            listState.scrollToItem(0)
        }
    }
    // The Continue watching card last played: Back from the player lands on it again (TV).
    var played by rememberSaveable { mutableStateOf<String?>(null) }
    if (isTv) {
        LaunchedEffect(Unit) {
            val key = played?.takeIf { seeded } ?: return@LaunchedEffect
            for (attempt in 0 until 20) {
                if (continueRemoval.focus(key)) break
                delay(50)
            }
        }
        LaunchedEffect(featured != null) {
            if (featured != null && !seeded) {
                runCatching { heroFocus.requestFocus() }
                seeded = true
                // Focusing scrolls the button into view; put the whole hero back on screen.
                delay(300)
                listState.scrollToItem(0)
            }
        }
    }

    val tunersBusy = allTunersBusyNotice(LocalTunerMarks.current?.status)
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 18.dp else 22.dp),
    ) {
        item(key = "hero") {
            if (featured != null) {
                Box(Modifier.onFocusChanged { heroFocused = it.hasFocus }) {
                LiveHero(
                    channel = featured,
                    nowNext = nn(featured),
                    now = now,
                    focus = heroFocus,
                    onWatch = { onPlayChannel(featured, homeLaunchBlock(featured)) },
                    onGuide = onOpenGuide,
                    // Keep the whole hero in view while its buttons have focus.
                    onFocused = { scope.launch { listState.animateScrollToItem(0) } },
                )
                // Phone: Settings is Home's gear (the bottom bar has no room for it).
                if (onOpenSettings != null) {
                    Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 4.dp, end = 6.dp)) {
                        HeaderIcon(Icons.Filled.Settings, "Settings", onOpenSettings)
                    }
                }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = designSizes().gutter, top = 24.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Home", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                    if (onOpenSettings != null) HeaderIcon(Icons.Filled.Settings, "Settings", onOpenSettings)
                }
            }
        }
        failedPortalsNotice(state.failedPortals)?.let { notice ->
            item(key = "notice") { NoticeBanner(notice) }
        }
        tunersBusy?.let { notice ->
            item(key = "tuners") { NoticeBanner(notice) }
        }
        if (state.continueWatching.isNotEmpty()) {
            item(key = "continue") {
                Shelf("Continue watching") {
                    items(state.continueWatching, key = { "${it.portal}:${it.id}" }) { item ->
                        LandscapeCard(
                            item = item,
                            subtitle = continueSubtitle(item),
                            progress = rowProgress(item),
                            // One tap plays from where you are; the title page is in the long press.
                            onClick = {
                                played = itemKey(item)
                                if (!viewModel.quick.play(item)) onOpenTitle(item)
                            },
                            onLongClick = { removing = item },
                            modifier = Modifier.focusRequester(continueRemoval.requesterFor(itemKey(item))),
                        )
                    }
                }
            }
        }
        if (favourites.isNotEmpty()) {
            item(key = "favs") {
                Shelf("On now · Your favourites", onSeeAll = { openLive(LiveRequest.Favourites) }, seeAllHeight = showTileArtHeight()) {
                    items(favourites, key = { rowKey(it) }) { c ->
                        ShowTile(c, nn(c), onClick = { onPlayChannel(c, homeLaunchBlock(c)) }, now = now)
                    }
                }
            }
        }
        if (recent.isNotEmpty()) {
            item(key = "recent") {
                Shelf("Recent channels") {
                    items(recent, key = { rowKey(it) }) { c ->
                        val removable = recentRemoval.item(recentKey(c)) { removeRecent(c) }
                        ChannelCircle(
                            c,
                            onClick = { onPlayChannel(c, homeLaunchBlock(c)) },
                            onLongClick = removable.onLongClick,
                            modifier = removable.modifier,
                        )
                    }
                }
            }
        }
        if (movies.isNotEmpty()) {
            item(key = "movies") {
                Shelf("Recently added movies", onSeeAll = { openOnDemand(OnDemandRequest.Movies) }, seeAllHeight = posterArtHeight()) {
                    items(movies, key = { "${it.portal}:${it.id}" }) { item ->
                        PosterCard(item, onClick = { onOpenTitle(item) }, progress = rowProgress(item), facts = factsLine(item))
                    }
                }
            }
        }
        if (series.isNotEmpty()) {
            item(key = "series") {
                Shelf("Series", onSeeAll = { openOnDemand(OnDemandRequest.Series) }, seeAllHeight = posterArtHeight()) {
                    items(series, key = { "${it.portal}:${it.id}" }) { item ->
                        PosterCard(item, onClick = { onOpenTitle(item) }, progress = rowProgress(item), facts = factsLine(item))
                    }
                }
            }
        }
        byBlock.forEach { (block, channels) ->
            item(key = "block:$block") {
                Shelf("On now · $block", onSeeAll = { openLive(LiveRequest.Block(block)) }, seeAllHeight = showTileArtHeight()) {
                    items(channels, key = { rowKey(it) }) { c ->
                        ShowTile(c, nn(c), onClick = { onPlayChannel(c, block) }, now = now)
                    }
                }
            }
        }
    }
}
