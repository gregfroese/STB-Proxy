package cc.selfhosters.stbproxy.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.RecentChannels
import cc.selfhosters.stbproxy.data.SessionController
import cc.selfhosters.stbproxy.data.ViewerPreferences
import cc.selfhosters.stbproxy.data.ZapScope
import cc.selfhosters.stbproxy.data.epg.EpgRepository
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.network.ApiClient
import cc.selfhosters.stbproxy.data.network.ApiException
import cc.selfhosters.stbproxy.data.recentChannels as resolveRecents
import cc.selfhosters.stbproxy.data.recentKey
import cc.selfhosters.stbproxy.data.removeRecent
import cc.selfhosters.stbproxy.ui.picker.channelsInGroup
import cc.selfhosters.stbproxy.ui.picker.effectiveGroupMode
import cc.selfhosters.stbproxy.ui.picker.launchGroupFor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Everything the split player screen renders (spec 2.6): the current channel
 * and its launch-Block zap list, the in-memory now/next map, the stream URL and
 * the surfaced playback error.
 */
data class PlayerUiState(
    val loading: Boolean = true,
    val lineupError: String? = null,
    val channel: Channel? = null,
    val scopeLabel: String = "",
    val groupMode: GroupMode = GroupMode.BLOCKS,
    val zapList: List<Channel> = emptyList(),
    val currentIndex: Int = 0,
    val streamUrl: String? = null,
    val playbackError: PlaybackError? = null,
    val waitingForTuner: Boolean = false,
    /** Waiting for a free tuner ran out ([TUNER_WAIT_LIMIT_SECONDS]) without one. */
    val tunerWaitGaveUp: Boolean = false,
    val prepareNonce: Int = 0,
    val nowNext: Map<String, NowNext> = emptyMap(),
    val now: Instant = Instant.now(),
    /** The whole lineup, so a recent channel outside the zap list can still be found. */
    val allChannels: List<Channel> = emptyList(),
    /** Channels watched before this one, newest first: Previous is the first. */
    val recents: List<Channel> = emptyList(),
)

/**
 * Drives the player (spec 2.6). Re-fetches `/api/lineup` for the channel and its
 * launch-Block zap list, resolves the stream URL, and holds one in-memory
 * now/next map. The map is recomputed against a fresh clock every minute and
 * re-fetched on foreground and when the current programme's `stop` passes.
 */
class PlayerViewModel(
    private val apiClient: ApiClient,
    private val epgRepository: EpgRepository,
    private val session: SessionController,
    private val viewerPreferences: ViewerPreferences,
    private val portal: String,
    private val channelId: String,
    private val scope: ZapScope,
    private val recentChannels: RecentChannels,
    private val account: () -> String?,
    private val clock: () -> Instant = Instant::now,
) : ViewModel() {

    private val _state = MutableStateFlow(PlayerUiState(scopeLabel = scopeLabel(scope)))
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var lastComputedAt: Instant = clock()
    /** When the guide was last fetched (or a fetch last failed): refetch boundaries count from here. */
    private var lastFetchedAt: Instant = clock()
    private var tickerJob: Job? = null
    private var waitJob: Job? = null
    /** The latest "no room" answer, so giving up (or Cancel) shows the server's reason again. */
    private var lastBusy: PlaybackError.AllTunersBusy? = null

    /** When the current channel was tuned, and the history from before it, if it came by zapping. */
    private var tunedAt: Instant = clock()
    private var zappedFrom: List<String>? = null

    init {
        load()
        viewModelScope.launch {
            recentChannels.byAccount.collect { publishRecents() }
        }
    }

    private fun load() {
        _state.update { it.copy(loading = true, lineupError = null) }
        viewModelScope.launch {
            try {
                val lineup = apiClient.fetchLineup()
                val mode = effectiveGroupMode(viewerPreferences.groupMode.value, lineup.blocks)
                val launched = lineup.channels.firstOrNull {
                    it.portal == portal && it.channelId == channelId
                }
                val list = scopeZapList(lineup.channels, scope, mode, launched)
                val channel = launched ?: list.firstOrNull()
                val index = channel?.let { c ->
                    list.indexOfFirst { it.portal == c.portal && it.channelId == c.channelId }
                } ?: -1
                _state.update {
                    it.copy(
                        loading = false,
                        zapList = list,
                        groupMode = mode,
                        channel = channel,
                        currentIndex = if (index < 0) 0 else index,
                        streamUrl = channel?.let { c -> apiClient.playUrl(c) },
                        lineupError = if (channel == null) CHANNEL_NOT_FOUND else null,
                        allChannels = lineup.channels,
                    )
                }
                if (channel != null) {
                    markTuned(channel, zapped = false)
                    refreshEpg()
                    startTicker()
                }
            } catch (e: ApiException) {
                if (e.code == 401) session.reportUnauthorized()
                _state.update {
                    it.copy(
                        loading = false,
                        lineupError = "Failed to load channels (HTTP ${e.code})",
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        loading = false,
                        lineupError = e.message ?: "Failed to load channels",
                    )
                }
            }
        }
    }

    /** Best-effort `/xmltv` re-fetch; a failed fetch keeps the previous map. */
    fun refreshEpg() {
        viewModelScope.launch {
            val map = epgRepository.fetch()
            val now = clock()
            lastComputedAt = now
            lastFetchedAt = now
            _state.update { it.copy(nowNext = if (map.isEmpty()) it.nowNext else map, now = now) }
        }
    }

    /** Re-fetch the guide whenever the app comes back to the foreground. */
    fun onForeground() {
        if (!_state.value.loading) refreshEpg()
    }

    /** Steps the current channel [delta] places through its launch scope. */
    fun zap(delta: Int) {
        val current = _state.value.channel ?: return
        val list = _state.value.zapList
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.portal == current.portal && it.channelId == current.channelId }
        val next = zapIndex(list.size, if (index < 0) 0 else index, delta)
        list.getOrNull(next)?.let { select(it, zapped = true) }
    }

    /** Zaps to the [index]-th row of the launch-Block list. */
    fun selectChannel(index: Int) {
        val target = _state.value.zapList.getOrNull(index) ?: return
        select(target, zapped = false)
    }

    /** Back to the channel watched before this one (Previous, or the remote's LAST key). */
    fun previous() {
        _state.value.recents.firstOrNull()?.let(::jumpTo)
    }

    /**
     * Plays a recent channel. One outside the zap list brings its own group's list
     * along, so Up/Down then step through the channels around it.
     */
    fun jumpTo(target: Channel) {
        val state = _state.value
        val inList = state.zapList.any { it.portal == target.portal && it.channelId == target.channelId }
        if (!inList && state.allChannels.isNotEmpty()) {
            val group = launchGroupFor(state.groupMode, target, null)
            _state.update {
                it.copy(zapList = channelsInGroup(state.groupMode, state.allChannels, group), scopeLabel = group)
            }
        }
        select(target, zapped = false)
    }

    fun clearRecents() {
        recentChannels.clear(account())
        zappedFrom = null
    }

    /** A long press on a recent tile: [channel] leaves the history (and stays out of a quick-zap restore). */
    fun removeFromRecents(channel: Channel) {
        recentChannels.remove(account(), channel)
        zappedFrom = zappedFrom?.let { removeRecent(it, recentKey(channel)) }
    }

    private fun select(target: Channel, zapped: Boolean) {
        val list = _state.value.zapList
        val index = list.indexOfFirst { it.portal == target.portal && it.channelId == target.channelId }
        // A channel zapped past in a few seconds doesn't push a real one out of the history.
        val before = zappedFrom
        if (before != null && passedThrough(tunedAt, clock())) recentChannels.restore(account(), before)
        _state.update {
            it.copy(
                channel = target,
                currentIndex = if (index < 0) 0 else index,
                streamUrl = apiClient.playUrl(target),
                playbackError = null,
                waitingForTuner = false,
                tunerWaitGaveUp = false,
                prepareNonce = it.prepareNonce + 1,
            )
        }
        waitJob?.cancel()
        markTuned(target, zapped)
    }

    private fun markTuned(channel: Channel, zapped: Boolean) {
        val acct = account()
        zappedFrom = if (zapped) recentChannels.keys(acct) else null
        tunedAt = clock()
        recentChannels.record(acct, channel)
        publishRecents()
    }

    private fun publishRecents() {
        _state.update {
            it.copy(recents = resolveRecents(recentChannels.keys(account()), it.allChannels, it.channel))
        }
    }

    /**
     * A surfaced stream failure; the sidebar stays live so the user can hop. While
     * waiting for a tuner another "no room" answer is expected and just waits on;
     * anything else ends the wait and shows.
     */
    fun onPlayerError(error: PlaybackError) {
        if (error is PlaybackError.AllTunersBusy) lastBusy = error
        if (_state.value.waitingForTuner && error is PlaybackError.AllTunersBusy) return
        waitJob?.cancel()
        _state.update { it.copy(playbackError = error, waitingForTuner = false) }
    }

    /** The stream is playing: a wait for a tuner has done its job. */
    fun onPlaying() {
        if (!_state.value.waitingForTuner) return
        waitJob?.cancel()
        _state.update { it.copy(waitingForTuner = false, tunerWaitGaveUp = false) }
    }

    /** Retry re-`prepare()`s from scratch (a progressive-live stream can't resume). */
    fun retry() {
        waitJob?.cancel()
        if (_state.value.lineupError != null) {
            load()
            return
        }
        _state.update {
            it.copy(
                playbackError = null,
                waitingForTuner = false,
                tunerWaitGaveUp = false,
                prepareNonce = it.prepareNonce + 1,
            )
        }
    }

    /**
     * Waits for a free tuner: tries the channel again every [WAIT_FOR_TUNER_MS] until
     * it plays ([onPlaying]), another kind of error shows, the viewer cancels, or
     * [TUNER_WAIT_LIMIT_SECONDS] pass.
     */
    fun waitForTuner() {
        if (_state.value.waitingForTuner) return
        (_state.value.playbackError as? PlaybackError.AllTunersBusy)?.let { lastBusy = it }
        val startedAt = clock()
        _state.update { it.copy(waitingForTuner = true, tunerWaitGaveUp = false, playbackError = null) }
        waitJob?.cancel()
        waitJob = viewModelScope.launch {
            while (isActive) {
                delay(WAIT_FOR_TUNER_MS)
                if (!_state.value.waitingForTuner) return@launch
                if (tunerWaitExpired(startedAt, clock())) {
                    stopWaiting(gaveUp = true)
                    return@launch
                }
                _state.update { it.copy(prepareNonce = it.prepareNonce + 1) }
            }
        }
    }

    /** Cancel on the waiting screen: back to the "no room" message and its buttons. */
    fun cancelWait() {
        if (_state.value.waitingForTuner) stopWaiting(gaveUp = false)
    }

    private fun stopWaiting(gaveUp: Boolean) {
        waitJob?.cancel()
        _state.update {
            it.copy(
                waitingForTuner = false,
                tunerWaitGaveUp = gaveUp,
                playbackError = lastBusy ?: PlaybackError.AllTunersBusy(),
            )
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (isActive) {
                delay(EPG_TICK_MS)
                onTick()
            }
        }
    }

    private fun onTick() {
        val now = clock()
        when (epgRefreshAction(now, lastComputedAt, refetchBoundary())) {
            EpgRefreshAction.REFETCH -> refreshEpg()
            EpgRefreshAction.RECOMPUTE -> {
                lastComputedAt = now
                _state.update { it.copy(now = now) }
            }
            EpgRefreshAction.NONE -> Unit
        }
    }

    private fun refetchBoundary(): Instant? {
        val epgId = _state.value.channel?.epgId ?: return null
        return guideRefetchAt(_state.value.nowNext[epgId], lastFetchedAt)
    }

    override fun onCleared() {
        tickerJob?.cancel()
        super.onCleared()
    }

    companion object {
        const val EPG_TICK_MS = 60_000L
        const val WAIT_FOR_TUNER_MS = 5_000L
        const val CHANNEL_NOT_FOUND = "This channel is no longer in the lineup."

        fun factory(
            apiClient: ApiClient,
            epgRepository: EpgRepository,
            session: SessionController,
            viewerPreferences: ViewerPreferences,
            portal: String,
            channelId: String,
            scope: ZapScope,
            recentChannels: RecentChannels,
            account: () -> String?,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                PlayerViewModel(
                    apiClient,
                    epgRepository,
                    session,
                    viewerPreferences,
                    portal,
                    channelId,
                    scope,
                    recentChannels,
                    account,
                )
            }
        }
    }
}
