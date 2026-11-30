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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cc.selfhosters.stbproxy.data.RecentChannels
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.data.recentChannels
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.common.ChannelCircle
import cc.selfhosters.stbproxy.ui.common.ChannelLogoTile
import cc.selfhosters.stbproxy.ui.common.LandscapeCard
import cc.selfhosters.stbproxy.ui.common.LiveBadge
import cc.selfhosters.stbproxy.ui.common.LiveChannelCard
import cc.selfhosters.stbproxy.ui.common.PillButton
import cc.selfhosters.stbproxy.ui.common.PosterCard
import cc.selfhosters.stbproxy.ui.common.ProgressBar
import cc.selfhosters.stbproxy.ui.common.Shelf
import cc.selfhosters.stbproxy.ui.common.artBrush
import cc.selfhosters.stbproxy.ui.common.clock
import cc.selfhosters.stbproxy.ui.common.designSizes
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.common.nowFraction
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
 * Rows with nothing to show are left out.
 */
@Composable
fun HomeScreen(
    onPlayChannel: (Channel, block: String) -> Unit,
    onOpenGuide: () -> Unit,
    onOpenLive: () -> Unit,
    onOpenTitle: (OnDemandItem) -> Unit,
    onOpenOnDemand: () -> Unit,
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
    // Re-evaluate "now" every minute so progress bars and the hero move on.
    val now by produceState(Instant.now()) {
        while (true) {
            delay(60_000)
            value = Instant.now()
        }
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
    fun nn(c: Channel): NowNext? = c.epgId?.let { state.nowNext[it] }

    val heroFocus = remember { FocusRequester() }
    var seeded by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    if (isTv) {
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

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 18.dp else 22.dp),
    ) {
        item(key = "hero") {
            if (featured != null) {
                Hero(
                    channel = featured,
                    nowNext = nn(featured),
                    now = now,
                    focus = heroFocus,
                    onWatch = { onPlayChannel(featured, homeLaunchBlock(featured)) },
                    onGuide = onOpenGuide,
                    // Keep the whole hero in view while its buttons have focus.
                    onFocused = { scope.launch { listState.animateScrollToItem(0) } },
                )
            } else {
                Text(
                    "Home",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.statusBarsPadding().padding(start = designSizes().gutter, top = 24.dp),
                )
            }
        }
        if (state.continueWatching.isNotEmpty()) {
            item(key = "continue") {
                Shelf("Continue watching") {
                    items(state.continueWatching, key = { "${it.portal}:${it.id}" }) { item ->
                        LandscapeCard(
                            item = item,
                            subtitle = continueSubtitle(item),
                            progress = rowProgress(item),
                            onClick = { onOpenTitle(item) },
                        )
                    }
                }
            }
        }
        if (favourites.isNotEmpty()) {
            item(key = "favs") {
                Shelf("On now · Your favourites", onSeeAll = onOpenLive) {
                    items(favourites, key = { rowKey(it) }) { c ->
                        LiveChannelCard(c, nn(c), onClick = { onPlayChannel(c, homeLaunchBlock(c)) })
                    }
                }
            }
        }
        if (recent.isNotEmpty()) {
            item(key = "recent") {
                Shelf("Recent channels") {
                    items(recent, key = { rowKey(it) }) { c ->
                        ChannelCircle(c, onClick = { onPlayChannel(c, homeLaunchBlock(c)) })
                    }
                }
            }
        }
        if (movies.isNotEmpty()) {
            item(key = "movies") {
                Shelf("Recently added movies", onSeeAll = onOpenOnDemand) {
                    items(movies, key = { "${it.portal}:${it.id}" }) { item ->
                        PosterCard(item, onClick = { onOpenTitle(item) }, progress = rowProgress(item), facts = factsLine(item))
                    }
                }
            }
        }
        if (series.isNotEmpty()) {
            item(key = "series") {
                Shelf("Series", onSeeAll = onOpenOnDemand) {
                    items(series, key = { "${it.portal}:${it.id}" }) { item ->
                        PosterCard(item, onClick = { onOpenTitle(item) }, progress = rowProgress(item), facts = factsLine(item))
                    }
                }
            }
        }
        byBlock.forEach { (block, channels) ->
            item(key = "block:$block") {
                Shelf("On now · $block", onSeeAll = onOpenLive) {
                    items(channels, key = { rowKey(it) }) { c ->
                        LiveChannelCard(c, nn(c), onClick = { onPlayChannel(c, block) })
                    }
                }
            }
        }
    }
}

@Composable
private fun Hero(
    channel: Channel,
    nowNext: NowNext?,
    now: Instant,
    focus: FocusRequester,
    onWatch: () -> Unit,
    onGuide: () -> Unit,
    onFocused: () -> Unit,
) {
    val isTv = isTvDevice()
    val sizes = designSizes()
    val programme = nowNext?.now
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (isTv) 340.dp else 500.dp)
            .background(artBrush(channel.name)),
    ) {
        // The channel's logo, large, on the right (on phones, above the copy).
        ChannelLogoTile(
            channel,
            if (isTv) 150.dp else 120.dp,
            modifier = Modifier
                .align(if (isTv) Alignment.CenterEnd else Alignment.TopCenter)
                .padding(end = if (isTv) 120.dp else 0.dp, top = if (isTv) 0.dp else 110.dp),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    if (isTv) {
                        Brush.horizontalGradient(0f to Color(0xF208080B), 0.45f to Color(0x9908080B), 0.8f to Color.Transparent)
                    } else {
                        Brush.verticalGradient(0.3f to Color.Transparent, 0.7f to Color(0xCC08080B), 1f to Tokens.Bg)
                    },
                ),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Tokens.Bg)))
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = sizes.gutter, end = sizes.gutter, bottom = if (isTv) 28.dp else 20.dp)
                .widthIn(max = 560.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiveBadge()
                Spacer(Modifier.width(10.dp))
                PortalTag(portalLabel(channel), Modifier.padding(end = 10.dp), onArt = true)
                Text(
                    "ON ${channel.name.uppercase()}" + (channel.number?.let { " · CH $it" } ?: ""),
                    color = Tokens.Text2,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                programme?.title ?: channel.name,
                style = if (isTv) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineLarge,
                color = Tokens.Text1,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (programme != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.widthIn(max = 380.dp)) {
                    Text(clock(programme.start), color = Tokens.Text2, fontSize = 12.sp)
                    ProgressBar(
                        nowFraction(nowNext, now) ?: 0f,
                        Modifier.weight(1f).padding(horizontal = 10.dp),
                        color = Tokens.Live,
                    )
                    programme.stop?.let { Text(clock(it), color = Tokens.Text2, fontSize = 12.sp) }
                }
                programme.description?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = Tokens.Text2, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .padding(top = 4.dp)
                    .onFocusChanged { if (it.hasFocus) onFocused() },
            ) {
                PillButton(
                    "Watch live",
                    onClick = onWatch,
                    icon = Icons.Filled.PlayArrow,
                    primary = true,
                    modifier = Modifier.focusRequester(focus),
                )
                PillButton("Guide", onClick = onGuide, icon = Icons.Filled.DateRange)
            }
        }
    }
}
