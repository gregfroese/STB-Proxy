package cc.selfhosters.stbproxy.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cc.selfhosters.stbproxy.data.SessionController
import cc.selfhosters.stbproxy.data.epg.EpgRepository
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.GuideHit
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.data.network.ApiClient
import cc.selfhosters.stbproxy.data.network.ApiException
import cc.selfhosters.stbproxy.ui.guide.GuideMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the Search screen shows. */
data class SearchUiState(
    val query: String = "",
    /** How programme titles match (the field's tune icon); Words by default. */
    val mode: GuideMode = GuideMode.WORDS,
    /** The Account's lineup, for the Channels section and playing a programme's channel. */
    val lineup: List<Channel> = emptyList(),
    val nowNext: Map<String, NowNext> = emptyMap(),
    /** The query the programme and title results below are for (they trail typing). */
    val searched: String = "",
    val hits: List<GuideHit> = emptyList(),
    val programmesLoading: Boolean = false,
    val programmesError: String? = null,
    val titles: List<OnDemandItem> = emptyList(),
    val titlesTotal: Int = 0,
    val titlesLoading: Boolean = false,
    val titlesError: String? = null,
)

/**
 * One search across the Account's channels (the lineup, matched here), programmes
 * (`/api/guide/search`) and, when On Demand is on, its titles (`/api/ondemand/items?q=`).
 * The server is asked once typing settles ([SEARCH_DEBOUNCE_MS]); every result is the
 * signed-in Account's own.
 */
class SearchViewModel(
    private val api: ApiClient,
    private val epg: EpgRepository,
    private val session: SessionController,
) : ViewModel() {

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    /** Whether On Demand titles are searched too (the screen keeps it current). */
    private var onDemand = false
    private var searchJob: Job? = null
    private var lineupAt = 0L

    init {
        loadLineup()
    }

    /** The lineup and what's on now, again when older than [maxAgeMs] (coming back to Search). */
    fun refreshIfStale(maxAgeMs: Long = 5 * 60_000L) {
        if (System.currentTimeMillis() - lineupAt >= maxAgeMs) loadLineup()
    }

    private fun loadLineup() {
        lineupAt = System.currentTimeMillis()
        viewModelScope.launch {
            try {
                val lineup = api.fetchLineup()
                _state.update { it.copy(lineup = lineup.channels) }
            } catch (e: ApiException) {
                if (e.code == 401) session.reportUnauthorized()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The channel section stays empty; programmes and titles still answer.
            }
        }
        viewModelScope.launch {
            val map = epg.fetch()
            if (map.isNotEmpty()) _state.update { it.copy(nowNext = map) }
        }
    }

    fun setOnDemand(enabled: Boolean) {
        if (enabled == onDemand) return
        onDemand = enabled
        if (!enabled) _state.update { it.copy(titles = emptyList(), titlesTotal = 0, titlesError = null) }
        schedule(immediate = true)
    }

    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query) }
        schedule()
    }

    fun onModeChange(mode: GuideMode) {
        _state.update { it.copy(mode = mode) }
        schedule(immediate = true)
    }

    /** Search now (the keyboard's Search key), without waiting for typing to settle. */
    fun searchNow() = schedule(immediate = true)

    private fun schedule(immediate: Boolean = false) {
        searchJob?.cancel()
        val query = _state.value.query.trim()
        if (!asksServer(query)) {
            _state.update {
                it.copy(
                    searched = "", hits = emptyList(), titles = emptyList(), titlesTotal = 0,
                    programmesLoading = false, titlesLoading = false, programmesError = null, titlesError = null,
                )
            }
            return
        }
        searchJob = viewModelScope.launch {
            if (!immediate) delay(SEARCH_DEBOUNCE_MS)
            _state.update { it.copy(programmesLoading = true, titlesLoading = onDemand) }
            launch { searchProgrammes(query, _state.value.mode) }
            if (onDemand) launch { searchTitles(query) }
        }
    }

    private suspend fun searchProgrammes(query: String, mode: GuideMode) {
        try {
            val result = api.fetchGuideSearch(query = query, mode = mode.wire, onNow = false, channel = "", limit = PROGRAMMES_LIMIT)
            _state.update { it.copy(searched = query, hits = result.results, programmesLoading = false, programmesError = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.code == 401) session.reportUnauthorized()
            val message = if (e.code == 400) "That search pattern isn't valid." else "Couldn't search programmes (HTTP ${e.code})"
            _state.update { it.copy(searched = query, hits = emptyList(), programmesLoading = false, programmesError = message) }
        } catch (e: Exception) {
            _state.update { it.copy(searched = query, hits = emptyList(), programmesLoading = false, programmesError = "Couldn't search programmes") }
        }
    }

    private suspend fun searchTitles(query: String) {
        try {
            val page = api.fetchOnDemandItems(category = null, q = query, sort = null, offset = 0, limit = TITLES_LIMIT)
            _state.update { it.copy(searched = query, titles = page.items, titlesTotal = page.total, titlesLoading = false, titlesError = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.code == 401) session.reportUnauthorized()
            _state.update { it.copy(titles = emptyList(), titlesTotal = 0, titlesLoading = false, titlesError = "Couldn't search On Demand (HTTP ${e.code})") }
        } catch (e: Exception) {
            _state.update { it.copy(titles = emptyList(), titlesTotal = 0, titlesLoading = false, titlesError = "Couldn't search On Demand") }
        }
    }

    companion object {
        fun factory(api: ApiClient, epg: EpgRepository, session: SessionController): ViewModelProvider.Factory =
            viewModelFactory { initializer { SearchViewModel(api, epg, session) } }
    }
}
