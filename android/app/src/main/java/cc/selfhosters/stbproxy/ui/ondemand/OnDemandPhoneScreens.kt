package cc.selfhosters.stbproxy.ui.ondemand

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.flow.distinctUntilChanged
import cc.selfhosters.stbproxy.ui.common.designSizes
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.theme.Tokens
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cc.selfhosters.stbproxy.data.OnDemandChanges
import cc.selfhosters.stbproxy.data.SessionController
import cc.selfhosters.stbproxy.data.model.OnDemandDetail
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.data.network.ApiClient
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.common.ScreenGutter
import cc.selfhosters.stbproxy.ui.picker.PickerPalette
import cc.selfhosters.stbproxy.ui.picker.SearchField
import cc.selfhosters.stbproxy.ui.picker.pickerPalette
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import cc.selfhosters.stbproxy.data.model.OnDemandCategory

/**
 * Phone: one category's titles, below the On Demand screen. "‹ On Demand", the
 * category's name, a search scoped to it, the sort chips and an infinite list, kept to
 * [portal]'s titles when the portal filter chose one. The bottom nav is hidden here (it
 * isn't a top-level destination).
 */
@Composable
fun OnDemandCategoryScreen(
    category: String,
    name: String,
    portal: String?,
    onBack: () -> Unit,
    onOpenItem: (item: OnDemandItem, backLabel: String) -> Unit,
) {
    val container = LocalAppContainer.current
    val viewModel: OnDemandViewModel = viewModel(
        key = "ondemand-category:$category:${portal.orEmpty()}",
        factory = OnDemandViewModel.factory(
            container.apiClient,
            container.sessionController,
            container.onDemandChanges,
            overview = false,
            category = category,
            portal = portal,
        ),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val list by viewModel.list.collectAsStateWithLifecycle()
    val palette = pickerPalette()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding(),
    ) {
        BackLink("‹ On Demand", palette, onBack)
        Label(
            name,
            palette.onSurface,
            22.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 3,
            modifier = Modifier.padding(horizontal = ScreenGutter, vertical = 4.dp),
        )
        SearchField(
            query = state.search,
            onQueryChange = viewModel::onSearchChange,
            palette = palette,
            placeholder = "Search $name…",
        )
        SortChips(shown = state.query.shownSort, onSort = viewModel::onSortChange, palette = palette)
        searchHint(state.query, name)?.let {
            Label(it, palette.muted, 11.sp, modifier = Modifier.padding(horizontal = ScreenGutter, vertical = 2.dp))
        }
        Box(modifier = Modifier.weight(1f)) {
            PhoneTitleList(
                list = list,
                emptyText = emptyListText(state.query, name),
                palette = palette,
                onRowVisible = viewModel::onRowFocus,
                onRetry = viewModel::retryList,
                onOpen = { onOpenItem(it, name) },
            )
        }
    }
}

/**
 * The phone detail page's state: one title's [TitleDetailController], refetched when
 * its viewer state changes (back from the player, Mark watched).
 */
class OnDemandDetailViewModel(
    private val api: ApiClient,
    session: SessionController,
    changes: OnDemandChanges,
    private val portal: String,
    private val id: String,
) : ViewModel() {

    val detail = TitleDetailController(api, viewModelScope, changes, session::reportUnauthorized)

    /** Names for the title's category chips. */
    val categories: StateFlow<List<OnDemandCategory>> = CategoryDirectory.categories

    init {
        detail.load(portal, id)
        viewModelScope.launch { CategoryDirectory.ensureLoaded(api) }
        viewModelScope.launch {
            changes.changes.collect { key ->
                if (key == OnDemandChanges.ALL) detail.refreshShown() else detail.refresh(key)
            }
        }
    }

    /** Try again after the page failed to load. */
    fun reload() = detail.load(portal, id)

    companion object {
        fun factory(
            api: ApiClient,
            session: SessionController,
            changes: OnDemandChanges,
            portal: String,
            id: String,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { OnDemandDetailViewModel(api, session, changes, portal, id) }
        }
    }
}

/**
 * Phone: a title's full-screen detail page, "‹ Back to <category|results>": the
 * poster, its portal, title and facts, a full-width Play/Resume with Start over and Mark
 * watched, inline errors, a Series' Season chips and Episodes, then the description,
 * genre tags and credits. [onPlay] opens the player with the started
 * session (ticket 15).
 */
@Composable
fun OnDemandItemScreen(
    portal: String,
    id: String,
    backLabel: String,
    onBack: () -> Unit,
    onPlay: (OnDemandPlayStart) -> Unit,
    /** A category chip: that category's titles in On Demand. */
    onOpenCategory: (id: String, name: String) -> Unit = { _, _ -> },
) {
    val container = LocalAppContainer.current
    val viewModel: OnDemandDetailViewModel = viewModel(
        key = "ondemand-item:$portal/$id",
        factory = OnDemandDetailViewModel.factory(
            container.apiClient,
            container.sessionController,
            container.onDemandChanges,
            portal,
            id,
        ),
    )
    val state by viewModel.detail.state.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val play by rememberUpdatedState(onPlay)
    LaunchedEffect(viewModel) { viewModel.detail.playStarts.collect { play(it) } }
    FollowDownloads(viewModel.detail)
    val palette = pickerPalette()
    val actions = remember(viewModel) {
        TitleDetailActions(
            onPlay = viewModel.detail::play,
            onToggleWatched = viewModel.detail::toggleWatched,
            onRetry = viewModel.detail::retry,
            onSeason = viewModel.detail::selectSeason,
            onDownload = viewModel.detail::downloadMovie,
            onDownloadSeason = viewModel.detail::downloadSeason,
            onCancelDownload = viewModel.detail::cancelMovieDownload,
            onRemove = viewModel.detail::remove,
            onMarkEpisode = viewModel.detail::markEpisode, onMarkSeason = viewModel.detail::markSeason,
        )
    }

    val tv = isTvDevice()
    val entry = remember { FocusRequester() }
    // TV does not auto-focus: land on Play once the title is in.
    if (tv) {
        LaunchedEffect(state.buttons != null) {
            if (state.buttons != null) runCatching { entry.requestFocus() }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        state.item?.let { TitleBackdrop(it.poster, it.name, Modifier.fillMaxWidth().height(if (tv) 540.dp else 460.dp)) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
    ) {
        BackLink("‹ Back to $backLabel", palette, onBack)
        val item = state.item
        when {
            item != null -> TitleDetailBody(
                item = item,
                state = state,
                palette = palette,
                actions = actions,
                tv = tv,
                entry = entry,
                posterWidth = if (tv) 150.dp else 120.dp,
                categories = categories,
                onCategory = { onOpenCategory(it.id, it.name) },
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = designSizes().gutter, vertical = 8.dp),
            )
            state.loadError != null -> Centered {
                Label(state.loadError.orEmpty(), MaterialTheme.colorScheme.error, 14.sp)
                Button(onClick = viewModel::reload) { Text("Try again") }
            }
            else -> Centered { CircularProgressIndicator() }
        }
    }
    }
}

@Composable
private fun BackLink(text: String, palette: PickerPalette, onBack: () -> Unit) {
    Label(
        text,
        Tokens.Text2,
        14.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clickable(onClick = onBack)
            .padding(horizontal = designSizes().gutter, vertical = 14.dp),
    )
}

/** A detail as the list item it extends. */
internal fun OnDemandDetail.asItem(): OnDemandItem = OnDemandItem(
    portal = portal,
    id = id,
    kind = kind,
    name = name,
    portalName = portalName,
    year = year,
    rating = rating,
    added = added,
    poster = poster,
    progress = progress,
    upNext = upNext,
    hd = hd,
    votes = votes,
)

/** A phone title list with infinite scroll: the next page loads as the end comes into view. */
@Composable
internal fun PhoneTitleList(
    list: TitleListState,
    emptyText: String,
    palette: PickerPalette,
    onRowVisible: (Int) -> Unit,
    onRetry: () -> Unit,
    onOpen: (OnDemandItem) -> Unit,
) {
    when {
        list.total == null && list.error == null -> Centered { CircularProgressIndicator() }
        list.total == 0 -> Centered { Label(emptyText, palette.muted, 14.sp) }
        else -> {
            val listState = rememberLazyListState()
            LaunchedEffect(listState) {
                snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                    .distinctUntilChanged()
                    .collect(onRowVisible)
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(list.items, key = ::itemKey) { item ->
                    TitleRow(
                        item = item,
                        palette = palette,
                        continueRow = false,
                        selected = false,
                        onClick = { onOpen(item) },
                    )
                }
                item(key = "__footer__") { ListFooter(list, palette, onRetry) }
            }
        }
    }
}
