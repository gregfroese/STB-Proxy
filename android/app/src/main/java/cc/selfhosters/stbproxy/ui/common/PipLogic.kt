package cc.selfhosters.stbproxy.ui.common

import androidx.media3.common.Player
import cc.selfhosters.stbproxy.data.AspectMode
import kotlin.math.roundToLong

/**
 * Picture-in-picture on a phone (the live player and the On Demand player; never TV,
 * never Multiview). The rules here are plain Kotlin; [PictureInPicture.kt] wires them
 * to the activity.
 *
 * The app stops a stream when it is hidden, so its tuner is free at once. PiP is the
 * one exception: the stream keeps playing in the small window, and closing the window
 * stops it exactly as leaving the app does.
 */

/** A PiP window shape, as Android's `Rational` wants it. */
data class PipAspect(val numerator: Int, val denominator: Int)

/** A rectangle in window pixels: where the picture is, so Android can animate from it. */
data class PipRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val isEmpty: Boolean get() = right <= left || bottom <= top
}

/** The widest PiP window Android allows (2.39:1); the tallest is its inverse. */
val PIP_WIDEST = PipAspect(239, 100)
val PIP_TALLEST = PipAspect(100, 239)

private val DEFAULT_SHAPE = PipAspect(16, 9)

/**
 * The PiP window's shape for a video [width] x [height] (pixels, with [pixelRatio] for
 * anamorphic SD), honouring a forced [mode] (16:9 or 4:3). Unknown sizes give 16:9;
 * anything outside Android's limits is clamped to them (Android refuses the window
 * otherwise).
 */
fun pipAspectRatio(width: Int, height: Int, pixelRatio: Float, mode: AspectMode): PipAspect {
    when (mode) {
        AspectMode.WIDE -> return DEFAULT_SHAPE
        AspectMode.STANDARD -> return PipAspect(4, 3)
        AspectMode.AUTO, AspectMode.ZOOM -> if (width <= 0 || height <= 0) return DEFAULT_SHAPE
    }
    val pixels = if (pixelRatio.isFinite() && pixelRatio > 0f) pixelRatio.toDouble() else 1.0
    // Hundredths of a pixel keep 720x576 at 64:45 an exact 16:9 once reduced.
    val numerator = (width * pixels * 100).roundToLong()
    val denominator = height * 100L
    return when {
        // Compared after rounding, so a shape just inside a limit can't round past it.
        numerator * PIP_WIDEST.denominator >= denominator * PIP_WIDEST.numerator -> PIP_WIDEST
        numerator * PIP_TALLEST.denominator <= denominator * PIP_TALLEST.numerator -> PIP_TALLEST
        else -> reduced(numerator, denominator)
    }
}

private fun reduced(numerator: Long, denominator: Long): PipAspect {
    tailrec fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
    val d = gcd(numerator, denominator).coerceAtLeast(1)
    return PipAspect((numerator / d).toInt(), (denominator / d).toInt())
}

/**
 * Whether leaving the app (Home, the home gesture, Recents) should shrink the player to
 * PiP rather than stop it: only on a device that supports PiP, only when the screen
 * allows it ([allowed]: no error or session message up), and only while the stream is
 * actually playing (wanted, and ready or buffering). Paused, ended or failed players
 * stop as before.
 */
fun shouldAutoEnterPip(
    supported: Boolean,
    allowed: Boolean,
    playWhenReady: Boolean,
    playbackState: Int,
): Boolean = supported && allowed && playWhenReady &&
    (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING)

/** What the player screen on show asks of PiP. */
data class PipRequest(
    /** Leaving the app enters PiP (see [shouldAutoEnterPip]). */
    val autoEnter: Boolean,
    val aspect: PipAspect,
    /** The picture's bounds, for the enter animation; null while unknown. */
    val sourceRect: PipRect?,
)

/**
 * The activity's single PiP setting, shared by the player screens. The screen that
 * last [update]d owns it; a screen leaving [release]s only its own request, so a new
 * player composed before the old one is disposed keeps its setting. With no owner,
 * leaving the app never enters PiP (Home, Live TV, Guide, Multiview...).
 *
 * [apply] pushes the setting to the activity (Android 12+ enters PiP by itself from
 * it); [enter] enters PiP now (the PiP button, and Android 8-11's leave hint).
 */
class PipCoordinator(
    val supported: Boolean,
    private val apply: (PipRequest?) -> Unit,
    private val enter: (PipRequest) -> Unit,
) {
    private var owner: Any? = null
    private var request: PipRequest? = null

    /** The current request (null when no player screen has one). */
    val current: PipRequest? get() = request

    fun update(owner: Any, request: PipRequest) {
        if (!supported) return
        if (owner === this.owner && request == this.request) return
        this.owner = owner
        this.request = request
        apply(request)
    }

    fun release(owner: Any) {
        if (owner !== this.owner) return
        this.owner = null
        this.request = null
        if (supported) apply(null)
    }

    /** Android 8-11: the user is leaving the app. True when it entered PiP. */
    fun onUserLeaveHint(): Boolean {
        val request = request?.takeIf { it.autoEnter } ?: return false
        enter(request)
        return true
    }

    /** The player's PiP button. True when it entered PiP. */
    fun enterNow(): Boolean {
        val request = request ?: return false
        enter(request)
        return true
    }
}
