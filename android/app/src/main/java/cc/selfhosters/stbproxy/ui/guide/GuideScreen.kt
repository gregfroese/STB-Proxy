package cc.selfhosters.stbproxy.ui.guide

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cc.selfhosters.stbproxy.R
import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.ZapScope
import cc.selfhosters.stbproxy.data.epg.ClockFormat
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.episodeLine
import cc.selfhosters.stbproxy.data.epg.episodeTeaser
import cc.selfhosters.stbproxy.data.epg.resolvedFor
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.GuideHit
import cc.selfhosters.stbproxy.data.model.GuideProgramme
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.common.HeaderAction
import cc.selfhosters.stbproxy.ui.common.ScreenGutter
import cc.selfhosters.stbproxy.ui.common.PageHeader
import cc.selfhosters.stbproxy.ui.common.AppChip
import cc.selfhosters.stbproxy.ui.common.NewMark
import cc.selfhosters.stbproxy.ui.common.designSizes
import cc.selfhosters.stbproxy.ui.common.RoundIconButton
import cc.selfhosters.stbproxy.ui.common.ScreenHeader
import cc.selfhosters.stbproxy.ui.common.PortalTag
import cc.selfhosters.stbproxy.ui.common.focusRing
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.picker.PhoneBlockChips
import cc.selfhosters.stbproxy.ui.picker.PickerPalette
import cc.selfhosters.stbproxy.ui.picker.SearchField
import cc.selfhosters.stbproxy.ui.picker.TvBlockRail
import cc.selfhosters.stbproxy.ui.picker.channelsInGroup
import cc.selfhosters.stbproxy.ui.picker.effectiveGroupMode
import cc.selfhosters.stbproxy.ui.picker.groupMatchCounts
import cc.selfhosters.stbproxy.ui.picker.groupRail
import cc.selfhosters.stbproxy.ui.picker.launchGroupFor
import cc.selfhosters.stbproxy.ui.picker.pickerPalette
import cc.selfhosters.stbproxy.ui.picker.portalLabel
import cc.selfhosters.stbproxy.ui.theme.Tokens
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId

/**
 * The account-scoped Guide (tickets 04/05/09): a program-level search plus a
 * Block/Genre-grouped "on now" channel list with inline per-channel timelines.
 * Reuses the picker's rail/chips and search field (variant B), and hands the
 * launch scope to the player (ticket 07).
 */
@Composable
fun GuideScreen(
    onChannelClick: (Channel, ZapScope) -> Unit,
    viewModel: GuideViewModel = viewModel(
        factory = GuideViewModel.factory(
            apiClient = LocalAppContainer.current.apiClient,
            epgRepository = LocalAppContainer.current.epgRepository,
            session = LocalAppContainer.current.sessionController,
            viewerPreferences = LocalAppContainer.current.viewerPreferences,
        ),
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val container = LocalAppContainer.current
    val isTv = isTvDevice()
    val palette = pickerPalette()
    val mode = effectiveGroupMode(state.groupMode, state.blocks)

    var now by remember { mutableStateOf(Instant.now()) }
    // Whether the TV grid has taken focus since the Guide opened (it does so once).
    var gridFocused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = Instant.now()
        }
    }

    val browseChannels = remember(state.channels, state.onNow, state.nowNext, now) {
        var list = state.channels
        if (state.onNow) list = airingChannels(list, state.nowNext, now)
        list
    }
    val railSource = if (state.searching) state.channels else browseChannels
    val rail = remember(state.blocks, railSource, mode) { groupRail(mode, state.blocks, railSource) }
    val resultChannels = remember(state.results, state.channels) { hitChannels(state.results, state.channels) }
    // Open on the first group until one is picked, as Channels does.
    val activeBlock = state.activeBlock?.takeIf { active -> rail.any { it.name == active } }
        ?: rail.firstOrNull()?.name
    val visibleChannels = remember(browseChannels, activeBlock, mode) {
        activeBlock?.let { channelsInGroup(mode, browseChannels, it) }.orEmpty()
    }
    val blockCounts = remember(resultChannels, rail, mode, state.searching) {
        if (state.searching) groupMatchCounts(mode, resultChannels, rail.map { it.name }, "") else emptyMap()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding(),
    ) {
        PageHeader(title = stringResource(R.string.guide_title), subtitle = state.accountLabel) {
            RoundIconButton(Icons.Filled.Refresh, "Reload", viewModel::reload)
        }
        SearchField(
            query = state.query,
            onQueryChange = viewModel::onQueryChange,
            palette = palette,
            mode = mode,
            placeholder = "Search programmes across your lineup…",
        )
        GuideControls(
            state = state,
            palette = palette,
            onOnNow = viewModel::onOnNowChange,
            onGroupMode = {
                container.viewerPreferences.setGroupMode(
                    if (mode == GroupMode.BLOCKS) GroupMode.GENRES else GroupMode.BLOCKS,
                )
            },
            onToggleAdvanced = viewModel::onToggleAdvanced,
            onMode = viewModel::onModeChange,
        )

        state.error?.let { message ->
            M3Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = ScreenGutter, vertical = 4.dp),
            )
        }
        state.notice?.let { notice ->
            M3Text(
                text = notice,
                color = palette.muted,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = ScreenGutter, vertical = 4.dp),
            )
        }

        if (state.loading) {
            Centered { CircularProgressIndicator() }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                PhoneBlockChips(
                    rail = rail,
                    activeBlock = activeBlock,
                    searching = state.searching,
                    resultCount = resultChannels.size,
                    blockCounts = blockCounts,
                    palette = palette,
                    onSelect = viewModel::onBlockSelected,
                )
                if (state.searching) {
                    GuideList(
                        state = state,
                        isTv = isTv,
                        mode = mode,
                        now = now,
                        resultChannels = resultChannels,
                        visibleChannels = visibleChannels,
                        palette = palette,
                        onPlayHit = { hit -> playHit(state, hit, resultChannels, onChannelClick) },
                        onPlayChannel = { channel -> playBrowse(state, activeBlock, channel, visibleChannels, mode, onChannelClick) },
                        onToggleTimeline = viewModel::toggleTimeline,
                        onLoadMore = viewModel::onLoadMore,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    // Browsing is the timeline grid, one Block's channels at a time.
                    val nowSec = now.epochSecond
                    val zone = ZoneId.systemDefault()
                    val window = shownGridWindow(state.gridPage, nowSec)
                    LaunchedEffect(visibleChannels, window) { viewModel.loadGrid(visibleChannels, window) }
                    GuidePager(
                        chips = guidePageChips(state.gridPage, nowSec, zone),
                        caption = gridWindowCaption(window, nowSec, zone, ::hhmm),
                        updated = guideUpdatedLabel(state.guideLoadedAt, nowSec),
                        onPage = viewModel::showGridPage,
                    )
                    GuideGrid(
                        channels = visibleChannels,
                        window = state.gridWindow,
                        grid = state.grid,
                        loading = state.gridLoading,
                        error = state.gridError,
                        nowSec = nowSec,
                        onPlay = { channel -> playBrowse(state, activeBlock, channel, visibleChannels, mode, onChannelClick) },
                        modifier = Modifier.weight(1f),
                        // TV: focus starts in the grid (the first channel, what's on now), once;
                        // a later Block change mustn't pull it off the chips.
                        autoFocus = !gridFocused,
                        onAutoFocused = { gridFocused = true },
                    )
                }
            }
        }
    }
}


/**
 * Now / Tonight / Later over the grid, which window it shows when that isn't the one
 * around now, and when the server last loaded the Guide.
 */
@Composable
private fun GuidePager(
    chips: List<GuidePageChip>,
    caption: String?,
    updated: String?,
    onPage: (Long?) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = designSizes().gutter, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        chips.forEach { chip ->
            AppChip(label = chip.label, selected = chip.selected, onClick = { onPage(chip.start) })
        }
        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            caption?.let {
                M3Text(it, color = Tokens.Text2, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            updated?.let {
                M3Text(it, color = Tokens.Text3, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun playHit(
    state: GuideUiState,
    hit: GuideHit,
    resultChannels: List<Channel>,
    onChannelClick: (Channel, ZapScope) -> Unit,
) {
    val channel = resultChannels.firstOrNull {
        it.portal == hit.portal && it.channelId == hit.channelId
    } ?: return
    val label = if (state.query.isNotBlank()) "Search: “${state.query.trim()}”" else "Results (${resultChannels.size})"
    onChannelClick(channel, ZapScope.Channels(resultChannels.map { channelKey(it) }, label))
}

private fun playBrowse(
    state: GuideUiState,
    activeBlock: String?,
    channel: Channel,
    visibleChannels: List<Channel>,
    mode: GroupMode,
    onChannelClick: (Channel, ZapScope) -> Unit,
) {
    val scope = if (state.onNow) {
        ZapScope.Channels(visibleChannels.map { channelKey(it) }, "On now")
    } else {
        launchGroupFor(mode, channel, activeBlock).let { ZapScope.Group(it, it) }
    }
    onChannelClick(channel, scope)
}

@Composable
private fun GuideControls(
    state: GuideUiState,
    palette: PickerPalette,
    onOnNow: (Boolean) -> Unit,
    onGroupMode: () -> Unit,
    onToggleAdvanced: () -> Unit,
    onMode: (GuideMode) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = designSizes().gutter, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToggleChip("All", !state.onNow, palette) { onOnNow(false) }
        ToggleChip("On now", state.onNow, palette) { onOnNow(true) }
        ToggleChip(
            if (effectiveGroupMode(state.groupMode, state.blocks) == GroupMode.BLOCKS) "Blocks" else "Genres",
            false,
            palette,
            onClick = onGroupMode,
        )
        ToggleChip("Match", state.advanced, palette, onClick = onToggleAdvanced)
    }
    if (state.advanced) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = designSizes().gutter, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            GuideMode.entries.forEach { option ->
                ToggleChip(option.wire, option == state.mode, palette) { onMode(option) }
            }
        }
    }
}

@Composable
private fun ToggleChip(
    label: String,
    selected: Boolean,
    @Suppress("UNUSED_PARAMETER") palette: PickerPalette,
    onClick: () -> Unit,
) {
    AppChip(label = label, selected = selected, onClick = onClick)
}

@Composable
private fun GuideList(
    state: GuideUiState,
    isTv: Boolean,
    mode: GroupMode,
    now: Instant,
    resultChannels: List<Channel>,
    visibleChannels: List<Channel>,
    palette: PickerPalette,
    onPlayHit: (GuideHit) -> Unit,
    onPlayChannel: (Channel) -> Unit,
    onToggleTimeline: (Channel) -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    if (isTv) {
        LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
    }
    val channels = if (state.searching) emptyList() else visibleChannels
    LazyColumn(
        modifier = modifier.focusGroup(),
        contentPadding = PaddingValues(horizontal = ScreenGutter, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.searching) {
            item(key = "__count__") {
                M3Text(
                    text = resultCountLabel(state.results.size, state.total),
                    color = palette.muted,
                    fontSize = 12.sp,
                )
            }
            if (state.searchLoading && state.results.isEmpty()) {
                item(key = "__loading__") { Centered { CircularProgressIndicator() } }
            } else if (state.searchError != null) {
                item(key = "__error__") {
                    M3Text(state.searchError, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
            } else if (state.results.isEmpty()) {
                item(key = "__empty__") {
                    M3Text("No programmes match.", color = palette.muted, fontSize = 13.sp)
                }
            }
            itemsIndexed(
                state.results,
                key = { _, hit -> "${hit.portal}:${hit.channelId}:${hit.start}:${hit.title}" },
            ) { index, hit ->
                val channel = resultChannels.firstOrNull {
                    it.portal == hit.portal && it.channelId == hit.channelId
                }
                GuideResultRow(
                    hit = hit,
                    now = now,
                    channel = channel,
                    portalName = channel?.let(::portalLabel) ?: hitPortalName(hit, state.channels),
                    open = channel != null && state.openKey == channelKey(channel),
                    timeline = channel?.let { state.timelines[channelKey(it)] },
                    timelineLoading = channel?.let { state.timelineLoading[channelKey(it)] } == true,
                    palette = palette,
                    focusRequester = if (isTv && index == 0) firstFocus else null,
                    onPlay = { onPlayHit(hit) },
                    onToggle = { channel?.let(onToggleTimeline) },
                )
                channel?.let {
                    val programmes = state.timelines[channelKey(it)]
                    if (state.openKey == channelKey(it) && programmes != null) {
                        GuideTimeline(programmes, now, palette)
                    }
                }
            }
            if (state.total > state.results.size && state.limit < GUIDE_LIMIT_MAX) {
                item(key = "__more__") {
                    Button(onClick = onLoadMore, modifier = Modifier.focusRing()) { M3Text("Load more") }
                }
            }
        } else {
            if (channels.isEmpty()) {
                item(key = "__empty__") {
                    M3Text(
                        if (state.onNow) "Nothing is on now." else "No channels here.",
                        color = palette.muted,
                        fontSize = 13.sp,
                    )
                }
            }
            itemsIndexed(
                channels,
                key = { _, channel -> "${channel.portal}/${channel.channelId}" },
            ) { index, channel ->
                GuideChannelRow(
                    channel = channel,
                    nowNext = state.nowNext.resolvedFor(channel.epgId, now),
                    open = state.openKey == channelKey(channel),
                    palette = palette,
                    focusRequester = if (isTv && index == 0) firstFocus else null,
                    onPlay = { onPlayChannel(channel) },
                    onToggle = { onToggleTimeline(channel) },
                )
                val programmes = state.timelines[channelKey(channel)]
                if (state.openKey == channelKey(channel)) {
                    if (state.timelineLoading[channelKey(channel)] == true) {
                        Centered { CircularProgressIndicator() }
                    } else {
                        GuideTimeline(programmes.orEmpty(), now, palette)
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideChannelRow(
    channel: Channel,
    nowNext: NowNext?,
    open: Boolean,
    palette: PickerPalette,
    focusRequester: FocusRequester?,
    onPlay: () -> Unit,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surface)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusRing(RoundedCornerShape(12.dp))
            .clickable(onClick = onPlay)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                M3Text(
                    channel.name,
                    color = palette.onSurface,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                PortalTag(portalLabel(channel), Modifier.padding(start = 8.dp))
            }
            val now = nowNext?.now
            M3Text(
                text = buildString {
                    channel.number?.let { append("CH $it · ") }
                    if (now != null) {
                        append(now.title)
                        episodeTeaser(now.isNew, now.episodeLine)?.let { append(" · $it") }
                        append(" ${now.timeRange(ZoneId.systemDefault())}")
                    } else {
                        append("No guide data")
                    }
                },
                color = palette.muted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .focusRing(RoundedCornerShape(8.dp))
                .clickable(onClick = onToggle)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            M3Text(if (open) "▲" else "▼", color = palette.accent, fontSize = 13.sp)
        }
    }
}

@Composable
private fun GuideResultRow(
    hit: GuideHit,
    now: Instant,
    channel: Channel?,
    portalName: String,
    open: Boolean,
    timeline: List<GuideProgramme>?,
    timelineLoading: Boolean,
    palette: PickerPalette,
    focusRequester: FocusRequester?,
    onPlay: () -> Unit,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(palette.surface)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusRing(RoundedCornerShape(11.dp))
            .clickable(onClick = onPlay)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Column(modifier = Modifier.width(if (ClockFormat.is24Hour) 52.dp else 68.dp)) {
            M3Text(hhmm(hit.start), color = palette.onSurface, fontSize = 13.sp)
            M3Text(hhmm(hit.stop), color = palette.muted, fontSize = 11.sp)
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hit.isNew) NewMark(Modifier.padding(end = 6.dp))
                M3Text(
                    listOfNotNull(hit.title, hit.episodeLine).joinToString(" · "),
                    color = palette.onSurface,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                PortalTag(portalName, Modifier.padding(end = 6.dp))
                M3Text(
                    text = buildString {
                        hit.channelNumber?.let { append("CH $it · ") }
                        append(hit.channelName)
                        if (programmeAiring(hit.start, hit.stop, now.epochSecond)) append("  ● ON NOW")
                    },
                    color = palette.muted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (channel != null) {
            Box(
                modifier = Modifier
                    .focusRing(RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                M3Text(if (open) "▲" else "▼", color = palette.accent, fontSize = 13.sp)
            }
        }
        if (timelineLoading && open && timeline == null) {
            CircularProgressIndicator(modifier = Modifier.width(16.dp).height(16.dp))
        }
    }
}

@Composable
private fun GuideTimeline(
    programmes: List<GuideProgramme>,
    now: Instant,
    palette: PickerPalette,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        if (programmes.isEmpty()) {
            M3Text("No guide data.", color = palette.muted, fontSize = 12.sp)
        }
        programmes.forEach { programme ->
            val airing = programmeAiring(programme.start, programme.stop, now.epochSecond)
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                M3Text(hhmm(programme.start), color = palette.muted, fontSize = 11.sp, modifier = Modifier.width(if (ClockFormat.is24Hour) 46.dp else 62.dp))
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    if (programme.isNew) NewMark(Modifier.padding(end = 6.dp))
                    M3Text(
                        text = listOfNotNull(programme.title, programme.episodeLine).joinToString(" · "),
                        color = palette.onSurface,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (airing) {
                    M3Text("● ON NOW", color = MaterialTheme.colorScheme.error, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun Centered(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier = modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { content() }
}

private fun hhmm(epochSeconds: Long): String = ClockFormat.format(Instant.ofEpochSecond(epochSeconds))
