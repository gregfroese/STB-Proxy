package cc.selfhosters.stbproxy.ui.ondemand

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed as rowItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.LocalNavRail
import cc.selfhosters.stbproxy.ui.LocalOpenDownloads
import cc.selfhosters.stbproxy.ui.common.AppChip
import cc.selfhosters.stbproxy.ui.common.BrowseRequests
import cc.selfhosters.stbproxy.ui.common.LandscapeCard
import cc.selfhosters.stbproxy.ui.common.PageHeader
import cc.selfhosters.stbproxy.ui.common.PillButton
import cc.selfhosters.stbproxy.ui.common.PortalFilterChips
import cc.selfhosters.stbproxy.ui.common.PosterCard
import cc.selfhosters.stbproxy.ui.common.RoundIconButton
import cc.selfhosters.stbproxy.ui.common.Shelf
import cc.selfhosters.stbproxy.ui.common.designSizes
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.common.posterArtHeight
import cc.selfhosters.stbproxy.ui.common.rememberRemovalFocus
import cc.selfhosters.stbproxy.ui.picker.SearchField
import cc.selfhosters.stbproxy.ui.picker.bleed
import cc.selfhosters.stbproxy.ui.picker.pickerPalette
import cc.selfhosters.stbproxy.ui.theme.Tokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * The On Demand destination, laid out like Home (the web's On Demand page): a hero for
 * the newest title, search and the portal filter, then shelves — Continue watching (one
 * tap plays; a long press offers Details and Remove…), Recently added and one per
 * category, each with See all. A search, or See all on TV, swaps the shelves for a
 * poster grid with the sort chips (Back returns to the shelf it came from); on a phone
 * See all pushes the category screen ([onOpenCategory]). A title opens its page
 * ([onOpenItem]); [onPlay] opens the player with a session Play started.
 */
@Composable
fun OnDemandScreen(
    onOpenCategory: (id: String, name: String, portal: String?) -> Unit,
    onOpenItem: (item: OnDemandItem, backLabel: String) -> Unit,
    onPlay: (OnDemandPlayStart) -> Unit,
    viewModel: OnDemandViewModel = viewModel(
        factory = OnDemandViewModel.factory(
            LocalAppContainer.current.apiClient,
            LocalAppContainer.current.sessionController,
            LocalAppContainer.current.onDemandChanges,
            overview = true,
            preferences = LocalAppContainer.current.viewerPreferences,
        ),
    ),
) {
    val play by rememberUpdatedState(onPlay)
    val context = LocalContext.current
    LaunchedEffect(viewModel) { viewModel.detail.playStarts.collect { play(it) } }
    LaunchedEffect(viewModel) { viewModel.quick.starts.collect { play(it) } }
    LaunchedEffect(viewModel) {
        viewModel.quick.errors.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }
    // A Home "See all" for new titles opens the grid.
    val request by BrowseRequests.onDemand.collectAsState()
    LaunchedEffect(request) {
        request?.let {
            viewModel.focusMemory.gridFrom = null
            viewModel.focusMemory.shelf = FocusMemory.GRID
            viewModel.focusMemory.item = null
            viewModel.apply(it)
            BrowseRequests.onDemand.value = null
        }
    }
    OnDemandBrowse(viewModel, onOpenCategory, onOpenItem)
}

/** Where TV focus goes back to (the title page and back, the grid and back). */
class FocusMemory {
    /** The shelf key of the card last focused, or [GRID] for the grid. */
    var shelf: String? = null
    var item: String? = null

    /** The shelf whose See all opened the grid (null: a search, or the hero). */
    var gridFrom: String? = null

    companion object {
        const val GRID = "\u0000grid"

        /** [item] for a shelf's See all card. */
        const val SEE_ALL = "\u0000seeall"
    }
}

@Composable
private fun OnDemandBrowse(
    viewModel: OnDemandViewModel,
    onOpenCategory: (id: String, name: String, portal: String?) -> Unit,
    onOpenItem: (item: OnDemandItem, backLabel: String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val list by viewModel.list.collectAsStateWithLifecycle()
    val heroState by viewModel.preview.collectAsStateWithLifecycle()
    val tv = isTvDevice()
    val palette = pickerPalette()
    val sizes = designSizes()
    val rail = LocalNavRail.current
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val memory = viewModel.focusMemory

    val shelvesView = state.showingShelves
    val hero = state.hero.takeIf { shelvesView }
    val shelves = state.shelves
    val continueItems = state.shownContinue.orEmpty()
    val headerItems = if (hero != null) 2 else 1

    val heroFocus = remember { FocusRequester() }
    // Phone: the hero arrives after the rows (it waits for Recently added), and the grid
    // keeps its first item in place, so it would land above the top: bring it into view.
    LaunchedEffect(hero != null) {
        if (!tv && hero != null && gridState.firstVisibleItemIndex == 1 && gridState.firstVisibleItemScrollOffset == 0) {
            gridState.scrollToItem(0)
        }
    }
    val restoreFocus = remember { FocusRequester() }
    var searchEditing by remember { mutableStateOf(false) }
    var contentFocused by remember { mutableStateOf(false) }
    var seeded by remember { mutableStateOf(false) }
    var gridSeeded by remember { mutableStateOf(false) }

    // TV: the search box stays while the cards below are swapped, so focus waits there
    // (a focused card that vanishes would drop focus onto the nav rail, which keeps it).
    // The focused card stays composed while scrolled off, so: scroll the box in, focus it, then swap.
    val searchFocus = remember { FocusRequester() }
    var searchParked by remember { mutableStateOf(false) }
    fun parkFocusThen(swap: () -> Unit) {
        if (!tv) return swap()
        scope.launch {
            gridState.scrollToItem(headerItems - 1)
            for (attempt in 0 until 10) {
                if (runCatching { searchFocus.requestFocus() }.isSuccess && searchParked) break
                delay(16)
            }
            swap()
        }
    }

    fun open(item: OnDemandItem) = onOpenItem(item, if (shelvesView) "On Demand" else state.gridTitle)
    fun seeAll(shelf: OnDemandShelf) {
        if (tv) {
            memory.gridFrom = shelf.key
            // The grid's first card is the one to focus (set before it composes).
            memory.shelf = FocusMemory.GRID
            memory.item = null
            gridSeeded = false
            parkFocusThen { viewModel.openGrid(shelf.category) }
        } else {
            onOpenCategory(shelf.category ?: ALL_ID, shelf.category?.let { shelf.title } ?: "All titles", state.portal)
        }
    }
    fun closeGrid() {
        // Back onto the See all card that opened the grid (a search: the hero).
        memory.shelf = memory.gridFrom
        memory.item = FocusMemory.SEE_ALL
        memory.gridFrom = null
        parkFocusThen {
            seeded = false
            viewModel.closeGrid()
        }
    }

    // Back: from the grid (a See all, a search) to the shelves; on TV, from the shelves to the nav rail.
    BackHandler(enabled = state.browse && !shelvesView) { closeGrid() }
    BackHandler(enabled = tv && shelvesView && contentFocused && rail != null) { runCatching { rail?.requestFocus() } }

    // A Continue watching card's long press: Details, or "Remove…" (focus then moves to a neighbour, or the hero).
    var menuFor by remember { mutableStateOf<OnDemandItem?>(null) }
    val removal = rememberRemovalFocus()
    menuFor?.let { item ->
        ContinueRemoveDialog(
            item = item,
            onRemove = { action ->
                viewModel.detail.remove(item, action)
                if (tv) removal.moveOff(continueItems.map(::itemKey), itemKey(item), fallback = heroFocus)
            },
            onDismiss = { menuFor = null },
            onDetails = { open(item) },
        )
    }

    suspend fun focusIn(target: FocusRequester): Boolean {
        repeat(20) {
            runCatching { target.requestFocus() }
            // Focus parked in the search box doesn't count: it has to reach the card.
            if (contentFocused && !searchParked) return true
            delay(50)
        }
        return false
    }

    if (tv) {
        // Entry, Back from a title page or from the grid: the card last focused (its shelf
        // scrolled in first), else the hero.
        val restoreShelf = memory.shelf
        val ready = when (restoreShelf) {
            null -> hero != null
            FocusMemory.GRID -> !shelvesView && list.items.isNotEmpty()
            CONTINUE_SHELF -> continueItems.isNotEmpty()
            else -> state.shelfItems[restoreShelf]?.items != null
        }
        LaunchedEffect(ready, shelvesView) {
            if (seeded || !ready || searchEditing) return@LaunchedEffect
            seeded = true
            if (restoreShelf == null || (restoreShelf != FocusMemory.GRID && !shelvesView)) {
                if (hero == null) return@LaunchedEffect
                focusIn(heroFocus)
                delay(300)
                gridState.scrollToItem(0)
                return@LaunchedEffect
            }
            if (restoreShelf == FocusMemory.GRID) {
                gridSeeded = true
                val index = list.items.indexOfFirst { itemKey(it) == memory.item }.coerceAtLeast(0)
                if (!focusIn(restoreFocus)) {
                    gridState.scrollToItem(headerItems + index)
                    delay(100)
                    focusIn(restoreFocus)
                }
                return@LaunchedEffect
            }
            val index = shelves.indexOfFirst { it.key == restoreShelf }
            if (index >= 0) gridState.scrollToItem(headerItems + index)
            delay(100)
            if (!focusIn(restoreFocus) && hero != null) focusIn(heroFocus)
        }
        // The grid a See all opened: focus its first title once it is in.
        LaunchedEffect(shelvesView, list.items.isNotEmpty()) {
            if (shelvesView || gridSeeded || searchEditing || list.items.isEmpty()) return@LaunchedEffect
            gridSeeded = true
            delay(50)
            focusIn(restoreFocus)
        }
    }
    // Phone: the grid pages on as its end scrolls into view.
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .collect { last -> if (!viewModel.state.value.showingShelves) viewModel.onRowFocus(last - 1) }
    }

    /** Is this card the one focus goes back to? (the first card of a remembered shelf without one). */
    fun restores(shelf: String, key: String, index: Int): Boolean =
        tv && memory.shelf == shelf && (memory.item == key || (index == 0 && memory.item == null))

    fun noteFocus(shelf: String, key: String) {
        memory.shelf = shelf
        memory.item = key
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding(),
    ) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(if (tv) 124.dp else 104.dp),
            modifier = Modifier
                .fillMaxSize()
                .onFocusChanged { contentFocused = it.hasFocus }
                .focusGroup(),
            contentPadding = PaddingValues(start = sizes.gutter, end = sizes.gutter, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(if (shelvesView) 0.dp else 20.dp),
            horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 12.dp),
        ) {
            if (hero != null) {
                item(key = "__hero__", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.bleed(sizes.gutter)) {
                        OnDemandHero(
                            item = hero,
                            state = heroState,
                            focus = heroFocus,
                            onPlay = {
                                val loaded = heroState.key == itemKey(hero)
                                val choice = if (loaded) heroState.buttons?.primary?.choice else quickPlayChoice(hero)
                                if (choice != null) viewModel.detail.play(choice) else open(hero)
                            },
                            onDetails = { open(hero) },
                            onFocused = {
                                memory.shelf = null
                                scope.launch {
                                    delay(250)
                                    gridState.animateScrollToItem(0)
                                }
                            },
                        )
                    }
                }
            }
            item(key = "__tools__", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.bleed(sizes.gutter)) {
                    BrowseTools(
                        state = state,
                        list = list,
                        withHero = hero != null,
                        onSearch = viewModel::onSearchChange,
                        onSearchEditing = { searchEditing = it },
                        onSort = viewModel::onSortChange,
                        onPortal = viewModel::onPortalChange,
                        onRefresh = viewModel::refresh,
                        onBack = ::closeGrid,
                        searchFocus = searchFocus,
                        onSearchFocused = { searchParked = it },
                    )
                }
            }
            if (shelvesView) {
                shelves.forEach { shelf ->
                    item(key = "shelf:${shelf.key}", span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.bleed(sizes.gutter)) {
                            when (shelf.kind) {
                                ShelfKind.CONTINUE -> Shelf("Continue watching", Modifier.padding(top = 18.dp)) {
                                    rowItemsIndexed(continueItems, key = { _, it -> itemKey(it) }) { i, item ->
                                        val key = itemKey(item)
                                        LandscapeCard(
                                            item = item,
                                            subtitle = continueSubtitle(item),
                                            progress = rowProgress(item),
                                            // One tap plays from where you are; the page is in the long press.
                                            onClick = { if (!viewModel.quick.play(item)) open(item) },
                                            onLongClick = { menuFor = item },
                                            onFocused = { noteFocus(shelf.key, key) },
                                            modifier = Modifier.focusRequester(removal.requesterFor(key)),
                                            focusRequester = if (restores(shelf.key, key, i)) restoreFocus else null,
                                        )
                                    }
                                }
                                else -> TitleShelf(
                                    shelf = shelf,
                                    load = state.shelfItems[shelf.key],
                                    onLoad = { viewModel.loadShelf(shelf) },
                                    onRetry = { viewModel.retryShelf(shelf) },
                                    onSeeAll = { seeAll(shelf) },
                                    onOpen = ::open,
                                    restoreItem = memory.item.takeIf { tv && memory.shelf == shelf.key },
                                    restoreFocus = restoreFocus,
                                    onFocused = { noteFocus(shelf.key, it) },
                                )
                            }
                        }
                    }
                }
            } else {
                titleGrid(
                    list = list,
                    emptyText = emptyListText(state.query, state.categoryName()),
                    onRetry = viewModel::retryList,
                    card = { index, item ->
                        val key = itemKey(item)
                        PosterCard(
                            item = item,
                            onClick = { open(item) },
                            width = null,
                            progress = rowProgress(item),
                            facts = factsLine(item),
                            focusRequester = if (restores(FocusMemory.GRID, key, index)) restoreFocus else null,
                            onFocused = {
                                noteFocus(FocusMemory.GRID, key)
                                viewModel.onRowFocus(index)
                            },
                        )
                    },
                )
            }
        }
    }
}

/**
 * Above the shelves or the grid. The grid gets a heading ("Search", "All titles" or the
 * category, with ‹ back to the shelves on a phone) and the sort chips; the shelves under
 * the hero just the search box and Refresh. Then the portal filter, indexing pills and
 * a failed load's Try again.
 */
@Composable
private fun BrowseTools(
    state: OnDemandUiState,
    list: TitleListState,
    withHero: Boolean,
    onSearch: (String) -> Unit,
    onSearchEditing: (Boolean) -> Unit,
    onSort: (OnDemandSort) -> Unit,
    onPortal: (String?) -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    searchFocus: FocusRequester,
    onSearchFocused: (Boolean) -> Unit,
) {
    val tv = isTvDevice()
    val sizes = designSizes()
    val palette = pickerPalette()
    val shelvesView = state.showingShelves
    // Phone: Downloads (when offered) is opened from here; the TV rail has it.
    val openDownloads = LocalOpenDownloads.current
    if (!shelvesView) {
        if (!tv) {
            Label(
                "‹ On Demand",
                Tokens.Text2,
                14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable(onClick = onBack)
                    .padding(start = sizes.gutter, end = sizes.gutter, top = 12.dp),
            )
        }
        val category = state.categories.firstOrNull { it.id == state.selected }
        PageHeader(
            title = state.gridTitle,
            subtitle = listOfNotNull(
                category?.let { categorySource(it, state.shownPortalCount) },
                list.total?.let { if (it == 1) "1 title" else "$it titles" },
            ).joinToString(" · ").ifEmpty { null },
        ) { RoundIconButton(Icons.Filled.Refresh, "Refresh", onRefresh) }
    } else if (!withHero) {
        PageHeader(title = "On Demand", subtitle = state.accountLabel) {
            openDownloads?.let { AppChip("Downloads", selected = false, onClick = it, leading = DownloadIcon) }
            RoundIconButton(Icons.Filled.Refresh, "Refresh", onRefresh)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = if (withHero) 6.dp else 0.dp)) {
        Box(Modifier.weight(1f).onFocusChanged { onSearchFocused(it.hasFocus) }) {
            SearchField(
                query = state.search,
                onQueryChange = onSearch,
                palette = palette,
                placeholder = if (shelvesView || state.selected == ALL_ID) "Search all titles…" else "Search ${state.categoryName()}…",
                onEditingChange = onSearchEditing,
                focusRequester = searchFocus,
            )
        }
        if (withHero) {
            openDownloads?.let { AppChip("Downloads", selected = false, onClick = it, leading = DownloadIcon, modifier = Modifier.padding(end = 8.dp)) }
            RoundIconButton(Icons.Filled.Refresh, "Refresh", onRefresh, modifier = Modifier.padding(end = sizes.gutter))
        }
    }
    PortalFilterChips(
        portals = state.portalOptions,
        selected = state.portal,
        onSelect = onPortal,
        modifier = Modifier.padding(vertical = 4.dp),
        contentPadding = PaddingValues(horizontal = sizes.gutter),
    )
    if (!shelvesView) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = sizes.gutter, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OnDemandSort.entries.forEach { option ->
                AppChip(label = option.label, selected = option == state.query.shownSort, onClick = { onSort(option) })
            }
        }
        searchHint(state.query, state.categoryName())?.let {
            Label(it, palette.muted, 12.sp, modifier = Modifier.padding(horizontal = sizes.gutter, vertical = 2.dp))
        }
    }
    StatusPills(state.portals, palette, Modifier.padding(top = 4.dp))
    state.error?.let { error ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = sizes.gutter, vertical = 6.dp),
        ) {
            Label(error, MaterialTheme.colorScheme.error, 13.sp, modifier = Modifier.weight(1f, fill = false))
            PillButton("Try again", onClick = onRefresh, modifier = Modifier.padding(start = 12.dp))
        }
    }
}

/**
 * A Recently added or category shelf: its posters once fetched ([onLoad] runs as it
 * first composes, i.e. comes near the screen), a placeholder the same height until
 * then, Try again if it failed, and nothing at all for a category with no titles.
 */
@Composable
private fun TitleShelf(
    shelf: OnDemandShelf,
    load: ShelfLoad?,
    onLoad: () -> Unit,
    onRetry: () -> Unit,
    onSeeAll: () -> Unit,
    onOpen: (OnDemandItem) -> Unit,
    /** The key of the card TV focus returns to on this shelf ([FocusMemory.SEE_ALL] for See all), or null. */
    restoreItem: String?,
    restoreFocus: FocusRequester,
    onFocused: (String) -> Unit,
) {
    LaunchedEffect(shelf.key, load == null) { if (load == null) onLoad() }
    val items = load?.items
    if (items != null && items.isEmpty()) return
    val sizes = designSizes()
    val artHeight = posterArtHeight()
    when {
        items != null -> {
            // The row's index of the card focus returns to (See all comes after the titles), or -1.
            val restore = when (restoreItem) {
                null -> -1
                FocusMemory.SEE_ALL -> items.size
                else -> items.indexOfFirst { itemKey(it) == restoreItem }.coerceAtLeast(0)
            }
            val rowState = rememberLazyListState(initialFirstVisibleItemIndex = (restore - 1).coerceAtLeast(0))
            // The row keeps its scroll (saved with the screen): make sure that card is laid out.
            LaunchedEffect(restore) {
                if (restore >= 0 && rowState.layoutInfo.visibleItemsInfo.none { it.index == restore }) {
                    rowState.scrollToItem((restore - 2).coerceAtLeast(0))
                }
            }
            Shelf(
                title = shelf.title,
                modifier = Modifier.padding(top = 18.dp),
                onSeeAll = onSeeAll,
                state = rowState,
                seeAllHeight = artHeight,
                seeAllFocus = restoreFocus.takeIf { restore == items.size },
            ) {
                rowItemsIndexed(items, key = { _, it -> itemKey(it) }) { i, item ->
                    PosterCard(
                        item = item,
                        onClick = { onOpen(item) },
                        progress = rowProgress(item),
                        facts = factsLine(item),
                        focusRequester = if (i == restore) restoreFocus else null,
                        onFocused = { onFocused(itemKey(item)) },
                    )
                }
            }
        }
        else -> Column(Modifier.padding(top = 18.dp)) {
            cc.selfhosters.stbproxy.ui.common.ShelfHeader(shelf.title)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(artHeight + 84.dp)
                    .padding(horizontal = sizes.gutter, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (load?.failed == true) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label("Couldn't load these titles", Tokens.Text3, 13.sp)
                        PillButton("Try again", onClick = onRetry, modifier = Modifier.padding(start = 12.dp))
                    }
                } else {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(artHeight)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Tokens.Surface1),
                    )
                }
            }
        }
    }
}

/** The title grid: a poster per title, the footer (more loading, the count, Try again), or [emptyText]. */
private fun LazyGridScope.titleGrid(
    list: TitleListState,
    emptyText: String,
    onRetry: () -> Unit,
    card: @Composable (Int, OnDemandItem) -> Unit,
) {
    when {
        list.total == null && list.error == null -> item(key = "__loading__", span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        list.total == 0 -> item(key = "__empty__", span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                Label(emptyText, Tokens.Text3, 14.sp)
            }
        }
        else -> {
            itemsIndexed(list.items, key = { _, it -> "t:" + itemKey(it) }) { index, item -> card(index, item) }
            item(key = "__footer__", span = { GridItemSpan(maxLineSpan) }) {
                ListFooter(list, pickerPalette(), onRetry)
            }
        }
    }
}
