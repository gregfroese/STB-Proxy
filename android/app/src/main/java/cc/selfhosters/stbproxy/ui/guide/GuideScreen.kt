package cc.selfhosters.stbproxy.ui.guide

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cc.selfhosters.stbproxy.R
import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.ZapScope
import cc.selfhosters.stbproxy.data.epg.ClockFormat
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.common.ALL_PORTALS_LABEL
import cc.selfhosters.stbproxy.ui.common.BrowseHeader
import cc.selfhosters.stbproxy.ui.common.BrowseMetaLine
import cc.selfhosters.stbproxy.ui.common.BrowseRefresh
import cc.selfhosters.stbproxy.ui.common.BrowseTab
import cc.selfhosters.stbproxy.ui.common.BrowseTabRow
import cc.selfhosters.stbproxy.ui.common.FilterOption
import cc.selfhosters.stbproxy.ui.common.FilterPanel
import cc.selfhosters.stbproxy.ui.common.FilterSection
import cc.selfhosters.stbproxy.ui.common.designSizes
import cc.selfhosters.stbproxy.ui.common.guideFiltersChanged
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.common.rememberBrowseFocus
import cc.selfhosters.stbproxy.ui.common.showPortalFilter
import cc.selfhosters.stbproxy.ui.common.tabStrip
import cc.selfhosters.stbproxy.ui.picker.ALL_GROUPS
import cc.selfhosters.stbproxy.ui.picker.FAVOURITES_TAB
import cc.selfhosters.stbproxy.ui.picker.liveLaunchScope
import cc.selfhosters.stbproxy.ui.picker.pickerPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** Which sheet / panel the Guide has open. */
private enum class GuidePanel { TIME, FILTER, MORE }

/**
 * The account-scoped Guide (`.scratch/ui-filters-prototype`, variant A): the title with
 * the Filter, one row of tabs — the time control (Now, Tonight, Later), All, ★ Favourites,
 * then each Block or Genre (past eight, behind More) — and the timeline grid for that
 * tab's channels. The Filter groups by Blocks or Genres, keeps to one portal (with two or
 * more) and hides channels without a guide. Searching programmes is the Search screen's.
 */
@Composable
fun GuideScreen(
    onChannelClick: (Channel, ZapScope) -> Unit,
    viewModel: GuideViewModel = viewModel(
        factory = GuideViewModel.factory(
            apiClient = LocalAppContainer.current.apiClient,
            session = LocalAppContainer.current.sessionController,
            viewerPreferences = LocalAppContainer.current.viewerPreferences,
        ),
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isTv = isTvDevice()
    val palette = pickerPalette()
    val sizes = designSizes()
    val scope = rememberCoroutineScope()
    val browseFocus = rememberBrowseFocus()

    var now by remember { mutableStateOf(Instant.now()) }
    // Whether the TV grid has taken focus since the Guide opened (it does so once).
    var gridFocused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = Instant.now()
        }
    }
    // Coming back after a while (the screen, or the app): the lineup and grid again.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.refreshIfStale() }
    }

    val view = remember(state.groupMode, state.blocks, state.channels, state.portalPref, state.activeTab) {
        guideTabView(state.groupMode, state.blocks, state.channels, state.portalPref, state.activeTab)
    }
    val mode = view.mode
    val activeTab = view.active
    val nowSec = now.epochSecond
    val zone = ZoneId.systemDefault()
    val window = shownGridWindow(state.gridPage, nowSec)
    val shown = if (state.hideNoGuide) withGuide(view.channels, state.grid, state.gridEmpty) else view.channels

    // Back on another tab: to All; on All, the default (leave the Guide).
    BackHandler(enabled = activeTab != ALL_GROUPS) { viewModel.onTabSelected(ALL_GROUPS) }

    var panel by remember { mutableStateOf<GuidePanel?>(null) }
    fun closePanel() {
        val was = panel
        panel = null
        if (isTv) scope.launch { if (was == GuidePanel.FILTER) browseFocus.focusFilter() else browseFocus.focusTabs() }
    }
    val strip = tabStrip(guideFixedTabs(), guideGroupTabs(view), activeTab)
    val groupByOffered = state.blocks.isNotEmpty()
    val pages = guidePageChips(state.gridPage, nowSec, zone)
    when (panel) {
        GuidePanel.TIME -> FilterPanel(
            title = "Time",
            sections = listOf(
                FilterSection(
                    null,
                    pages.map { FilterOption(it.start?.toString() ?: "now", it.label) },
                    pages.firstOrNull { it.selected }?.let { it.start?.toString() ?: "now" }.orEmpty(),
                    { key -> viewModel.showGridPage(key.toLongOrNull()) },
                    list = true,
                ),
            ),
            onDismiss = ::closePanel,
            closeOnSelect = true,
        )
        GuidePanel.FILTER -> FilterPanel(
            title = "Filter",
            sections = listOfNotNull(
                FilterSection(
                    "Group channels by",
                    listOf(FilterOption(GroupMode.BLOCKS.name, "Blocks"), FilterOption(GroupMode.GENRES.name, "Genres")),
                    mode.name,
                    { viewModel.onGroupModeChange(GroupMode.valueOf(it)) },
                ).takeIf { groupByOffered },
                FilterSection(
                    "Portal",
                    listOf(FilterOption("", ALL_PORTALS_LABEL)) + view.portals.map { FilterOption(it.id, it.name) },
                    view.portal.orEmpty(),
                    { viewModel.onPortalChange(it.ifEmpty { null }) },
                ).takeIf { showPortalFilter(view.portals) },
                FilterSection(
                    "Channels without a guide",
                    listOf(FilterOption("show", "Show"), FilterOption("hide", "Hide")),
                    if (state.hideNoGuide) "hide" else "show",
                    { viewModel.onHideNoGuide(it == "hide") },
                ),
            ),
            onDismiss = ::closePanel,
        )
        GuidePanel.MORE -> FilterPanel(
            title = if (mode == GroupMode.GENRES) "Genres" else "Blocks",
            sections = listOf(
                FilterSection(null, strip.more.map { FilterOption(it.key, it.label, it.count) }, activeTab, { viewModel.onTabSelected(it) }, list = true),
            ),
            onDismiss = ::closePanel,
            closeOnSelect = true,
        )
        null -> Unit
    }

    val ready = !state.loading && state.error == null
    val meta = guideMeta(shown.size.takeIf { ready && state.channels.isNotEmpty() }, state.guideLoadedAt, nowSec)
    val timeLabel = guideTimeLabel(state.gridPage, nowSec, zone, ::hhmm)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding(),
    ) {
        BrowseHeader(
            title = stringResource(R.string.guide_title),
            meta = meta,
            filterChanged = guideFiltersChanged(mode == GroupMode.GENRES, groupByOffered, view.portal, state.hideNoGuide),
            onFilter = { panel = GuidePanel.FILTER },
            focus = browseFocus,
        )
        BrowseTabRow(
            strip = strip,
            selected = activeTab,
            onSelect = viewModel::onTabSelected,
            onMore = { panel = GuidePanel.MORE },
            focus = browseFocus,
            leading = BrowseTab("\u0000time", timeLabel),
            onLeading = { panel = GuidePanel.TIME },
            starred = FAVOURITES_TAB,
            modifier = Modifier.padding(top = if (isTv) 10.dp else 2.dp, bottom = if (isTv) 8.dp else 0.dp),
        )
        if (!isTv) BrowseMetaLine(meta)
        state.error?.let { message ->
            Column(
                Modifier.fillMaxWidth().padding(horizontal = sizes.gutter, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                M3Text(message, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                Button(onClick = { viewModel.refresh() }, modifier = Modifier.padding(top = 8.dp)) { M3Text("Retry") }
            }
        }
        if (state.loading) {
            Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }
        if (!ready) return@Column
        LaunchedEffect(view.channels, window, state.gridWindow == null) {
            viewModel.loadGrid(view.channels, window, wholeLineup = activeTab == ALL_GROUPS && view.portal == null)
        }
        BrowseRefresh(refreshing = state.refreshing, onRefresh = viewModel::pullRefresh) {
            if (shown.isEmpty() && !state.gridLoading) {
                // Pull-to-refresh needs something scrollable under it.
                Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), contentAlignment = Alignment.TopCenter) {
                    M3Text(
                        when {
                            activeTab == FAVOURITES_TAB && view.channels.isEmpty() -> "No favourites yet. Channels you star show up here."
                            view.channels.isEmpty() -> "No channels here."
                            else -> "No guide for these channels in this window."
                        },
                        color = palette.muted,
                        fontSize = 14.sp,
                    )
                }
                return@BrowseRefresh
            }
            GuideGrid(
                channels = shown,
                window = state.gridWindow,
                grid = state.grid,
                loading = state.gridLoading,
                error = state.gridError,
                nowSec = nowSec,
                onPlay = { channel ->
                    val favourites = shown.takeIf { activeTab == FAVOURITES_TAB }
                    onChannelClick(channel, liveLaunchScope(mode, channel, activeTab, view.portal, favourites))
                },
                modifier = Modifier.fillMaxSize(),
                // TV: focus starts in the grid (the first channel, what's on now), once;
                // a later tab change mustn't pull it off the tabs.
                autoFocus = !gridFocused,
                onAutoFocused = { gridFocused = true },
            )
        }
    }
}

private fun hhmm(epochSeconds: Long): String = ClockFormat.format(Instant.ofEpochSecond(epochSeconds))
