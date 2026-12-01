package cc.selfhosters.stbproxy.ui.guide

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.PortalScreen
import cc.selfhosters.stbproxy.data.SessionController
import cc.selfhosters.stbproxy.data.ViewerPreferences
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.GuideProgramme
import cc.selfhosters.stbproxy.data.network.ApiClient
import cc.selfhosters.stbproxy.data.network.ApiException
import cc.selfhosters.stbproxy.data.network.OPERATOR_LABEL
import cc.selfhosters.stbproxy.ui.picker.ALL_GROUPS
import cc.selfhosters.stbproxy.ui.picker.effectiveGroupMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Everything the Guide screen renders: the account's lineup, the tab and Filter chosen,
 * and the timeline grid's window and programmes. (Searching programmes is the Search
 * screen's.)
 */
data class GuideUiState(
    val loading: Boolean = false,
    /** A phone's pull-to-refresh is running (the grid stays on screen meanwhile). */
    val refreshing: Boolean = false,
    val error: String? = null,
    val blocks: List<String> = emptyList(),
    val channels: List<Channel> = emptyList(),
    val groupMode: GroupMode = GroupMode.BLOCKS,
    /** The tab: [ALL_GROUPS], [cc.selfhosters.stbproxy.ui.picker.FAVOURITES_TAB] or a Block or Genre. */
    val activeTab: String = ALL_GROUPS,
    /** The Filter's portal (as last chosen on this device); null for every portal. */
    val portalPref: String? = null,
    /** The Filter's "Channels without a guide: Hide". */
    val hideNoGuide: Boolean = false,
    val accountLabel: String? = null,
    /** The grid's window and its programmes by `portal:channelId` (see [gridKey]). */
    val gridWindow: GridWindow? = null,
    val grid: Map<String, List<GuideProgramme>> = emptyMap(),
    /** Channels the server had nothing for in [gridWindow]. */
    val gridEmpty: Set<String> = emptySet(),
    val gridLoading: Boolean = false,
    val gridError: String? = null,
    /** The page Now / Tonight / Later chose (its start, epoch seconds); null for the window around now. */
    val gridPage: Long? = null,
    /** When the server last loaded the Guide (epoch seconds), for "Updated N min ago". */
    val guideLoadedAt: Double? = null,
)

/**
 * Drives the account-scoped Guide (ADR 0002): loads the lineup and the timeline grid for
 * the tab's channels. A mid-session 401 drops the app back to Login via the
 * [SessionController].
 */
class GuideViewModel(
    private val apiClient: ApiClient,
    private val session: SessionController,
    private val viewerPreferences: ViewerPreferences,
) : ViewModel() {

    private val _state = MutableStateFlow(
        GuideUiState(
            groupMode = viewerPreferences.groupMode.value,
            portalPref = viewerPreferences.portalFilter(PortalScreen.GUIDE).value,
        ),
    )
    val state: StateFlow<GuideUiState> = _state.asStateFlow()

    /** When the lineup was last fetched (wall clock ms), for [refreshIfStale]. */
    private var loadedAt = 0L

    init {
        refresh()
        viewModelScope.launch {
            viewerPreferences.groupMode.collect { mode -> _state.update { it.copy(groupMode = mode) } }
        }
        viewModelScope.launch {
            viewerPreferences.portalFilter(PortalScreen.GUIDE).collect { portal -> _state.update { it.copy(portalPref = portal) } }
        }
    }

    fun refresh(quiet: Boolean = false) {
        if (!quiet) _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch { loadLineup() }
    }

    private suspend fun loadLineup() {
        loadedAt = System.currentTimeMillis()
        try {
            val lineup = apiClient.fetchLineup()
            val mode = effectiveGroupMode(viewerPreferences.groupMode.value, lineup.blocks)
            _state.update {
                it.copy(
                    loading = false,
                    error = null,
                    blocks = lineup.blocks,
                    channels = lineup.channels,
                    groupMode = mode,
                    accountLabel = lineup.account ?: OPERATOR_LABEL,
                )
            }
        } catch (e: ApiException) {
            if (e.code == 401) session.reportUnauthorized()
            _state.update { it.copy(loading = false, error = "Failed to load channels (HTTP ${e.code})") }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, error = e.message ?: "Failed to load channels") }
        }
    }

    /** Coming back to the Guide (or the app) after a while: the lineup and the grid again. */
    fun refreshIfStale(maxAgeMs: Long = STALE_MS) {
        if (System.currentTimeMillis() - loadedAt < maxAgeMs) return
        reload()
        refresh(quiet = true)
    }

    /** A phone's pull-to-refresh: the lineup and the grid again, the screen kept meanwhile. */
    fun pullRefresh() {
        if (_state.value.refreshing) return
        _state.update { it.copy(refreshing = true) }
        reload()
        viewModelScope.launch {
            try {
                loadLineup()
                gridJob?.join()
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    /** A tab: All, Favourites, or one Block or Genre. */
    fun onTabSelected(tab: String) {
        _state.update { it.copy(activeTab = tab) }
    }

    fun onGroupModeChange(mode: GroupMode) {
        viewerPreferences.setGroupMode(mode)
    }

    fun onPortalChange(portal: String?) {
        viewerPreferences.setPortalFilter(PortalScreen.GUIDE, portal)
        _state.update { it.copy(portalPref = portal) }
    }

    fun onHideNoGuide(hide: Boolean) {
        _state.update { it.copy(hideNoGuide = hide) }
    }

    private var gridJob: Job? = null

    /** Shows the grid from [start] (Tonight, Later), or around now again (null). */
    fun showGridPage(start: Long?) {
        _state.update { it.copy(gridPage = start) }
    }

    /**
     * Loads the grid for [channels] (the tab's) for [window] (the one around now, or a
     * page further on). Channels already loaded for the same window are not asked for
     * again. [wholeLineup]: they are every channel, so one request without a channel
     * list does; otherwise they go [GRID_BATCH] at a time (a URL has its limits).
     */
    fun loadGrid(channels: List<Channel>, window: GridWindow, force: Boolean = false, wholeLineup: Boolean = false) {
        val current = _state.value
        val sameWindow = current.gridWindow == window && !force
        val keys = channels.map(::gridKey)
        val missing = if (sameWindow) keys.filterNot { it in current.grid || it in current.gridEmpty } else keys
        if (missing.isEmpty()) return
        gridJob?.cancel()
        _state.update {
            it.copy(
                gridWindow = window,
                grid = if (sameWindow) it.grid else emptyMap(),
                gridEmpty = if (sameWindow) it.gridEmpty else emptySet(),
                gridLoading = true,
                gridError = null,
            )
        }
        val batches = if (wholeLineup && missing.size == keys.size) listOf(emptyList()) else missing.chunked(GRID_BATCH)
        gridJob = viewModelScope.launch {
            try {
                batches.forEachIndexed { i, batch ->
                    val result = apiClient.fetchGuideGrid(window.from, window.to, batch)
                    val got = result.channels.associate { gridKey(it.portal, it.channelId) to it.programmes }
                    val asked = batch.ifEmpty { missing }
                    val empty = asked.filter { got[it].isNullOrEmpty() }
                    _state.update {
                        it.copy(
                            grid = it.grid + got.filterValues { programmes -> programmes.isNotEmpty() },
                            gridEmpty = it.gridEmpty + empty,
                            gridLoading = i < batches.lastIndex,
                            guideLoadedAt = result.loadedAt ?: it.guideLoadedAt,
                        )
                    }
                }
            } catch (e: ApiException) {
                if (e.code == 401) session.reportUnauthorized()
                _state.update { it.copy(gridLoading = false, gridError = "Couldn't load the guide (HTTP ${e.code})") }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(gridLoading = false, gridError = e.message ?: "Couldn't load the guide") }
            }
        }
    }

    /** Drops the grid, so the screen asks for it again. */
    fun reload() {
        _state.update { it.copy(grid = emptyMap(), gridEmpty = emptySet(), gridWindow = null) }
    }

    companion object {
        /** The Guide is fetched again on coming back after this long. */
        const val STALE_MS = 15 * 60_000L

        /** Channels per grid request when not asking for the whole lineup. */
        const val GRID_BATCH = 60

        fun factory(
            apiClient: ApiClient,
            session: SessionController,
            viewerPreferences: ViewerPreferences,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { GuideViewModel(apiClient, session, viewerPreferences) }
        }
    }
}
