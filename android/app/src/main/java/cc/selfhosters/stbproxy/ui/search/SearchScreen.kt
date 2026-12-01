package cc.selfhosters.stbproxy.ui.search

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cc.selfhosters.stbproxy.data.RecentChannels
import cc.selfhosters.stbproxy.data.ZapScope
import cc.selfhosters.stbproxy.data.epg.ClockFormat
import cc.selfhosters.stbproxy.data.epg.resolvedFor
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.GuideHit
import cc.selfhosters.stbproxy.data.epg.episodeLine
import cc.selfhosters.stbproxy.ui.common.NewMark
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.LocalNavRail
import cc.selfhosters.stbproxy.ui.common.FilterOption
import cc.selfhosters.stbproxy.ui.common.FilterPanel
import cc.selfhosters.stbproxy.ui.common.FilterSection
import cc.selfhosters.stbproxy.ui.common.HistoryIcon
import cc.selfhosters.stbproxy.ui.common.LiveBadge
import cc.selfhosters.stbproxy.ui.common.MetaTextButton
import cc.selfhosters.stbproxy.ui.common.PortalTag
import cc.selfhosters.stbproxy.ui.common.PosterCard
import cc.selfhosters.stbproxy.ui.common.Shelf
import cc.selfhosters.stbproxy.ui.common.ShowTile
import cc.selfhosters.stbproxy.ui.common.TuneIcon
import cc.selfhosters.stbproxy.ui.common.TvEditable
import cc.selfhosters.stbproxy.ui.common.designSizes
import cc.selfhosters.stbproxy.ui.common.focusRing
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.guide.GuideMode
import cc.selfhosters.stbproxy.ui.guide.ProgrammeDetails
import cc.selfhosters.stbproxy.ui.guide.channelKey
import cc.selfhosters.stbproxy.ui.ondemand.factsLine
import cc.selfhosters.stbproxy.ui.ondemand.rowProgress
import cc.selfhosters.stbproxy.ui.picker.portalLabel
import cc.selfhosters.stbproxy.ui.theme.Inter
import cc.selfhosters.stbproxy.ui.theme.Tokens
import kotlinx.coroutines.delay
import java.time.Instant

/**
 * Search (`.scratch/ui-filters-prototype`, variant C's tab): one field — "Channels,
 * programmes, titles" — over three sections: Channels (the lineup's, by name or number,
 * as show tiles with what's on), Programmes (the Guide's search: on now first, which
 * plays; later ones open their details as the Guide does) and On Demand titles (when
 * On Demand is on; a title opens its page). An empty field lists this Account's recent
 * searches on this device. The tune icon picks how programme titles match.
 */
@Composable
fun SearchScreen(
    onPlay: (Channel, ZapScope) -> Unit,
    onOpenTitle: (OnDemandItem) -> Unit,
    viewModel: SearchViewModel = viewModel(
        factory = SearchViewModel.factory(
            LocalAppContainer.current.apiClient,
            LocalAppContainer.current.epgRepository,
            LocalAppContainer.current.sessionController,
        ),
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val container = LocalAppContainer.current
    val tv = isTvDevice()
    val sizes = designSizes()
    val onDemand by container.onDemandAvailability.enabled.collectAsStateWithLifecycle()
    LaunchedEffect(onDemand) { viewModel.setOnDemand(onDemand) }
    val accounts by container.accountStore.state.collectAsStateWithLifecycle()
    val account = accounts.activeUsername
    val searchesByAccount by container.recentSearches.byAccount.collectAsStateWithLifecycle()
    // Loads this Account's list into byAccount (once per Account).
    LaunchedEffect(account) { container.recentSearches.searches(account) }
    val recent = searchesByAccount[RecentChannels.accountKey(account)].orEmpty()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.refreshIfStale() }
    }
    val now by produceState(Instant.now()) {
        while (true) {
            delay(30_000)
            value = Instant.now()
        }
    }
    val nowSec = now.epochSecond

    val query = state.query.trim()
    val channels = remember(state.lineup, query) { searchChannels(state.lineup, query) }
    val programmes = remember(state.hits, nowSec) { programmeSections(state.hits, nowSec) }
    val remote = asksServer(query)
    // Each programme group shows its first few until "Show all" (a new query folds them again).
    var showAllOnNow by remember(state.searched) { mutableStateOf(false) }
    var showAllLater by remember(state.searched) { mutableStateOf(false) }
    val settled = !remote || (!state.programmesLoading && !state.titlesLoading && state.searched == query)

    fun keepSearch() = container.recentSearches.record(account, query)
    fun label() = "Search: “$query”"
    fun playChannel(channel: Channel) {
        keepSearch()
        onPlay(channel, ZapScope.Channels(channels.map(::channelKey), label()))
    }
    var details by remember { mutableStateOf<Pair<Channel, GuideHit>?>(null) }
    fun openHit(hit: GuideHit) {
        val channel = hitChannel(hit, state.lineup) ?: return
        keepSearch()
        if (hit.start <= nowSec && hit.stop > nowSec) {
            val airing = programmes.onNow.mapNotNull { hitChannel(it, state.lineup) }.distinctBy(::channelKey)
            onPlay(channel, ZapScope.Channels(airing.map(::channelKey), label()))
        } else {
            details = channel to hit
        }
    }
    details?.let { (channel, hit) ->
        ProgrammeDetails(
            channel = channel,
            programme = hitProgramme(hit),
            nowSec = nowSec,
            onWatch = {
                details = null
                onPlay(channel, ZapScope.Channels(listOf(channelKey(channel)), label()))
            },
            onDismiss = { details = null },
        )
    }

    // The tune icon: how programme titles match.
    var matching by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }
    val tuneFocus = remember { FocusRequester() }
    if (matching) {
        FilterPanel(
            title = "Programmes match",
            sections = listOf(
                FilterSection(null, SEARCH_MODES.map { FilterOption(it.first.name, it.second) }, state.mode.name, { viewModel.onModeChange(GuideMode.valueOf(it)) }, list = true),
            ),
            onDismiss = {
                matching = false
                if (tv) runCatching { tuneFocus.requestFocus() }
            },
            closeOnSelect = true,
        )
    }

    // Entering: the field has focus (a phone's keyboard comes up while it is empty; on
    // TV, OK on it brings the keyboard).
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        repeat(10) {
            if (runCatching { fieldFocus.requestFocus() }.isSuccess) {
                if (!tv && state.query.isEmpty()) keyboard?.show()
                return@LaunchedEffect
            }
            delay(50)
        }
    }
    // TV Back from the results: up to the nav rail, as the other screens do.
    val rail = LocalNavRail.current
    var contentFocused by remember { mutableStateOf(false) }
    BackHandler(enabled = tv && contentFocused && rail != null) { runCatching { rail?.requestFocus() } }

    Column(
        Modifier
            .fillMaxSize()
            .background(Tokens.Bg)
            .safeDrawingPadding(),
    ) {
        Text(
            "Search",
            color = Tokens.Text1,
            fontSize = if (tv) 22.sp else 28.sp,
            fontWeight = if (tv) FontWeight.Bold else FontWeight.ExtraBold,
            modifier = Modifier.padding(start = sizes.gutter, end = sizes.gutter, top = if (tv) 20.dp else 12.dp, bottom = 8.dp),
        )
        SearchBox(
            query = state.query,
            onQueryChange = viewModel::onQueryChange,
            onSearch = {
                if (query.isNotEmpty()) keepSearch()
                viewModel.searchNow()
            },
            modeChanged = state.mode != GuideMode.WORDS,
            onTune = { matching = true },
            fieldFocus = fieldFocus,
            tuneFocus = tuneFocus,
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .onFocusChanged { contentFocused = it.hasFocus }
                .focusGroup(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 18.dp),
        ) {
            if (query.isEmpty()) {
                if (recent.isEmpty()) {
                    item(key = "hint") { Hint("Search your channels, what's on and coming up, and On Demand.") }
                } else {
                    item(key = "recent-head") {
                        Row(Modifier.fillMaxWidth().padding(start = sizes.gutter, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Recent searches", color = Tokens.Text1, fontSize = sizes.shelfTitle, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            MetaTextButton("Clear", { container.recentSearches.clear(account) })
                        }
                    }
                    items(recent, key = { "recent:$it" }) { text ->
                        RecentRow(text) { viewModel.onQueryChange(text); viewModel.searchNow() }
                    }
                }
                return@LazyColumn
            }
            if (channels.isNotEmpty()) {
                item(key = "channels") {
                    Shelf("Channels") {
                        items(channels, key = { "c:" + channelKey(it) }) { channel ->
                            ShowTile(
                                channel = channel,
                                nowNext = state.nowNext.resolvedFor(channel.epgId, now),
                                onClick = { playChannel(channel) },
                                now = now,
                            )
                        }
                    }
                }
            }
            if (remote) {
                if (!programmes.isEmpty) {
                    item(key = "programmes-head") { SectionTitle("Programmes") }
                    if (programmes.onNow.isNotEmpty()) {
                        item(key = "onnow") { SubTitle("On now") }
                        items(shownHits(programmes.onNow, showAllOnNow), key = { "n:${it.portal}:${it.channelId}:${it.start}" }) { hit ->
                            ProgrammeRow(hit, state.lineup, nowSec) { openHit(hit) }
                        }
                        moreHits(programmes.onNow.size, showAllOnNow)?.let { label ->
                            item(key = "onnow-all") { ShowAllRow(label) { showAllOnNow = true } }
                        }
                    }
                    if (programmes.later.isNotEmpty()) {
                        item(key = "later") { SubTitle("Later") }
                        items(shownHits(programmes.later, showAllLater), key = { "l:${it.portal}:${it.channelId}:${it.start}" }) { hit ->
                            ProgrammeRow(hit, state.lineup, nowSec) { openHit(hit) }
                        }
                        moreHits(programmes.later.size, showAllLater)?.let { label ->
                            item(key = "later-all") { ShowAllRow(label) { showAllLater = true } }
                        }
                    }
                }
                state.programmesError?.let { error -> item(key = "perr") { Hint(error, Tokens.Live) } }
                if (state.titles.isNotEmpty()) {
                    item(key = "titles") {
                        Shelf(if (state.titlesTotal > state.titles.size) "On Demand · ${state.titlesTotal}" else "On Demand") {
                            items(state.titles, key = { "t:${it.portal}:${it.id}" }) { item ->
                                PosterCard(
                                    item = item,
                                    onClick = {
                                        keepSearch()
                                        onOpenTitle(item)
                                    },
                                    progress = rowProgress(item),
                                    facts = factsLine(item),
                                )
                            }
                        }
                    }
                }
                state.titlesError?.let { error -> item(key = "terr") { Hint(error, Tokens.Live) } }
                if (!settled) {
                    item(key = "loading") {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                        }
                    }
                }
            }
            if (nothingFound(channels, programmes, state.titles.size, settled) && state.programmesError == null) {
                item(key = "none") { Hint("Nothing matches “$query”.") }
            }
        }
    }
}

/** The field: a search icon, the text, a clear ×, and the tune icon (how programmes match). */
@Composable
private fun SearchBox(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    modeChanged: Boolean,
    onTune: () -> Unit,
    fieldFocus: FocusRequester,
    tuneFocus: FocusRequester,
) {
    val tv = isTvDevice()
    val sizes = designSizes()
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = sizes.gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvEditable(
            modifier = Modifier
                .weight(1f)
                .then(if (tv) Modifier.widthIn(max = 720.dp).focusRequester(fieldFocus) else Modifier),
            shape = shape,
        ) { hooks ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(shape)
                    .background(Tokens.Surface2)
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = Tokens.Text3, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                    if (query.isEmpty()) Text("Channels, programmes, titles", color = Tokens.Text3, fontSize = 15.sp, maxLines = 1)
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(color = Tokens.Text1, fontSize = 15.sp, fontFamily = Inter),
                        cursorBrush = SolidColor(Tokens.Accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            onSearch()
                            hooks.onImeAction()
                        }),
                        modifier = hooks.modifier
                            .fillMaxWidth()
                            .then(if (!tv) Modifier.focusRequester(fieldFocus) else Modifier),
                    )
                }
                if (query.isNotEmpty() && !tv) {
                    FieldIcon(onClick = { onQueryChange("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = Tokens.Text2, modifier = Modifier.size(20.dp))
                    }
                }
                if (!tv) {
                    FieldIcon(onClick = onTune, dot = modeChanged) {
                        Icon(TuneIcon, contentDescription = "Programmes match", tint = Tokens.Text2, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        if (tv) {
            // TV: the tune icon sits beside the field (inside, it would split its focus box).
            Spacer(Modifier.width(12.dp))
            var focused by remember { mutableStateOf(false) }
            Box(
                Modifier
                    .size(48.dp)
                    .focusRequester(tuneFocus)
                    .onFocusChanged { focused = it.isFocused }
                    .clip(CircleShape)
                    .background(if (focused) Color.White else Tokens.Glass)
                    .clickable(onClick = onTune),
                contentAlignment = Alignment.Center,
            ) {
                Icon(TuneIcon, contentDescription = "Programmes match", tint = if (focused) Tokens.Bg else Tokens.Text1, modifier = Modifier.size(22.dp))
                if (modeChanged) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(7.dp).clip(CircleShape).background(Tokens.Accent))
            }
        }
    }
}

@Composable
private fun FieldIcon(onClick: () -> Unit, dot: Boolean = false, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .focusProperties { canFocus = false }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
        if (dot) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(7.dp).clip(CircleShape).background(Tokens.Accent))
    }
}

@Composable
private fun RecentRow(text: String, onClick: () -> Unit) {
    val sizes = designSizes()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = sizes.gutter - 8.dp)
            .clip(RoundedCornerShape(10.dp))
            .focusRing(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(HistoryIcon, contentDescription = null, tint = Tokens.Text3, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, color = Tokens.Text1, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One programme hit: its time, title, channel and portal, LIVE while it airs. */
@Composable
private fun ProgrammeRow(hit: GuideHit, lineup: List<Channel>, nowSec: Long, onClick: () -> Unit) {
    val sizes = designSizes()
    val channel = hitChannel(hit, lineup)
    val airing = hit.start <= nowSec && hit.stop > nowSec
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = sizes.gutter)
            .clip(shape)
            .background(Tokens.Surface1)
            .focusRing(shape)
            .clickable(enabled = channel != null, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.width(if (ClockFormat.is24Hour) 50.dp else 66.dp)) {
            Text(hhmm(hit.start), color = Tokens.Text1, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(hhmm(hit.stop), color = Tokens.Text3, fontSize = 11.sp)
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hit.isNew) NewMark(Modifier.padding(end = 6.dp))
                Text(
                    listOfNotNull(hit.title, hit.episodeLine).joinToString(" · "),
                    color = Tokens.Text1,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOfNotNull(hit.channelNumber?.let { "CH $it" }, hit.channelName).joinToString(" · "),
                    color = Tokens.Text2,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                channel?.let { PortalTag(portalLabel(it), Modifier.padding(start = 6.dp)) }
            }
        }
        if (airing) LiveBadge()
    }
}

/** "Show all 23" under a folded programme group. */
@Composable
private fun ShowAllRow(label: String, onClick: () -> Unit) {
    val sizes = designSizes()
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .padding(horizontal = sizes.gutter - 8.dp)
            .clip(shape)
            .focusRing(shape)
            .clickable(onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(label, color = Tokens.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SectionTitle(text: String) {
    val sizes = designSizes()
    Text(text, color = Tokens.Text1, fontSize = sizes.shelfTitle, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = sizes.gutter))
}

@Composable
private fun SubTitle(text: String) {
    Text(
        text.uppercase(),
        color = Tokens.Text3,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(horizontal = designSizes().gutter),
    )
}

@Composable
private fun Hint(text: String, color: Color = Tokens.Text3) {
    Text(text, color = color, fontSize = 14.sp, modifier = Modifier.padding(horizontal = designSizes().gutter, vertical = 8.dp))
}

private fun hhmm(epochSeconds: Long): String = ClockFormat.format(Instant.ofEpochSecond(epochSeconds))
