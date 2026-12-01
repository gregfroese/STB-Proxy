package cc.selfhosters.stbproxy.ui.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaSession
import cc.selfhosters.stbproxy.di.LocalAppContainer
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.atomic.AtomicInteger

/**
 * What the media session may do to an On Demand player, through the screen's own
 * controller (so a pause from a headset reports progress like the ❚❚ button does).
 * The live player passes none: it has no pause today, and media keys keep it that way.
 */
interface SessionTransport {
    fun togglePause()
    fun seekTo(ms: Long)
}

/**
 * A media session (headset / Bluetooth / keyboard media keys, the PiP window's play and
 * pause, Google Assistant on TV) over [player] while this player screen is open, with
 * [info] as its title and artwork. Released when the screen goes.
 *
 * Deliberately no session service and no notification: the app still stops a stream
 * when hidden (picture-in-picture aside), so there is nothing to control from the
 * lock screen.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerMediaSessionEffect(player: Player, info: SessionInfo?, transport: SessionTransport?) {
    val context = LocalContext.current
    val container = LocalAppContainer.current
    val sessionPlayer = remember(player) { SessionPlayer(player, transport) }
    DisposableEffect(sessionPlayer) {
        // Artwork through the image client: the login goes to STB-Proxy only, never to portals.
        val artwork = DataSourceBitmapLoader(
            DataSourceBitmapLoader.DEFAULT_EXECUTOR_SERVICE.get(),
            OkHttpDataSource.Factory(container.imageHttpClient),
        )
        val session = runCatching {
            MediaSession.Builder(context, sessionPlayer)
                .setId("player-${sessionIds.incrementAndGet()}")
                .setBitmapLoader(CacheBitmapLoader(artwork))
                .build()
        }.getOrNull()
        onDispose { session?.release() }
    }
    SideEffect { sessionPlayer.info = info }
}

/** Session ids must be unique while alive: two player screens can overlap in a transition. */
private val sessionIds = AtomicInteger()

/** The seek-back / seek-forward step of a Bluetooth or keyboard key, as the ⟲10 / 10⟳ buttons. */
private const val SEEK_STEP_MS = 10_000L

/** Read-only commands every session offers (what is playing, its tracks and volume). */
private val READ_COMMANDS = intArrayOf(
    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
    Player.COMMAND_GET_TIMELINE,
    Player.COMMAND_GET_METADATA,
    Player.COMMAND_GET_AUDIO_ATTRIBUTES,
    Player.COMMAND_GET_VOLUME,
    Player.COMMAND_GET_DEVICE_VOLUME,
    Player.COMMAND_GET_TRACKS,
    Player.COMMAND_GET_TEXT,
)

/** What an On Demand session adds: play/pause and seeking within the title. */
private val TRANSPORT_COMMANDS = intArrayOf(
    Player.COMMAND_PLAY_PAUSE,
    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
    Player.COMMAND_SEEK_BACK,
    Player.COMMAND_SEEK_FORWARD,
)

/**
 * The player as the session sees it: only the commands above (so nothing outside can
 * stop, replace or, for live, pause the stream), our title and artwork, and play/pause
 * and seeks routed to the screen's [transport].
 */
@OptIn(UnstableApi::class)
private class SessionPlayer(
    wrapped: Player,
    private val transport: SessionTransport?,
) : ForwardingSimpleBasePlayer(wrapped) {

    var info: SessionInfo? = null
        set(value) {
            if (field == value) return
            field = value
            invalidateState()
        }

    override fun getState(): State {
        val state = super.getState()
        val allowed = if (transport != null) READ_COMMANDS + TRANSPORT_COMMANDS else READ_COMMANDS
        val commands = Player.Commands.Builder().apply {
            allowed.filter(state.availableCommands::contains).forEach(::add)
        }.build()
        val builder = state.buildUpon().setAvailableCommands(commands)
        val info = info
        if (info != null && !state.timeline.isEmpty) {
            val metadata = state.currentMetadata.buildUpon().populate(info.toMetadata()).build()
            builder.setPlaylist(state.timeline, state.currentTracks, metadata)
        }
        if (transport != null) builder.setSeekBackIncrementMs(SEEK_STEP_MS).setSeekForwardIncrementMs(SEEK_STEP_MS)
        return builder.build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (transport != null && playWhenReady != player.playWhenReady) transport.togglePause()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (transport != null && positionMs != C.TIME_UNSET) transport.seekTo(positionMs)
        return Futures.immediateVoidFuture()
    }
}

private fun SessionInfo.toMetadata(): MediaMetadata = MediaMetadata.Builder()
    .setTitle(title)
    .setDisplayTitle(title)
    .setArtist(subtitle)
    .setSubtitle(subtitle)
    .setArtworkUri(artworkUrl?.let(Uri::parse))
    .build()
