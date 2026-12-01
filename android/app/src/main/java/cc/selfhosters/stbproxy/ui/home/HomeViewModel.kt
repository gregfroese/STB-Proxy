package cc.selfhosters.stbproxy.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cc.selfhosters.stbproxy.data.OnDemandChanges
import cc.selfhosters.stbproxy.data.SessionController
import cc.selfhosters.stbproxy.data.SessionState
import cc.selfhosters.stbproxy.data.epg.EpgRepository
import cc.selfhosters.stbproxy.data.epg.LINEUP_MAX_AGE_SECONDS
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.guideRecheckDelayMs
import cc.selfhosters.stbproxy.data.epg.guideRefreshDue
import cc.selfhosters.stbproxy.data.epg.olderThan
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.data.network.ApiClient
import cc.selfhosters.stbproxy.ui.ondemand.QuickPlayer
import cc.selfhosters.stbproxy.data.network.ApiException
import cc.selfhosters.stbproxy.ui.ondemand.RemoveAction
import cc.selfhosters.stbproxy.ui.ondemand.removeTitle
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val blocks: List<String> = emptyList(),
    val channels: List<Channel> = emptyList(),
    val nowNext: Map<String, NowNext> = emptyMap(),
    val onDemand: Boolean = false,
    val continueWatching: List<OnDemandItem> = emptyList(),
    val recentlyAdded: List<OnDemandItem> = emptyList(),
    /** Portals (their names) that didn't answer for the lineup: their channels are missing. */
    val failedPortals: List<String> = emptyList(),
)

/**
 * The Home screen's data: the lineup and now/next (for the hero and the "On now"
 * rows), and — when this login has On Demand — Continue watching and Recently added.
 * Every part is best-effort: a failing On Demand call just hides its rows.
 */
class HomeViewModel(
    private val apiClient: ApiClient,
    private val epgRepository: EpgRepository,
    private val session: SessionController,
    private val onDemandChanges: OnDemandChanges,
    private val clock: () -> Instant = Instant::now,
) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    /** Continue watching's one tap: plays from where the viewer is. */
    val quick = QuickPlayer(apiClient, viewModelScope, session::reportUnauthorized)

    private var lineupFetchedAt: Instant? = null
    private var guideFetchedAt: Instant? = null
    private var guideInFlight = false

    init {
        refresh()
        viewModelScope.launch {
            session.state
                .map { (it as? SessionState.LoggedIn)?.accountLabel }
                .distinctUntilChanged()
                .drop(1)
                .collect { refresh() }
        }
        // Back from a player or a title page: Continue watching may have moved.
        viewModelScope.launch {
            onDemandChanges.changes.collect { if (_state.value.onDemand) refreshOnDemand() }
        }
    }

    fun refresh() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val lineup = apiClient.fetchLineup()
                lineupFetchedAt = clock()
                _state.update {
                    it.copy(
                        loading = false,
                        blocks = lineup.blocks,
                        channels = lineup.channels,
                        onDemand = lineup.onDemand,
                        failedPortals = lineup.failedPortals,
                    )
                }
                if (lineup.onDemand) refreshOnDemand()
                fetchGuide()
            } catch (e: ApiException) {
                if (e.code == 401) session.reportUnauthorized()
                _state.update { it.copy(loading = false, error = "Couldn't load your channels (HTTP ${e.code})") }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: "Couldn't load your channels") }
            }
        }
    }

    /**
     * Keeps Home current while it shows (the screen runs this while resumed; leaving
     * cancels it): the guide again at each programme boundary and every half hour, the
     * channel list again once it is [LINEUP_MAX_AGE_SECONDS] old. A TV left on Home
     * keeps its "On now" rows and hero instead of emptying as programmes end.
     */
    suspend fun keepFresh() {
        while (true) {
            val now = clock()
            if (!_state.value.loading && olderThan(lineupFetchedAt, now, LINEUP_MAX_AGE_SECONDS)) {
                refresh()
            } else if (!guideInFlight && guideRefreshDue(_state.value.nowNext, guideFetchedAt, now)) {
                viewModelScope.launch { fetchGuide() }
            }
            delay(guideRecheckDelayMs(_state.value.nowNext, guideFetchedAt, clock()))
        }
    }

    /** Best-effort guide fetch; a failed one keeps what's shown. */
    private suspend fun fetchGuide() {
        if (guideInFlight) return
        guideInFlight = true
        try {
            val nowNext = epgRepository.fetch()
            guideFetchedAt = clock()
            if (nowNext.isNotEmpty()) _state.update { it.copy(nowNext = nowNext) }
        } finally {
            guideInFlight = false
        }
    }

    /**
     * Continue watching's long press: [item] off the row or its history cleared. Throws
     * on failure (the dialog shows it); on success the row refetches via [onDemandChanges].
     */
    suspend fun remove(item: OnDemandItem, action: RemoveAction) =
        removeTitle(apiClient, onDemandChanges, item, action, session::reportUnauthorized)

    private fun refreshOnDemand() {
        viewModelScope.launch {
            val cont = async { runCatching { apiClient.fetchOnDemandContinue() }.getOrDefault(emptyList()) }
            val added = async {
                runCatching { apiClient.fetchOnDemandItems(null, null, "added", 0, 40).items }.getOrDefault(emptyList())
            }
            _state.update { it.copy(continueWatching = cont.await(), recentlyAdded = added.await()) }
        }
    }

    companion object {
        fun factory(
            apiClient: ApiClient,
            epgRepository: EpgRepository,
            session: SessionController,
            onDemandChanges: OnDemandChanges,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { HomeViewModel(apiClient, epgRepository, session, onDemandChanges) }
        }
    }
}
