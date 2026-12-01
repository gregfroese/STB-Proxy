package cc.selfhosters.stbproxy.ui.common

import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import cc.selfhosters.stbproxy.data.AspectMode
import kotlin.math.roundToInt

/** The activity's [PipCoordinator]; null outside MainActivity (previews). */
val LocalPip = staticCompositionLocalOf<PipCoordinator?> { null }

/** True while the activity is shown as a picture-in-picture window. */
@Composable
fun rememberIsInPipMode(): Boolean {
    val activity = LocalContext.current.findActivity() as? ComponentActivity ?: return false
    var inPip by remember(activity) { mutableStateOf(activity.isInPictureInPictureMode) }
    DisposableEffect(activity) {
        val listener = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        activity.addOnPictureInPictureModeChangedListener(listener)
        // It may have changed between the first read and now.
        inPip = activity.isInPictureInPictureMode
        onDispose { activity.removeOnPictureInPictureModeChangedListener(listener) }
    }
    return inPip
}

/**
 * Offers PiP for the player on show: leaving the app while [player] plays shrinks it
 * to a PiP window (see [shouldAutoEnterPip]); [allowed] false (an error or session
 * message up) leaves the app's stop-when-hidden rule alone. [videoBounds] is where the
 * picture is in the window (for the animation). Disposing (leaving the player) takes
 * the offer back, so no other screen ever goes to PiP.
 *
 * Returns the PiP button's action, or null when the device has no PiP (TV, low-RAM
 * phones): then the button isn't shown.
 */
@Composable
fun pictureInPictureOffer(
    player: Player,
    aspect: AspectMode,
    videoBounds: Rect?,
    allowed: Boolean,
): (() -> Unit)? {
    val pip = LocalPip.current ?: return null
    if (!pip.supported) return null
    val owner = remember { Any() }
    val inPip = rememberIsInPipMode()

    var playWhenReady by remember(player) { mutableStateOf(player.playWhenReady) }
    var playbackState by remember(player) { mutableIntStateOf(player.playbackState) }
    var videoSize by remember(player) { mutableStateOf(player.videoSize) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(value: Boolean, reason: Int) {
                playWhenReady = value
            }

            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
            }

            override fun onVideoSizeChanged(size: VideoSize) {
                videoSize = size
            }
        }
        player.addListener(listener)
        // The screen may have started the player before this listener came (the On Demand
        // player loads in an earlier effect): catch up with what it missed.
        playWhenReady = player.playWhenReady
        playbackState = player.playbackState
        videoSize = player.videoSize
        onDispose { player.removeListener(listener) }
    }

    // The bounds are the full player's: while in PiP they'd be the small window's, which
    // would spoil the animation back.
    val lastRect = remember { arrayOfNulls<PipRect>(1) }
    val sourceRect = if (inPip) {
        lastRect[0]
    } else {
        videoBounds?.let {
            PipRect(it.left.roundToInt(), it.top.roundToInt(), it.right.roundToInt(), it.bottom.roundToInt())
        }?.takeUnless { it.isEmpty }.also { lastRect[0] = it }
    }

    val request = PipRequest(
        autoEnter = shouldAutoEnterPip(pip.supported, allowed, playWhenReady, playbackState),
        aspect = pipAspectRatio(videoSize.width, videoSize.height, videoSize.pixelWidthHeightRatio, aspect),
        sourceRect = sourceRect,
    )
    LaunchedEffect(request) { pip.update(owner, request) }
    DisposableEffect(pip) { onDispose { pip.release(owner) } }
    return { pip.enterNow() }
}

/** All a player shows in its PiP window: the picture (and its subtitles), nothing else. */
@Composable
fun PipPicture(player: Player, aspect: AspectMode, showVideo: Boolean = true) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (showVideo) VideoSurface(player = player, aspect = aspect, showSubtitles = true, modifier = Modifier.fillMaxSize())
    }
}

/** The PiP button's glyph: a screen with a small picture in its corner. */
@Composable
fun PipGlyph(color: Color = Color.White, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(width = size, height = size * 0.78f)) {
        val stroke = 1.6.dp.toPx()
        val radius = CornerRadius(2.dp.toPx())
        drawRoundRect(
            color = color,
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(this.size.width - stroke, this.size.height - stroke),
            cornerRadius = radius,
            style = Stroke(stroke),
        )
        val inner = Size(this.size.width * 0.48f, this.size.height * 0.46f)
        drawRoundRect(
            color = color,
            topLeft = Offset(this.size.width - inner.width - stroke * 1.8f, this.size.height - inner.height - stroke * 1.8f),
            size = inner,
            cornerRadius = radius,
        )
    }
}
