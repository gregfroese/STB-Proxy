package cc.selfhosters.stbproxy.ui.multiview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.PortalScreen
import cc.selfhosters.stbproxy.data.SessionController
import cc.selfhosters.stbproxy.data.ViewerPreferences
import cc.selfhosters.stbproxy.data.epg.EpgRepository
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.TunerStatus
import cc.selfhosters.stbproxy.data.network.ApiClient
import cc.selfhosters.stbproxy.data.network.ApiException
import cc.selfhosters.stbproxy.ui.player.PlaybackError
import cc.selfhosters.stbproxy.ui.player.zapWithin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Everything the Multiview grid renders (spec 2.7): the fixed set of Tiles, the
 * resolved stream URL per Tile, the tuner budget (discovered or defaulted), the
 * single audio-source slot, the armed swap slot, and the Tile awaiting a channel
 * from the picker overlay.
 */
data class MultiviewUiState(
    val loading: Boolean = true,
    val lineupError: String? = null,
    val blocks: List<String> = emptyList(),
    val channels: List<Channel> = emptyList(),
    val groupMode: GroupMode = GroupMode.BLOCKS,
    /** What's on now / next per `epgId`, for the picker's show tiles (best effort). */
    val nowNext: Map<String, NowNext> = emptyMap(),
    /** The picker's portal filter: Live TV's saved choice, shared with it (null = all). */
    val portalPref: String? = null,
    val tiles: List<MultiviewTile> = emptyTiles(),
    val tunerCount: Int = DEFAULT_TUNER_COUNT,
    val tunerCountKnown: Boolean = false,
    val audioRequested: Int? = 0,
    val swapFrom: Int? = null,
    val pickFor: Int? = null,
    val focusSlot: Int = 0,
    val errors: Map<Int, PlaybackError> = emptyMap(),
    val prepareNonces: Map<Int, Int> = emptyMap(),
    val layout: MultiviewLayout = MultiviewLayout.TWO_BY_TWO,
) {
    /** The Tiles the current layout actually shows. */
    val shownTiles: List<MultiviewTile> get() = visibleTiles(tiles, layout)

    /** The slots that may open a stream with the current budget (spec 2.7). */
    val playableSlots: Set<Int> get() = playableSlots(shownTiles, tunerCount)

    /** Slots with a channel but no tuner for it. */
    val overBudget: Set<Int> get() = overBudgetSlots(shownTiles, tunerCount)

    /** The one Tile that is unmuted (spec 2.7), or null when the grid is empty. */
    val audioSlot: Int? get() = effectiveAudioSlot(shownTiles, audioRequested, playableSlots)

    /** Distinct channels currently requested — the tuner-demand figure. */
    val tunersUsed: Int get() = distinctChannelCount(shownTiles)
}

/**
 * Drives the Multiview grid (spec 2.7): loads the lineup, discovers the tuner
 * budget best-effort, and applies the pure grid operations (pick / swap / remove
 * / audio / retry) to a [StateFlow].
 */
class MultiviewViewModel(
    private val apiClient: ApiClient,
    private val session: SessionController,
    private val viewerPreferences: ViewerPreferences,
    private val epgRepository: EpgRepository,
    /** The signed-in Account: each remembers its own last grid on this device. */
    private val account: () -> String? = { null },
    /** `portal:channelId` of the channel the player had on, for a Tile of its own. */
    private val seed: String? = null,
    /** `GET /api/tuners` as polled while Multiview shows: its total is the Tuner budget. */
    private val tuners: StateFlow<TunerStatus?>? = null,
) : ViewModel() {

    /** The remembered grid (and [seed]) is applied once, on the first lineup. */
    private var restored = false

    private val _state = MutableStateFlow(
        MultiviewUiState(
            groupMode = viewerPreferences.groupMode.value,
            portalPref = viewerPreferences.portalFilter(PortalScreen.LIVE).value,
        ),
    )
    val state: StateFlow<MultiviewUiState> = _state.asStateFlow()

    init {
        load()
        // The server's own Tuner count, once it is known, over discover.json's.
        viewModelScope.launch {
            tuners?.collect { status ->
                val total = status?.total?.takeIf { it > 0 } ?: return@collect
                _state.update { it.copy(tunerCount = total, tunerCountKnown = true) }
            }
        }
        viewModelScope.launch {
            viewerPreferences.groupMode.collect { mode ->
                _state.update { it.copy(groupMode = mode) }
            }
        }
        viewModelScope.launch {
            viewerPreferences.portalFilter(PortalScreen.LIVE).collect { portal ->
                _state.update { it.copy(portalPref = portal) }
            }
        }
        // Remember the grid (layout, channels, sound) for next time, once it's been restored.
        viewModelScope.launch {
            _state
                .map { savedGrid(it.tiles, it.layout, it.audioRequested) }
                .distinctUntilChanged()
                .collect { grid ->
                    if (restored) viewerPreferences.setMultiviewGrid(account(), encodeGrid(grid))
                }
        }
    }

    /** The picker's portal filter: the same remembered choice as Live TV's. */
    fun onPortalChange(portal: String?) {
        viewerPreferences.setPortalFilter(PortalScreen.LIVE, portal)
    }

    /** The picker's Blocks / Genres chips: the same device-wide choice as Live TV and Settings. */
    fun onGroupModeChange(mode: GroupMode) {
        viewerPreferences.setGroupMode(mode)
    }

    /** Best-effort now/next for the picker's tiles; a failure leaves them without guide data. */
    private fun refreshEpg() {
        viewModelScope.launch {
            val nowNext = epgRepository.fetch()
            _state.update { it.copy(nowNext = nowNext) }
        }
    }

    fun load() {
        _state.update { it.copy(loading = true, lineupError = null) }
        viewModelScope.launch {
            try {
                val lineup = apiClient.fetchLineup()
                val discovered = tuners?.value?.total?.takeIf { it > 0 }
                    ?: runCatching { apiClient.fetchTunerCount() }.getOrNull()
                val firstLoad = !restored
                // Before the update: the collector that saves the grid runs inside it
                // (Main.immediate), and must already save the restored/seeded grid.
                restored = true
                _state.update { state ->
                    var next = state.copy(
                        loading = false,
                        lineupError = null,
                        blocks = lineup.blocks,
                        channels = lineup.channels,
                        tunerCount = discovered ?: DEFAULT_TUNER_COUNT,
                        tunerCountKnown = discovered != null,
                    )
                    if (firstLoad) next = withRemembered(next, lineup.channels)
                    next
                }
                refreshEpg()
            } catch (e: ApiException) {
                if (e.code == 401) session.reportUnauthorized()
                _state.update {
                    it.copy(loading = false, lineupError = "Failed to load channels (HTTP ${e.code})")
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(loading = false, lineupError = e.message ?: "Failed to load channels")
                }
            }
        }
    }

    /**
     * The grid this Account last left (its layout, channels still in the lineup and the
     * sound), then the player's channel ([seed]) in a Tile of its own, with the sound.
     */
    private fun withRemembered(state: MultiviewUiState, channels: List<Channel>): MultiviewUiState {
        var next = state
        decodeGrid(viewerPreferences.multiviewGrid(account()))?.let { grid ->
            next = next.copy(tiles = restoreTiles(grid, channels), layout = grid.layout, audioRequested = grid.audio)
        }
        val seeded = seed?.let { key -> channels.firstOrNull { "${it.portal}:${it.channelId}" == key } }
        if (seeded != null) {
            val (tiles, slot) = seedTiles(next.tiles, next.layout, seeded)
            next = next.copy(tiles = tiles, audioRequested = slot, focusSlot = slot)
        }
        return next
    }

    /** The grid's channels as zap keys, in slot order: a Tile's Full screen steps through them. */
    fun gridKeys(): List<String> =
        _state.value.shownTiles.mapNotNull { tile -> tile.channel?.let { "${it.portal}:${it.channelId}" } }.distinct()

    /** The absolute `/play` URL a Tile should open, or null when it holds none. */
    fun streamUrlFor(tile: MultiviewTile): String? =
        tile.channel?.let { apiClient.playUrl(it) }

    fun setFocus(slot: Int) {
        _state.update { it.copy(focusSlot = slot) }
    }

    /** Choose the TV grid arrangement (2x1, 1x2, 2x2, 1x1). */
    fun setLayout(layout: MultiviewLayout) {
        _state.update {
            it.copy(layout = layout, focusSlot = it.focusSlot.coerceIn(0, layout.columns * layout.rows - 1))
        }
    }

    /** Step to the next grid arrangement — one remote-friendly button cycles them. */
    fun cycleLayout() {
        _state.update {
            val all = MultiviewLayout.entries
            val next = all[(all.indexOf(it.layout) + 1) % all.size]
            it.copy(layout = next, focusSlot = it.focusSlot.coerceIn(0, next.columns * next.rows - 1))
        }
    }

    /** Opens the picker overlay to choose [slot]'s channel (spec 2.7 Pick). */
    fun openPicker(slot: Int) {
        _state.update { it.copy(pickFor = slot, focusSlot = slot) }
    }

    fun dismissPicker() {
        _state.update { it.copy(pickFor = null) }
    }

    /** Applies the overlay's chosen channel to the Tile awaiting it. */
    fun pick(channel: Channel) {
        _state.update { state ->
            val slot = state.pickFor ?: return@update state
            state.copy(
                tiles = assignChannel(state.tiles, slot, channel),
                pickFor = null,
                errors = state.errors - slot,
                focusSlot = slot,
            )
        }
    }

    /** Arms [slot] for swap, or completes the exchange when one is armed. */
    fun swap(slot: Int) {
        _state.update { state ->
            val from = state.swapFrom
            when {
                from == null -> state.copy(swapFrom = slot)
                from == slot -> state.copy(swapFrom = null)
                else -> state.copy(
                    tiles = swapTiles(state.tiles, from, slot),
                    swapFrom = null,
                    errors = state.errors - from - slot,
                    focusSlot = slot,
                )
            }
        }
    }

    /**
     * Tapping a Tile body: completes an armed swap when another Tile is tapped,
     * otherwise just moves focus (spec 2.7 Swap).
     */
    fun onTileClick(slot: Int) {
        _state.update { state ->
            val from = state.swapFrom
            when {
                from != null && from != slot -> state.copy(
                    tiles = swapTiles(state.tiles, from, slot),
                    swapFrom = null,
                    errors = state.errors - from - slot,
                    focusSlot = slot,
                )
                from == slot -> state.copy(swapFrom = null)
                else -> state.copy(focusSlot = slot)
            }
        }
    }

    fun remove(slot: Int) {
        _state.update {
            it.copy(tiles = removeTile(it.tiles, slot), errors = it.errors - slot)
        }
    }

    /** Moves the single audio source to [slot] (spec 2.7). */
    fun setAudio(slot: Int) {
        _state.update { it.copy(audioRequested = slot) }
    }

    /**
     * Ticket 10: steps [slot]'s channel through the whole lineup (wrap), reusing the
     * same assign path as the picker overlay. TV targets the focused tile; the screen
     * passes the audio slot on phone.
     */
    fun zapTile(slot: Int, delta: Int) {
        _state.update { state ->
            val current = state.tiles.firstOrNull { it.slot == slot }?.channel ?: return@update state
            val target = zapWithin(state.channels, current, delta) ?: return@update state
            state.copy(tiles = assignChannel(state.tiles, slot, target), errors = state.errors - slot)
        }
    }

    /** When each Tile was last restarted automatically (ms), for [autoRestartAllowed]. */
    private val autoRestarts = mutableMapOf<Int, List<Long>>()

    /**
     * A Tile's picture stopped (see StallDetector): re-prepare it, unless it has already
     * been restarted [MAX_AUTO_RESTARTS] times lately, then show that it keeps freezing.
     */
    fun onTileStalled(slot: Int, now: Long) {
        val recent = autoRestarts[slot].orEmpty().filter { now - it < AUTO_RESTART_WINDOW_MS }
        if (!autoRestartAllowed(recent, now)) {
            autoRestarts[slot] = recent
            onTileError(slot, PlaybackError.KeepsFreezing)
            return
        }
        autoRestarts[slot] = recent + now
        prepareAgain(slot)
    }

    /** Per-Tile retry (the viewer's): clears this Tile's error and re-prepares only it. */
    fun retry(slot: Int) {
        autoRestarts.remove(slot)  // the viewer asked: give it a fresh set of automatic restarts
        prepareAgain(slot)
    }

    private fun prepareAgain(slot: Int) {
        _state.update {
            it.copy(
                errors = it.errors - slot,
                prepareNonces = it.prepareNonces + (slot to (it.prepareNonces[slot] ?: 0) + 1),
            )
        }
    }

    fun onTileError(slot: Int, error: PlaybackError) {
        _state.update { it.copy(errors = it.errors + (slot to error)) }
    }

    companion object {
        fun factory(
            apiClient: ApiClient,
            session: SessionController,
            viewerPreferences: ViewerPreferences,
            epgRepository: EpgRepository,
            account: () -> String? = { null },
            seed: String? = null,
            tuners: StateFlow<TunerStatus?>? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { MultiviewViewModel(apiClient, session, viewerPreferences, epgRepository, account, seed, tuners) }
        }
    }
}
