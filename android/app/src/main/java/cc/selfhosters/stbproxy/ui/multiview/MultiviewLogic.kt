package cc.selfhosters.stbproxy.ui.multiview

import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.ui.player.PlaybackError

/** Number of cells a Multiview grid always has (spec 2.7: TV 2x2). */
const val MULTIVIEW_SLOTS = 4

/**
 * The grid arrangement the viewer can pick for Multiview on TV (spec 2.7 follow-up).
 * [columns] x [rows] Tiles are shown, in slot order, out of the [MULTIVIEW_SLOTS] slots.
 */
enum class MultiviewLayout(val columns: Int, val rows: Int, val label: String) {
    ONE_BY_ONE(1, 1, "1×1"),
    TWO_BY_ONE(2, 1, "2×1"),
    ONE_BY_TWO(1, 2, "1×2"),
    TWO_BY_TWO(2, 2, "2×2"),
}

/** The Tiles a [layout] shows, in slot order. */
fun visibleTiles(tiles: List<MultiviewTile>, layout: MultiviewLayout): List<MultiviewTile> =
    tiles.take(layout.columns * layout.rows)

/**
 * The Tile the D-pad moves to from [slot] on a [columns] x [rows] grid, clamped to the
 * grid. Used to drive TV navigation without relying on Compose focus.
 */
fun moveFocusSlot(slot: Int, columns: Int, rows: Int, dx: Int, dy: Int): Int {
    val col = (slot % columns + dx).coerceIn(0, columns - 1)
    val row = (slot / columns + dy).coerceIn(0, rows - 1)
    return row * columns + col
}

/**
 * Tuner budget used when `GET /discover.json` can't be read (spec 2.7). The
 * proxy's own `tunerCount()` floors at 1, but a budget of 1 would render a 2x2
 * grid almost entirely busy on first launch, so the app assumes the common
 * consumer tuner count of 2; discovery overwrites it when reachable.
 */
const val DEFAULT_TUNER_COUNT = 2

/**
 * One cell of the Multiview grid (GLOSSARY **Tile**). [slot] is the stable
 * identity of the cell so a Tile survives a swap/remove/reorder; [channel] is
 * the stream it currently shows, or null when empty.
 */
data class MultiviewTile(
    val slot: Int,
    val channel: Channel? = null,
)

/** A fresh grid of [count] empty tiles, slots `0 until count`. */
fun emptyTiles(count: Int = MULTIVIEW_SLOTS): List<MultiviewTile> =
    (0 until count).map { MultiviewTile(slot = it) }

/**
 * The slots that may open a stream given [tunerCount] (spec 2.7). Distinct
 * channels cost one tuner each; a later Tile on an already-open channel shares
 * it and costs nothing extra; empty Tiles never consume a tuner. Tiles whose
 * channel cannot get a tuner are left out and render "All tuners busy".
 *
 * Tiles are consumed in slot order, so which Tile loses the race is
 * deterministic.
 */
fun playableSlots(tiles: List<MultiviewTile>, tunerCount: Int): Set<Int> {
    val budget = tunerCount.coerceAtLeast(1)
    val opened = LinkedHashSet<Pair<String, String>>()
    val playable = LinkedHashSet<Int>()
    for (tile in tiles.sortedBy { it.slot }) {
        val channel = tile.channel ?: continue
        val key = channel.portal to channel.channelId
        if (key in opened || opened.size < budget) {
            opened.add(key)
            playable.add(tile.slot)
        }
    }
    return playable
}

/** Slots with a channel but no tuner to open it (spec 2.7). */
fun overBudgetSlots(tiles: List<MultiviewTile>, tunerCount: Int): Set<Int> {
    val playable = playableSlots(tiles, tunerCount)
    return tiles.filter { it.channel != null && it.slot !in playable }.map { it.slot }.toSet()
}

/** How many distinct channels the grid is asking for (the tuner-demand figure). */
fun distinctChannelCount(tiles: List<MultiviewTile>): Int =
    tiles.mapNotNull { it.channel }.distinctBy { it.portal to it.channelId }.size

/** Exchange the channels held by slots [a] and [b] (spec 2.7 Swap). */
fun swapTiles(tiles: List<MultiviewTile>, a: Int, b: Int): List<MultiviewTile> {
    if (a == b) return tiles
    val tileA = tiles.firstOrNull { it.slot == a } ?: return tiles
    val tileB = tiles.firstOrNull { it.slot == b } ?: return tiles
    return tiles.map {
        when (it.slot) {
            a -> it.copy(channel = tileB.channel)
            b -> it.copy(channel = tileA.channel)
            else -> it
        }
    }
}

/** Clear the channel held by [slot] (spec 2.7 Remove); the cell stays in place. */
fun removeTile(tiles: List<MultiviewTile>, slot: Int): List<MultiviewTile> =
    tiles.map { if (it.slot == slot) it.copy(channel = null) else it }

/** Put [channel] into [slot] (spec 2.7 Pick). */
fun assignChannel(tiles: List<MultiviewTile>, slot: Int, channel: Channel): List<MultiviewTile> =
    tiles.map { if (it.slot == slot) it.copy(channel = channel) else it }

/**
 * The single audio-source slot (spec 2.7). Exactly one Tile is unmuted:
 * [requested] when it still holds a channel, otherwise the lowest playable
 * non-empty slot; null when the grid is empty. When [playable] is supplied the
 * audio is kept on a Tile that can actually play, so a busy Tile never becomes
 * the (silent) audio source.
 */
fun effectiveAudioSlot(
    tiles: List<MultiviewTile>,
    requested: Int?,
    playable: Set<Int>? = null,
): Int? {
    val nonEmpty = tiles.filter { it.channel != null }.map { it.slot }.sorted()
    if (nonEmpty.isEmpty()) return null
    val pool = playable?.let { nonEmpty.filter(it::contains) }.orEmpty().ifEmpty { nonEmpty }
    return if (requested != null && requested in pool) requested else pool.first()
}

/** What a Tile renders (spec 2.7): the normal case is [Live]. */
sealed interface TileStatus {
    /** No channel assigned. */
    data object Empty : TileStatus

    /** A channel is assigned and the player is running (or connecting). */
    data object Live : TileStatus

    /** No free tuner: either proactively over budget or a live 503. */
    data object TunerBusy : TileStatus

    /** A per-Tile stream failure (unreachable / redirect). */
    data class Failed(val error: PlaybackError) : TileStatus
}

/**
 * Derives a Tile's status from the budget and its own last [error]. A live 503
 * is folded into [TileStatus.TunerBusy] so both the proactive and reactive cases
 * render the same inline state (spec 2.7).
 */
fun tileStatus(
    tile: MultiviewTile,
    overBudget: Set<Int>,
    error: PlaybackError?,
): TileStatus = when {
    tile.channel == null -> TileStatus.Empty
    error is PlaybackError.AllTunersBusy -> TileStatus.TunerBusy
    error != null -> TileStatus.Failed(error)
    tile.slot in overBudget -> TileStatus.TunerBusy
    else -> TileStatus.Live
}

/**
 * How long a Tile may show no new video frame while it should be playing before it is
 * restarted. Long enough for a live stream to start (or rebuffer briefly), short enough
 * that a frozen Tile doesn't sit there.
 */
const val TILE_STALL_MS = 10_000L

/** Automatic restarts allowed per Tile within [AUTO_RESTART_WINDOW_MS]; past that it gives up. */
const val MAX_AUTO_RESTARTS = 3
const val AUTO_RESTART_WINDOW_MS = 120_000L

/**
 * Notices a Tile whose picture has stopped: fed the player's rendered-frame count about
 * once a second, it reports a stall once no new frame has arrived for [stallMs] while the
 * Tile should be playing (ready or buffering, not paused or failed). Either a stuck
 * decoder or a stream that stopped arriving looks the same here, and a restart is the
 * cure for both.
 */
class StallDetector(private val stallMs: Long = TILE_STALL_MS) {
    private var lastFrames: Long? = null
    private var lastProgressAt = 0L

    /** Start watching afresh, e.g. after the Tile was (re)prepared. */
    fun reset(now: Long) {
        lastFrames = null
        lastProgressAt = now
    }

    /** True when the Tile counts as stuck now; it then starts a fresh wait. */
    fun check(now: Long, renderedFrames: Long, playing: Boolean): Boolean {
        if (!playing || renderedFrames != lastFrames) {
            lastFrames = renderedFrames
            lastProgressAt = now
            return false
        }
        if (now - lastProgressAt >= stallMs) {
            lastProgressAt = now
            return true
        }
        return false
    }
}

/**
 * Whether a stuck Tile may be restarted again, given when it was restarted automatically
 * before ([restarts], times in ms): at most [MAX_AUTO_RESTARTS] within the last
 * [AUTO_RESTART_WINDOW_MS], so a channel that freezes straight away doesn't reconnect forever.
 */
fun autoRestartAllowed(restarts: List<Long>, now: Long): Boolean =
    restarts.count { now - it < AUTO_RESTART_WINDOW_MS } < MAX_AUTO_RESTARTS

/**
 * A grid as an Account last left it: its [layout], each slot's channel key
 * (`portal:channelId`, or null for an empty slot) and which slot had the sound.
 */
data class SavedGrid(
    val layout: MultiviewLayout,
    val keys: List<String?>,
    val audio: Int?,
)

/** The grid in [tiles] ready to remember. */
fun savedGrid(tiles: List<MultiviewTile>, layout: MultiviewLayout, audio: Int?): SavedGrid =
    SavedGrid(
        layout = layout,
        keys = tiles.sortedBy { it.slot }.map { tile -> tile.channel?.let { "${it.portal}:${it.channelId}" } },
        audio = audio,
    )

/** "TWO_BY_TWO|1:9,,2:5,|0": the layout, the slots' keys (empty for none), then the audio slot. */
fun encodeGrid(grid: SavedGrid): String =
    listOf(grid.layout.name, grid.keys.joinToString(",") { it.orEmpty() }, grid.audio?.toString().orEmpty())
        .joinToString("|")

/** [encodeGrid]'s text back as a grid, or null when it isn't one (nothing saved, an old format). */
fun decodeGrid(encoded: String?): SavedGrid? {
    val parts = encoded?.split("|") ?: return null
    if (parts.size != 3) return null
    val layout = MultiviewLayout.entries.firstOrNull { it.name == parts[0] } ?: return null
    val keys = parts[1].split(",").map { key -> key.takeIf { it.contains(':') } }
    return SavedGrid(layout, keys.take(MULTIVIEW_SLOTS), parts[2].toIntOrNull())
}

/** The Tiles a [grid] names, with the channels still in the lineup (others come back empty). */
fun restoreTiles(grid: SavedGrid, channels: List<Channel>): List<MultiviewTile> {
    val byKey = channels.associateBy { "${it.portal}:${it.channelId}" }
    return emptyTiles().map { tile -> tile.copy(channel = grid.keys.getOrNull(tile.slot)?.let(byKey::get)) }
}

/**
 * Multiview opened from the player: [seed] (the channel playing) gets a Tile. Already in
 * the grid, it stays where it is; otherwise it takes the first empty slot the [layout]
 * shows, else the first slot. Returns the Tiles and the seed's slot, which gets the sound.
 */
fun seedTiles(tiles: List<MultiviewTile>, layout: MultiviewLayout, seed: Channel): Pair<List<MultiviewTile>, Int> {
    tiles.firstOrNull { it.channel?.portal == seed.portal && it.channel.channelId == seed.channelId }
        ?.let { return tiles to it.slot }
    val shown = visibleTiles(tiles, layout)
    val slot = shown.firstOrNull { it.channel == null }?.slot ?: shown.first().slot
    return assignChannel(tiles, slot, seed) to slot
}
