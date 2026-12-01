package cc.selfhosters.stbproxy.ui.ondemand

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cc.selfhosters.stbproxy.data.OnDemandChanges
import cc.selfhosters.stbproxy.data.PortalScreen
import cc.selfhosters.stbproxy.data.SessionController
import cc.selfhosters.stbproxy.data.SessionState
import cc.selfhosters.stbproxy.data.ViewerPreferences
import cc.selfhosters.stbproxy.data.model.OnDemandCategory
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.data.model.OnDemandPortalStatus
import cc.selfhosters.stbproxy.data.network.ApiClient
import cc.selfhosters.stbproxy.data.network.ApiException
import cc.selfhosters.stbproxy.ui.common.OnDemandRequest
import cc.selfhosters.stbproxy.ui.common.PortalOption
import cc.selfhosters.stbproxy.ui.common.effectivePortal
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The browse screen's state, apart from the title list (see [OnDemandViewModel.list]). */
data class OnDemandUiState(
    val loading: Boolean = true,
    /** A phone's pull-to-refresh is running. */
    val refreshing: Boolean = false,
    val error: String? = null,
    val categories: List<OnDemandCategory> = emptyList(),
    val portals: List<OnDemandPortalStatus> = emptyList(),
    /** Continue watching; null until loaded. */
    val continueItems: List<OnDemandItem>? = null,
    /** All's count, learnt from the first unsearched All page. */
    val allCount: Int? = null,
    /** The categories pane's selection: [CONTINUE_ID], [ALL_ID] or a category id. */
    val selected: String = ALL_ID,
    val search: String = "",
    val sort: OnDemandSort? = null,
    val accountLabel: String? = null,
    /** The portal the screen keeps to (the filter's choice, once known to exist); null for all. */
    val portal: String? = null,
    /** This screen can show the All view's hero and shelves (the top screen, not a phone category). */
    val browse: Boolean = false,
    /** Recently added's See all: every title in the grid. */
    val allGrid: Boolean = false,
    /** Each shelf's titles by shelf key, as they load. */
    val shelfItems: Map<String, ShelfLoad> = emptyMap(),
) {
    val inContinue: Boolean get() = selected == CONTINUE_ID
    val query: ListQuery get() = listQuery(selected, search, sort, portal)

    /** The hero and shelves show (else the title grid). */
    val showingShelves: Boolean get() = browse && showsShelves(selected, query, allGrid)

    val shelves: List<OnDemandShelf> get() = onDemandShelves(!shownContinue.isNullOrEmpty(), categories)

    /** The newest title with a poster, once Recently added is in. */
    val hero: OnDemandItem? get() = shelfItems[RECENT_SHELF]?.items?.let(::heroTitle)

    val gridTitle: String get() = gridTitle(query, categoryName())

    /** What the portal filter offers (it shows with two or more). */
    val portalOptions: List<PortalOption> get() = onDemandPortals(portals)

    /** Continue watching from the chosen portal only (the endpoint takes no `?portal=`). */
    val shownContinue: List<OnDemandItem>? get() = continueItems?.let { itemsOfPortal(it, portal) }

    /** How many portals the shown categories can come from (their source line needs two). */
    val shownPortalCount: Int get() = if (portal != null) 1 else portals.size

    fun categoryName(id: String = selected): String = when (id) {
        ALL_ID -> "All"
        MOVIES_ID -> "Movies"
        SERIES_ID -> "Series"
        CONTINUE_ID -> "Continue watching"
        else -> categories.firstOrNull { it.id == id }?.name ?: id
    }
}

/**
 * On Demand browse (ticket 13). One instance drives the top screen ([overview] = true:
 * categories, status, Continue watching, and the All view's hero and shelves, or the
 * title grid a search or See all opens), and one per phone category screen
 * ([overview] = false, fixed [category]).
 *
 * Errors: a 401 drops to Login; a 404 `on_demand_off` has already switched On Demand
 * off app-wide (in [ApiClient]), and the shell leaves these screens.
 *
 * When a title's viewer state changes ([OnDemandChanges]: back from the player, Mark
 * watched), its row, the preview pane and Continue watching are refetched.
 *
 * The overview's portal filter is the device's saved choice ([preferences]), kept only
 * while the server still lists that portal; a category screen gets its [portal] fixed.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OnDemandViewModel(
    private val api: ApiClient,
    private val session: SessionController,
    changes: OnDemandChanges,
    private val overview: Boolean,
    category: String = ALL_ID,
    portal: String? = null,
    private val preferences: ViewerPreferences? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(
        OnDemandUiState(
            selected = category,
            accountLabel = (session.state.value as? SessionState.LoggedIn)?.accountLabel,
            loading = overview,
            portal = portal ?: preferences?.portalFilter(PortalScreen.ON_DEMAND)?.value,
            browse = overview,
        ),
    )
    val state: StateFlow<OnDemandUiState> = _state.asStateFlow()

    private val pager = MutableStateFlow(newPager(_state.value.query))
    private var pagerJob: Job? = null

    /** The current query's title list. */
    val list: StateFlow<TitleListState> = pager
        .flatMapLatest { it.state }
        .stateIn(viewModelScope, SharingStarted.Eagerly, TitleListState())

    /** The hero's title: its synopsis and Play (Resume, Up next, or a Series' first Episode). */
    val detail = TitleDetailController(api, viewModelScope, changes, session::reportUnauthorized)
    val preview: StateFlow<TitleDetailState> get() = detail.state

    /** Continue watching's one tap. */
    val quick = QuickPlayer(api, viewModelScope, session::reportUnauthorized)

    /** The TV card focus returns to; kept here so it outlives a trip to a title page. */
    val focusMemory = FocusMemory()

    private val shelfJobs = mutableMapOf<String, Job>()

    init {
        if (overview) {
            refreshOverview()
            resetShelves()
        }
        loadPage()
        viewModelScope.launch { changes.changes.collect(::onTitleChanged) }
    }

    /** [key]'s viewer state changed: refetch its row, its shelf cards, the hero (if it) and Continue watching. */
    private fun onTitleChanged(key: String) {
        if (key == OnDemandChanges.ALL) {
            refreshContinue()
            detail.refreshShown()
            restartList()
            if (overview) resetShelves()
            return
        }
        refreshContinue()
        detail.refresh(key)
        val listed = pager.value.state.value.items.firstOrNull { itemKey(it) == key }
            ?: _state.value.shelfItems.values.firstNotNullOfOrNull { load -> load.items?.firstOrNull { itemKey(it) == key } }
            ?: return
        viewModelScope.launch {
            guarded(onError = {}) {
                val fresh = api.fetchOnDemandItem(listed.portal, listed.id).asItem()
                pager.value.replace(fresh)
                _state.update { s ->
                    s.copy(
                        shelfItems = s.shelfItems.mapValues { (_, load) ->
                            load.copy(items = load.items?.map { if (itemKey(it) == key) fresh else it })
                        },
                    )
                }
            }
        }
    }

    /** Categories, portal status and Continue watching (the overview) with its shelves, then the list. */
    fun refresh() {
        if (overview) {
            refreshOverview()
            resetShelves()
        }
        restartList()
    }

    /**
     * Fetches [shelf]'s first titles (the screen asks as each shelf comes into view);
     * once Recently added is in, the hero's detail loads too.
     */
    fun loadShelf(shelf: OnDemandShelf) {
        if (shelf.kind == ShelfKind.CONTINUE) return
        if (_state.value.shelfItems[shelf.key]?.items != null || shelfJobs[shelf.key]?.isActive == true) return
        val portal = _state.value.portal
        shelfJobs[shelf.key] = viewModelScope.launch {
            val load = try {
                val page = api.fetchOnDemandItems(shelf.category, null, null, 0, SHELF_SIZE, portal)
                if (shelf.kind == ShelfKind.RECENT) _state.update { it.copy(allCount = page.total) }
                ShelfLoad(page.items)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is ApiException && e.code == 401) session.reportUnauthorized()
                ShelfLoad(failed = true)
            }
            _state.update { it.copy(shelfItems = it.shelfItems + (shelf.key to load)) }
            if (shelf.kind == ShelfKind.RECENT) load.items?.let(::heroTitle)?.let { detail.show(it) }
        }
    }

    /** A failed shelf's Try again. */
    fun retryShelf(shelf: OnDemandShelf) {
        _state.update { it.copy(shelfItems = it.shelfItems - shelf.key) }
        loadShelf(shelf)
    }

    /** Drops every shelf's titles (a new portal, a refresh) and fetches Recently added for the hero. */
    private fun resetShelves() {
        shelfJobs.values.forEach { it.cancel() }
        shelfJobs.clear()
        _state.update { it.copy(shelfItems = emptyMap()) }
        loadShelf(OnDemandShelf(RECENT_SHELF, "", ShelfKind.RECENT))
    }

    /**
     * See all: a category's titles ([category]: its tab), or every title (null), in the
     * grid, in the Filter's sort.
     */
    fun openGrid(category: String?) {
        _state.update { it.copy(selected = category ?: ALL_ID, allGrid = category == null, search = "") }
        restartList()
    }

    /** Back from the grid (a tab, a See all) to the hero and shelves. */
    fun closeGrid() {
        _state.update { it.copy(selected = ALL_ID, allGrid = false, search = "") }
        restartList()
    }

    /** A Home "See all" (new titles, Movies, Series), or a title page's category. */
    fun apply(request: OnDemandRequest) = when (request) {
        OnDemandRequest.RecentlyAdded -> openGrid(null)
        OnDemandRequest.Movies -> openGrid(MOVIES_ID)
        OnDemandRequest.Series -> openGrid(SERIES_ID)
        is OnDemandRequest.Category -> openGrid(request.id)
    }

    /** When the overview was last fetched (ms since boot of this VM's clock), for [refreshIfStale]. */
    private var overviewAt = 0L

    /**
     * Coming back to On Demand (or to the app) after a while: categories, Continue watching
     * and the shelves again, as a refresh button used to.
     */
    fun refreshIfStale(maxAgeMs: Long = STALE_MS) {
        if (!overview || System.currentTimeMillis() - overviewAt < maxAgeMs) return
        refresh()
    }

    /** A phone's pull-to-refresh: everything again; [OnDemandUiState.refreshing] while it runs. */
    fun pullRefresh() {
        _state.update { it.copy(refreshing = true) }
        refresh()
        viewModelScope.launch {
            overviewJob?.join()
            _state.update { it.copy(refreshing = false) }
        }
    }

    private var overviewJob: Job? = null

    private fun refreshOverview() {
        overviewAt = System.currentTimeMillis()
        _state.update { it.copy(loading = true, error = null) }
        overviewJob?.cancel()
        overviewJob = viewModelScope.launch {
            guarded(onError = { message -> _state.update { it.copy(loading = false, error = message) } }) {
                val asked = _state.value.portal
                var result = api.fetchOnDemandCategories(asked)
                // A saved portal the server no longer lists (or the only one left) falls back to All.
                val portal = effectivePortal(preferences?.portalFilter(PortalScreen.ON_DEMAND)?.value ?: asked, onDemandPortals(result.portals))
                if (portal != asked) result = api.fetchOnDemandCategories(portal)
                CategoryDirectory.remember(result.categories)
                val before = _state.value
                _state.update {
                    it.copy(
                        loading = false,
                        categories = result.categories,
                        portals = result.portals,
                        portal = portal,
                        // A selected category that has gone falls back to All.
                        selected = it.selected.takeIf { id ->
                            id == ALL_ID || id == CONTINUE_ID || result.categories.any { c -> c.id == id }
                        } ?: ALL_ID,
                    )
                }
                if (_state.value.query != before.query) restartList()
                if (portal != asked) resetShelves()
            }
        }
        refreshContinue()
    }

    /** Keep On Demand to one portal's titles (null for all), remembered on this device. */
    fun onPortalChange(portal: String?) {
        if (portal == _state.value.portal) return
        preferences?.setPortalFilter(PortalScreen.ON_DEMAND, portal)
        _state.update { it.copy(portal = portal, allCount = null) }
        restartList()
        if (overview) {
            refreshOverview()
            resetShelves()
        }
    }

    /** Continue watching again (after playback, say). */
    fun refreshContinue() {
        if (!overview) return
        viewModelScope.launch {
            guarded(onError = {}) {
                val items = api.fetchOnDemandContinue()
                _state.update { it.copy(continueItems = items) }
            }
        }
    }

    /** A tab: All (the shelves), Movies, Series or a category; the Filter's sort stays. */
    fun onSelect(id: String) {
        val now = _state.value
        if (id == now.selected && !now.allGrid) return
        _state.update { it.copy(selected = id, allGrid = false, search = "") }
        restartList()
    }

    fun onSearchChange(text: String) {
        val before = _state.value.query
        _state.update { it.copy(search = text) }
        if (_state.value.query != before) restartList()
    }

    fun onSortChange(sort: OnDemandSort) {
        _state.update { it.copy(sort = sort) }
        restartList()
    }

    /** A title row (or the last visible row) at [index] has focus: page on when near the end. */
    fun onRowFocus(index: Int) {
        viewModelScope.launch { pager.value.onFocus(index) }
    }

    fun retryList() {
        viewModelScope.launch { guardedPager { pager.value.retry() } }
    }

    fun focusIndexOf(key: String?): Int = pager.value.indexOf(key)

    /**
     * The TV preview pane follows focus: the row shows at once, and its details (for a
     * Series, its Seasons, then Episodes) are asked for only once focus has stayed
     * [PREVIEW_SETTLE_MS], so walking the list doesn't fire a request per row.
     */
    fun onPreviewFocus(item: OnDemandItem) = detail.show(item, PREVIEW_SETTLE_MS)

    private fun restartList() {
        pagerJob?.cancel()
        pager.value = newPager(_state.value.query)
        loadPage()
    }

    private fun loadPage() {
        // The hero and shelves fetch their own; the grid's list waits until it shows.
        if (_state.value.inContinue || _state.value.showingShelves) return
        pagerJob = viewModelScope.launch { guardedPager { pager.value.loadMore() } }
    }

    private fun newPager(query: ListQuery): TitlePager = TitlePager({ offset, limit ->
        api.fetchOnDemandItems(query.category, query.q, query.sort?.param, offset, limit, query.portal, query.kind).also { page ->
            if (offset == 0 && query.category == null && query.q == null && query.kind == null) {
                _state.update { it.copy(allCount = page.total) }
            }
        }
    })

    /** The pager keeps its own error; a 401 still drops to Login. */
    private suspend fun guardedPager(block: suspend () -> Unit) {
        block()
        (pager.value.state.value.error as? ApiException)?.let { if (it.code == 401) session.reportUnauthorized() }
    }

    private suspend fun guarded(onError: (String) -> Unit, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.code == 401) session.reportUnauthorized()
            onError(loadErrorText(e))
        } catch (e: Exception) {
            onError(loadErrorText(e))
        }
    }

    companion object {
        /** On Demand's overview is fetched again on coming back after this long. */
        const val STALE_MS = 15 * 60_000L

        fun factory(
            api: ApiClient,
            session: SessionController,
            changes: OnDemandChanges,
            overview: Boolean,
            category: String = ALL_ID,
            portal: String? = null,
            preferences: ViewerPreferences? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { OnDemandViewModel(api, session, changes, overview, category, portal, preferences) }
        }
    }
}
