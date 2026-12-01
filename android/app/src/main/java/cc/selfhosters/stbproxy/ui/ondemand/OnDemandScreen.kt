package cc.selfhosters.stbproxy.ui.ondemand

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.LocalNavRail
import cc.selfhosters.stbproxy.ui.LocalOpenDownloads
import cc.selfhosters.stbproxy.ui.common.ALL_PORTALS_LABEL
import cc.selfhosters.stbproxy.ui.common.BrowseHeader
import cc.selfhosters.stbproxy.ui.common.BrowseMetaLine
import cc.selfhosters.stbproxy.ui.common.BrowseRefresh
import cc.selfhosters.stbproxy.ui.common.BrowseRequests
import cc.selfhosters.stbproxy.ui.common.BrowseTabRow
import cc.selfhosters.stbproxy.ui.common.FilterOption
import cc.selfhosters.stbproxy.ui.common.FilterPanel
import cc.selfhosters.stbproxy.ui.common.FilterSection
import cc.selfhosters.stbproxy.ui.common.LandscapeCard
import cc.selfhosters.stbproxy.ui.common.MetaTextButton
import cc.selfhosters.stbproxy.ui.common.PillButton
import cc.selfhosters.stbproxy.ui.common.PosterCard
import cc.selfhosters.stbproxy.ui.common.Shelf
import cc.selfhosters.stbproxy.ui.common.designSizes
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.common.onDemandFiltersChanged
import cc.selfhosters.stbproxy.ui.common.posterArtHeight
import cc.selfhosters.stbproxy.ui.common.rememberBrowseFocus
import cc.selfhosters.stbproxy.ui.common.rememberRemovalFocus
import cc.selfhosters.stbproxy.ui.common.showPortalFilter
import cc.selfhosters.stbproxy.ui.common.tabStrip
import cc.selfhosters.stbproxy.ui.picker.bleed
import cc.selfhosters.stbproxy.ui.picker.pickerPalette
import cc.selfhosters.stbproxy.ui.theme.Tokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * The On Demand destination (`.scratch/ui-filters-prototype`, variant A): the title with
 * the Filter (sort, portal), one row of tabs — All, Movies, Series, then each category
 * (past eight, behind More) — and the titles. All is laid out like Home: a hero for the
 * newest title, then shelves — Continue watching (one tap plays; a long press offers
 * Details and Remove…), Recently added and one per category, each with See all, which
 * selects its tab. Any other tab is a poster grid. A title opens its page
 * ([onOpenItem]); [onPlay] opens the player with a session Play started. Search is its
 * own screen; on a phone Downloads opens from the line under the tabs.
 */
@Composable
fun OnDemandScreen(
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
    // Coming back after a while (the screen, or the app): the overview again.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.refreshIfStale() }
    }
    OnDemandBrowse(viewModel, onOpenItem)
}

/** Where TV focus goes back to (the title page and back, the grid and back). */
class FocusMemory {
    /** The shelf key of the card last focused, or [GRID] for the grid. */
    var shelf: String? = null
    var item: String? = null

    /** The shelf whose See all opened the grid (null: a tab, or the hero). */
    var gridFrom: String? = null

    companion object {
        const val GRID = "\u0000grid"

        /** [item] for a shelf's See all card. */
        const val SEE_ALL = "\u0000seeall"
    }
}

/** Which sheet / panel On Demand has open. */
private enum class OnDemandPanel { FILTER, MORE }

@Composable
private fun OnDemandBrowse(
    viewModel: OnDemandViewModel,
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
    val browseFocus = rememberBrowseFocus()

    val shelvesView = state.showingShelves
    val hero = state.hero.takeIf { shelvesView }
    val shelves = state.shelves
    val continueItems = state.shownContinue.orEmpty()
    val headerItems = if (hero != null) 1 else 0

    val heroFocus = remember { FocusRequester() }
    // Phone: the hero and Continue watching arrive after the rows (the hero waits for
    // Recently added), and the grid keeps its first item in place, so they would land
    // above the top: until the viewer scrolls, keep the top in view.
    var userScrolled by remember { mutableStateOf(false) }
    LaunchedEffect(gridState) {
        gridState.interactionSource.interactions.collect {
            if (it is androidx.compose.foundation.interaction.DragInteraction.Start) userScrolled = true
        }
    }
    LaunchedEffect(hero != null, continueItems.isNotEmpty(), shelvesView) {
        if (!tv && shelvesView && !userScrolled) gridState.scrollToItem(0)
    }
    val restoreFocus = remember { FocusRequester() }
    var contentFocused by remember { mutableStateOf(false) }
    var seeded by remember { mutableStateOf(false) }
    // TV: a grid a See all (or Home) opened takes focus onto its first title once it is in.
    var focusGridNext by remember { mutableStateOf(false) }

    // A Home "See all" (new titles, Movies, Series) or a title page's category opens its grid.
    val request by BrowseRequests.onDemand.collectAsState()
    LaunchedEffect(request) {
        request?.let {
            memory.gridFrom = null
            memory.shelf = FocusMemory.GRID
            memory.item = null
            seeded = true
            focusGridNext = true
            viewModel.apply(it)
            gridState.scrollToItem(0)
            BrowseRequests.onDemand.value = null
        }
    }

    // TV: the content swaps (shelves for a grid, or back) while focus waits on the tabs:
    // a focused card that vanished would drop focus onto the nav rail, which keeps it.
    fun parkFocusThen(swap: () -> Unit) {
        if (!tv) return swap()
        scope.launch {
            browseFocus.focusTabs()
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
            parkFocusThen {
                focusGridNext = true
                viewModel.openGrid(shelf.category)
            }
        } else {
            viewModel.openGrid(shelf.category)
            scope.launch { gridState.scrollToItem(0) }
        }
    }
    fun selectTab(id: String) {
        if (id == ALL_ID) {
            memory.gridFrom = null
            viewModel.closeGrid()
        } else {
            viewModel.onSelect(id)
        }
        if (!tv) scope.launch { gridState.scrollToItem(0) }
    }
    fun closeGrid() {
        if (tv && browseFocus.tabsFocused) {
            // Back on the tabs: All's shelves, focus staying on the tabs (onto All).
            memory.gridFrom = null
            viewModel.closeGrid()
            scope.launch {
                delay(50)
                browseFocus.focusTabs()
            }
            return
        }
        // Back onto the See all card that opened the grid (from a tab: the hero).
        memory.shelf = memory.gridFrom
        memory.item = FocusMemory.SEE_ALL
        memory.gridFrom = null
        parkFocusThen {
            seeded = false
            viewModel.closeGrid()
        }
    }

    // Back: from a grid (a tab, a See all) to the shelves; on TV, from the shelves to the nav rail.
    BackHandler(enabled = state.browse && !shelvesView) { closeGrid() }
    BackHandler(enabled = tv && shelvesView && (contentFocused || browseFocus.tabsFocused) && rail != null) {
        runCatching { rail?.requestFocus() }
    }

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
            if (contentFocused) return true
            delay(50)
        }
        return false
    }

    if (tv) {
        // Entry, Back from a title page or from the grid: the card last focused (its shelf
        // scrolled in first), else the hero; entering on a grid tab, its first title.
        val restoreShelf = memory.shelf ?: FocusMemory.GRID.takeIf { !shelvesView }
        val ready = when (restoreShelf) {
            null -> hero != null
            FocusMemory.GRID -> !shelvesView && list.items.isNotEmpty()
            CONTINUE_SHELF -> continueItems.isNotEmpty()
            else -> state.shelfItems[restoreShelf]?.items != null
        }
        LaunchedEffect(ready, shelvesView) {
            if (seeded || !ready) return@LaunchedEffect
            seeded = true
            if (restoreShelf == null || (restoreShelf != FocusMemory.GRID && !shelvesView)) {
                if (hero == null) return@LaunchedEffect
                focusIn(heroFocus)
                delay(300)
                gridState.scrollToItem(0)
                return@LaunchedEffect
            }
            if (restoreShelf == FocusMemory.GRID) {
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
        LaunchedEffect(shelvesView, list.items.isNotEmpty(), focusGridNext) {
            if (shelvesView || !focusGridNext || list.items.isEmpty()) return@LaunchedEffect
            focusGridNext = false
            delay(50)
            focusIn(restoreFocus)
        }
    }
    // The grid pages on as its end scrolls into view.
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

    // The Filter (sort, portal) and More (the categories past the eighth).
    var panel by remember { mutableStateOf<OnDemandPanel?>(null) }
    fun closePanel() {
        val was = panel
        panel = null
        if (tv) scope.launch { if (was == OnDemandPanel.FILTER) browseFocus.focusFilter() else browseFocus.focusTabs() }
    }
    val selectedTab = if (state.allGrid) ALL_ID else state.selected
    val strip = tabStrip(onDemandFixedTabs(), onDemandCategoryTabs(state.categories), selectedTab)
    val sort = state.sort ?: OnDemandSort.ADDED
    when (panel) {
        OnDemandPanel.FILTER -> FilterPanel(
            title = "Filter",
            sections = listOfNotNull(
                FilterSection(
                    "Sort by",
                    OnDemandSort.entries.map { FilterOption(it.name, it.label) },
                    sort.name,
                    { viewModel.onSortChange(OnDemandSort.valueOf(it)) },
                    list = true,
                ),
                FilterSection(
                    "Portal",
                    listOf(FilterOption("", ALL_PORTALS_LABEL)) + state.portalOptions.map { FilterOption(it.id, it.name) },
                    state.portal.orEmpty(),
                    { viewModel.onPortalChange(it.ifEmpty { null }) },
                ).takeIf { showPortalFilter(state.portalOptions) },
            ),
            onDismiss = ::closePanel,
        )
        OnDemandPanel.MORE -> FilterPanel(
            title = "Categories",
            sections = listOf(
                FilterSection(null, strip.more.map { FilterOption(it.key, it.label, it.count) }, selectedTab, { selectTab(it) }, list = true),
            ),
            onDismiss = ::closePanel,
            closeOnSelect = true,
        )
        null -> Unit
    }

    // "312 titles" under All; a grid's "48 titles · Recently added".
    val meta = if (shelvesView) onDemandMeta(state.allCount, null) else onDemandMeta(list.total, sort)
    // Phone: Downloads (when offered) opens from the line under the tabs; the TV rail has it.
    val openDownloads = LocalOpenDownloads.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding(),
    ) {
        BrowseHeader(
            title = "On Demand",
            meta = meta,
            filterChanged = onDemandFiltersChanged(sort == OnDemandSort.ADDED, state.portal),
            onFilter = { panel = OnDemandPanel.FILTER },
            focus = browseFocus,
        )
        BrowseTabRow(
            strip = strip,
            selected = selectedTab,
            onSelect = ::selectTab,
            onMore = { panel = OnDemandPanel.MORE },
            focus = browseFocus,
            modifier = Modifier.padding(top = if (tv) 10.dp else 2.dp, bottom = if (tv) 8.dp else 0.dp),
        )
        if (!tv) {
            BrowseMetaLine(meta) {
                openDownloads?.let { MetaTextButton("Downloads", it, icon = DownloadIcon) }
            }
        }
        StatusPills(state.portals, palette, Modifier.padding(top = 2.dp))
        state.error?.let { error ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = sizes.gutter, vertical = 6.dp),
            ) {
                Label(error, MaterialTheme.colorScheme.error, 13.sp, modifier = Modifier.weight(1f, fill = false))
                PillButton("Try again", onClick = viewModel::refresh, modifier = Modifier.padding(start = 12.dp))
            }
        }
        BrowseRefresh(refreshing = state.refreshing, onRefresh = viewModel::pullRefresh) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(if (tv) 124.dp else 104.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .onFocusChanged { contentFocused = it.hasFocus }
                    .focusGroup(),
                contentPadding = PaddingValues(start = sizes.gutter, end = sizes.gutter, top = if (shelvesView) 0.dp else 8.dp, bottom = 32.dp),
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
