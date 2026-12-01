package cc.selfhosters.stbproxy.ui.picker

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.ui.common.LiveRequest
import cc.selfhosters.stbproxy.data.PortalScreen
import cc.selfhosters.stbproxy.data.SessionController
import cc.selfhosters.stbproxy.data.SessionState
import cc.selfhosters.stbproxy.data.ViewerPreferences
import cc.selfhosters.stbproxy.data.epg.EpgRepository
import cc.selfhosters.stbproxy.data.epg.LINEUP_MAX_AGE_SECONDS
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.guideRecheckDelayMs
import cc.selfhosters.stbproxy.data.epg.guideRefreshDue
import cc.selfhosters.stbproxy.data.epg.olderThan
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.network.ApiClient
import cc.selfhosters.stbproxy.data.network.ApiException
import cc.selfhosters.stbproxy.data.network.OPERATOR_LABEL
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Loading / loaded / error state for the Block-grouped picker. [query] and
 * [activeBlock] are the user's search text and selected rail entry; [nowNext]
 * is the best-effort EPG teaser map keyed by `epgId`.
 */
data class PickerUiState(
    val loading: Boolean = false,
    /** A phone's pull-to-refresh is running (the list stays on screen meanwhile). */
    val refreshing: Boolean = false,
    val blocks: List<String> = emptyList(),
    val channels: List<Channel> = emptyList(),
    val nowNext: Map<String, NowNext> = emptyMap(),
    /** The guide has been fetched (or failed) once: until then there is no hero to pick. */
    val epgLoaded: Boolean = false,
    /**
     * The tab selected: [ALL_GROUPS] (the hero and a row per group), [FAVOURITES_TAB],
     * [RECENT_TAB], or a Block or Genre.
     */
    val activeBlock: String = ALL_GROUPS,
    val groupMode: GroupMode = GroupMode.BLOCKS,
    /** The Filter's "Show: Block favourites" (else All channels). */
    val blockFavouritesOnly: Boolean = false,
    /** The portal filter's saved choice (null = all); see [effectivePortal] for the one in force. */
    val portalPref: String? = null,
    val error: String? = null,
    val accountLabel: String? = null,
    val credentialsUnverified: Boolean = false,
    /** Portals (their names) that didn't answer for the lineup: their channels are missing. */
    val failedPortals: List<String> = emptyList(),
)

/**
 * Drives `GET /api/lineup` and `GET /xmltv` through the manual-DI clients and
 * exposes the result as a [StateFlow] (spec 2.2/2.3). A mid-session 401 is
 * reported to the [SessionController], which drops the app back to Login.
 */
class PickerViewModel(
    private val apiClient: ApiClient,
    private val epgRepository: EpgRepository,
    private val session: SessionController,
    private val viewerPreferences: ViewerPreferences,
    private val clock: () -> Instant = Instant::now,
) : ViewModel() {

    private var lineupFetchedAt: Instant? = null
    private var guideFetchedAt: Instant? = null
    private var guideInFlight = false

    private val _state = MutableStateFlow(
        PickerUiState(
            groupMode = viewerPreferences.groupMode.value,
            portalPref = viewerPreferences.portalFilter(PortalScreen.LIVE).value,
        ),
    )
    val state: StateFlow<PickerUiState> = _state.asStateFlow()

    init {
        refresh()
        // Switching accounts changes the lineup: reload whenever the active account changes.
        viewModelScope.launch {
            session.state
                .map { (it as? SessionState.LoggedIn)?.accountLabel }
                .distinctUntilChanged()
                .drop(1)
                .collect { refresh() }
        }
        // A grouping change in Settings re-groups the rail without leaving the picker.
        viewModelScope.launch {
            viewerPreferences.groupMode.collect { mode ->
                _state.update { state ->
                    val rail = groupRail(effectiveGroupMode(mode, state.blocks), state.blocks, state.channels)
                    state.copy(groupMode = mode, activeBlock = activeTabIn(rail, state.activeBlock))
                }
            }
        }
    }

    init {
        // Multiview's channel picker shares this choice: follow it when it changes there.
        viewModelScope.launch {
            viewerPreferences.portalFilter(PortalScreen.LIVE).collect { portal ->
                _state.update { it.copy(portalPref = portal) }
            }
        }
    }

    /** Keep the screen to one portal's channels (null for all), remembered on this device. */
    fun onPortalChange(portal: String?) {
        viewerPreferences.setPortalFilter(PortalScreen.LIVE, portal)
        _state.update { it.copy(portalPref = portal) }
    }

    /**
     * Fetches the channel list (and then the guide). [quiet] is the background refresh
     * while the screen shows: no spinner, and a failure keeps what's on screen.
     */
    fun refresh(quiet: Boolean = false) {
        if (!quiet) _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch { load(quiet) }
    }

    /** A phone's pull-to-refresh: the channel list and guide again, the screen kept meanwhile. */
    fun pullRefresh() {
        if (_state.value.refreshing) return
        _state.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            try {
                load(quiet = true)
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    private suspend fun load(quiet: Boolean) {
        run {
            try {
                val lineup = apiClient.fetchLineup()
                lineupFetchedAt = clock()
                val mode = effectiveGroupMode(viewerPreferences.groupMode.value, lineup.blocks)
                val rail = groupRail(mode, lineup.blocks, lineup.channels)
                _state.update {
                    it.copy(
                        loading = false,
                        blocks = lineup.blocks,
                        channels = lineup.channels,
                        groupMode = mode,
                        error = null,
                        accountLabel = lineup.account ?: OPERATOR_LABEL,
                        credentialsUnverified = lineup.account == null && session.hasCredentials(),
                        activeBlock = activeTabIn(rail, it.activeBlock),
                        failedPortals = lineup.failedPortals,
                    )
                }
                refreshEpg()
            } catch (e: ApiException) {
                if (e.code == 401) session.reportUnauthorized()
                if (quiet) lineupFetchedAt = clock() else _state.update {
                    it.copy(loading = false, error = "Failed to load channels (HTTP ${e.code})")
                }
            } catch (e: Exception) {
                if (quiet) lineupFetchedAt = clock() else _state.update {
                    it.copy(loading = false, error = e.message ?: "Failed to load channels")
                }
            }
        }
    }

    /** Best-effort now/next refresh; a failed one keeps what's shown. */
    fun refreshEpg() {
        if (guideInFlight) return
        guideInFlight = true
        viewModelScope.launch {
            try {
                val nowNext = epgRepository.fetch()
                guideFetchedAt = clock()
                _state.update { if (nowNext.isEmpty() && it.epgLoaded) it else it.copy(nowNext = nowNext, epgLoaded = true) }
            } finally {
                guideInFlight = false
            }
        }
    }

    /**
     * Keeps Live TV current while it shows (the screen runs this while resumed): the
     * guide again at each programme boundary and every half hour, the channel list
     * quietly once it is [LINEUP_MAX_AGE_SECONDS] old.
     */
    suspend fun keepFresh() {
        while (true) {
            val now = clock()
            if (!_state.value.loading && olderThan(lineupFetchedAt, now, LINEUP_MAX_AGE_SECONDS)) {
                refresh(quiet = true)
            } else if (!_state.value.loading && guideRefreshDue(_state.value.nowNext, guideFetchedAt, now)) {
                refreshEpg()
            }
            delay(guideRecheckDelayMs(_state.value.nowNext, guideFetchedAt, clock()))
        }
    }

    /** A tab: All, Favourites, Recent, or one Block or Genre. */
    fun onTabSelected(tab: String) {
        _state.update { it.copy(activeBlock = tab) }
    }

    /** Group by Blocks or Genres: the same device-wide choice as in Settings. */
    fun onGroupModeChange(mode: GroupMode) {
        viewerPreferences.setGroupMode(mode)
    }

    /** The Filter's Show: every channel, or only those that are a favourite in some Block. */
    fun onBlockFavouritesOnly(only: Boolean) {
        _state.update { it.copy(blockFavouritesOnly = only) }
    }

    /**
     * A Home "See all": the Favourites tab, or one Block's (grouping by Blocks, since
     * that's what Home's rows are).
     */
    fun open(request: LiveRequest) {
        when (request) {
            LiveRequest.Favourites -> _state.update { it.copy(activeBlock = FAVOURITES_TAB) }
            is LiveRequest.Block -> {
                if (viewerPreferences.groupMode.value != GroupMode.BLOCKS) viewerPreferences.setGroupMode(GroupMode.BLOCKS)
                _state.update { it.copy(groupMode = GroupMode.BLOCKS, activeBlock = request.name) }
            }
        }
    }

    /** Back from another tab to All's rows. */
    fun backToShelves() {
        _state.update { it.copy(activeBlock = ALL_GROUPS) }
    }

    companion object {
        fun factory(
            apiClient: ApiClient,
            epgRepository: EpgRepository,
            session: SessionController,
            viewerPreferences: ViewerPreferences,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { PickerViewModel(apiClient, epgRepository, session, viewerPreferences) }
        }
    }
}
