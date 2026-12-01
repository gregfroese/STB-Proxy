package cc.selfhosters.stbproxy.ui.player

import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.data.ZapScope
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.Programme
import cc.selfhosters.stbproxy.data.epg.nextGuideBoundary
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.ui.picker.channelsInGroup
import java.time.Duration
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The stream failures the player surfaces over the video (spec 2.6). The normal,
 * playing case is represented by `null`; this sealed type is only the error taxonomy.
 */
sealed interface PlaybackError {
    /**
     * HTTP 503: no room for another channel. [message] is the server's reason when it gives
     * one ("Backup is at its limit of 3 streams", "All 4 tuners are in use"); older servers don't.
     */
    data class AllTunersBusy(val message: String? = null) : PlaybackError

    /** STB-Proxy couldn't be reached at all: network, DNS or timeout. */
    data object Unreachable : PlaybackError

    /** HTTP 404/410: STB-Proxy doesn't know this channel (any more). */
    data object ChannelGone : PlaybackError

    /** HTTP 401/403: STB-Proxy (or the portal behind it) refused this channel. */
    data class Refused(val code: Int) : PlaybackError

    /** Any other HTTP error (mostly 5xx): STB-Proxy or the portal failed to start it. */
    data class ServerFailed(val code: Int) : PlaybackError

    /** The stream arrived but this device can't read or decode it (its audio or video format). */
    data object CantPlay : PlaybackError

    /** A 3xx that reached the data source (cross-protocol / not auto-followed). */
    data class RedirectingToPortal(val target: String?) : PlaybackError

    /** The picture kept stopping (Multiview restarted it several times); see StallDetector. */
    data object KeepsFreezing : PlaybackError
}

/**
 * Response info distilled from a Media3 source exception. Keeping this plain
 * (no Media3/Android types) lets the classification be JVM unit-tested.
 */
data class SourceErrorInfo(
    val isHttpResponse: Boolean = false,
    val responseCode: Int? = null,
    val location: String? = null,
    /** The response body, when Media3 kept one (a 503's `{error, reason, message}`). */
    val body: String? = null,
    /** Media3's `PlaybackException.errorCode`, when there was one. */
    val errorCode: Int? = null,
)

/** The `message` of a refusal's JSON body, or null when there is none or it isn't JSON. */
fun busyMessageOf(body: String?): String? {
    if (body.isNullOrBlank()) return null
    return try {
        Json.parseToJsonElement(body).jsonObject["message"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        null
    }
}

/**
 * Media3 `PlaybackException` error-code ranges (stable public constants): 3xxx the
 * stream couldn't be parsed (`ERROR_CODE_PARSING_*`), 4xxx no decoder could handle it
 * (`ERROR_CODE_DECODER_*` / `DECODING_*`, e.g. AC-3 audio without a decoder), 5xxx
 * the audio output failed (`ERROR_CODE_AUDIO_TRACK_*`).
 */
private val CANT_PLAY_CODES = 3000..5999

/**
 * Maps a surfaced playback failure to what the player says. An HTTP answer is
 * classified by its status (503 busy, 3xx redirect, 404/410 gone, 401/403 refused,
 * any other error a server failure); a stream that arrived but couldn't be parsed or
 * decoded is [PlaybackError.CantPlay]; everything else (no answer at all) is
 * [PlaybackError.Unreachable].
 */
fun classifySourceError(info: SourceErrorInfo): PlaybackError {
    val code = info.responseCode
    if (info.isHttpResponse && code != null) {
        return when (code) {
            503 -> PlaybackError.AllTunersBusy(busyMessageOf(info.body))
            301, 302, 303, 307, 308 -> PlaybackError.RedirectingToPortal(info.location)
            404, 410 -> PlaybackError.ChannelGone
            401, 403 -> PlaybackError.Refused(code)
            in 400..599 -> PlaybackError.ServerFailed(code)
            else -> PlaybackError.Unreachable
        }
    }
    if (info.errorCode != null && info.errorCode in CANT_PLAY_CODES) return PlaybackError.CantPlay
    return PlaybackError.Unreachable
}

/** How long "Wait for a free tuner" keeps trying before it gives up. */
const val TUNER_WAIT_LIMIT_SECONDS = 180L

/** True once a wait for a tuner that began at [startedAt] has run its [TUNER_WAIT_LIMIT_SECONDS]. */
fun tunerWaitExpired(startedAt: Instant, now: Instant): Boolean =
    !now.isBefore(startedAt.plusSeconds(TUNER_WAIT_LIMIT_SECONDS))

/** The waiting screen's line. */
fun tunerWaitText(): String =
    "Every tuner is in use. Trying again every ${PlayerViewModel.WAIT_FOR_TUNER_MS / 1000} seconds, " +
        "for up to ${TUNER_WAIT_LIMIT_SECONDS / 60} minutes."

/**
 * Whether the player shows a message with buttons over the video (a failed channel
 * list, the wait for a tuner, a stream error): on TV its first button then takes the
 * D-pad's focus and Up/Down stop changing channel.
 */
fun playerMessageShown(state: PlayerUiState): Boolean = playerMessageKey(state) != null

/**
 * Which message (with its own buttons) the player shows, or null for none. When it
 * changes (an error turns into the wait for a tuner, say) the old buttons are gone,
 * so on TV the new message's first button takes focus again.
 */
fun playerMessageKey(state: PlayerUiState): String? = when {
    state.loading && state.streamUrl == null -> null
    lineupBlocksPicture(state) -> "lineup"
    state.waitingForTuner -> "waiting"
    state.playbackError != null -> "error:" + state.playbackError::class.simpleName
    else -> null
}

/** A failure's heading and explanation, shared by the player and Multiview's tiles. */
data class ErrorText(val title: String, val body: String)

/** What the player and a Multiview tile say for [error]. */
fun playbackErrorText(error: PlaybackError): ErrorText = when (error) {
    is PlaybackError.AllTunersBusy -> ErrorText(
        "No room for this channel",
        error.message?.let { "$it." } ?: "STB-Proxy has no free tuner right now. Every tuner is in use by another viewer.",
    )
    PlaybackError.Unreachable -> ErrorText(
        "Can't reach STB-Proxy",
        "No answer from STB-Proxy. Check this device's network connection, or the address in Settings.",
    )
    PlaybackError.ChannelGone -> ErrorText(
        "Channel not found",
        "STB-Proxy doesn't have this channel any more. It may have been removed or its portal switched off.",
    )
    is PlaybackError.Refused -> ErrorText(
        "Channel refused",
        "STB-Proxy refused this channel (HTTP ${error.code}). Your account may no longer include it, or your sign-in changed.",
    )
    is PlaybackError.ServerFailed -> ErrorText(
        "Channel didn't start",
        "STB-Proxy couldn't start this channel (HTTP ${error.code}). The portal may be having trouble; try again in a moment.",
    )
    PlaybackError.CantPlay -> ErrorText(
        "Can't play this channel",
        "The stream arrived, but this device can't play its audio or video format.",
    )
    is PlaybackError.RedirectingToPortal -> ErrorText(
        "Redirecting to portal",
        "This proxy answered a redirect the player can't follow. The target is shown for diagnostics.",
    )
    PlaybackError.KeepsFreezing -> ErrorText(
        "Keeps freezing",
        "This channel's picture kept stopping.",
    )
}

/** What the EPG ticker should do on a wake-up (spec 2.6). */
enum class EpgRefreshAction { NONE, RECOMPUTE, REFETCH }

/** True once [now] has entered a different wall-clock minute than [lastComputedAt]. */
fun minuteBoundaryPassed(now: Instant, lastComputedAt: Instant): Boolean =
    now.epochSecond / 60 != lastComputedAt.epochSecond / 60

/** True once the currently-airing programme's `stop` has been reached. */
fun programmeBoundaryPassed(now: Instant, currentStop: Instant?): Boolean =
    currentStop != null && !now.isBefore(currentStop)

/**
 * The refresh decision (spec 2.6): re-fetch `/xmltv` on app foreground and when
 * the current programme ends; otherwise just recompute against the fresh clock
 * every minute.
 */
fun epgRefreshAction(
    now: Instant,
    lastComputedAt: Instant,
    currentStop: Instant?,
    foregrounded: Boolean = false,
): EpgRefreshAction = when {
    foregrounded || programmeBoundaryPassed(now, currentStop) -> EpgRefreshAction.REFETCH
    minuteBoundaryPassed(now, lastComputedAt) -> EpgRefreshAction.RECOMPUTE
    else -> EpgRefreshAction.NONE
}

/**
 * When the player should refetch the guide for the channel it shows: the first
 * boundary of the **stored** snapshot (its programme's end, or the next one's start)
 * after [fetchedAt], when the snapshot was fetched. Using the stored programme, not
 * the time-resolved one, matters: once the stored one ends the resolved view has
 * already promoted "next", whose end is a whole programme later. Measuring from
 * [fetchedAt] keeps a stale answer from the server (a programme that had already
 * ended) from refetching on every tick.
 */
fun guideRefetchAt(stored: NowNext?, fetchedAt: Instant): Instant? =
    stored?.let { nextGuideBoundary(mapOf("" to it), fetchedAt) }

/** Fraction of [programme] elapsed at [now], clamped to 0..1; 0 when unbounded. */
fun programmeProgress(programme: Programme?, now: Instant): Float {
    val stop = programme?.stop ?: return 0f
    val total = Duration.between(programme.start, stop).toMillis()
    if (total <= 0) return 0f
    val elapsed = Duration.between(programme.start, now).toMillis()
    return (elapsed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

/**
 * The channel up/down list for a player launched from [launchGroup] (spec 2.6):
 * the channels of that group — a Block (so a channel in several Blocks walks the
 * one it was launched from) or a Genre, per [mode].
 */
fun zapList(
    channels: List<Channel>,
    launchGroup: String,
    mode: GroupMode = GroupMode.BLOCKS,
): List<Channel> = channelsInGroup(mode, channels, launchGroup)

/**
 * The ordered up/down list for a player launched under [scope] (ticket 07): a
 * [ZapScope.Group] re-derives from the lineup as today (keeping to its portal, when
 * the portal filter launched it, plus [launched] should it be from another); a [ZapScope.Channels]
 * list maps its keys to the lineup, preserving order, and keeps [launched] even
 * when the set no longer holds it.
 */
fun scopeZapList(
    channels: List<Channel>,
    scope: ZapScope,
    mode: GroupMode,
    launched: Channel?,
): List<Channel> = when (scope) {
    is ZapScope.Group -> if (scope.portal == null) {
        channelsInGroup(mode, channels, scope.block)
    } else {
        // Only the filtered portal's channels, but never without the one launched.
        channelsInGroup(mode, channels, scope.block)
            .filter { it.portal == scope.portal || (launched != null && it.portal == launched.portal && it.channelId == launched.channelId) }
    }
    is ZapScope.Channels -> {
        val byKey = channels.associateBy { "${it.portal}:${it.channelId}" }
        val seen = mutableSetOf<String>()
        val out = mutableListOf<Channel>()
        for (key in scope.keys) {
            val channel = byKey[key] ?: continue
            if (seen.add(key)) out.add(channel)
        }
        if (launched != null) {
            val key = "${launched.portal}:${launched.channelId}"
            if (key !in seen) out.add(0, launched)
        }
        out
    }
}

/** The label a scope shows in the sidebar heading and the live badge (ticket 07). */
fun scopeLabel(scope: ZapScope): String = when (scope) {
    is ZapScope.Group -> scope.label.ifEmpty { scope.block }
    is ZapScope.Channels -> scope.label
}

/** Steps [current] by [delta] through every [channels] entry, wrapping (Multiview, ticket 10). */
fun zapWithin(channels: List<Channel>, current: Channel, delta: Int): Channel? {
    if (channels.isEmpty()) return null
    val index = channels.indexOfFirst { it.portal == current.portal && it.channelId == current.channelId }
    return channels.getOrNull(zapIndex(channels.size, if (index < 0) 0 else index, delta))
}

/** Steps [current] by [delta] within a list of [size], wrapping; -1 when empty. */
fun zapIndex(size: Int, current: Int, delta: Int): Int {
    if (size <= 0) return -1
    return ((current + delta) % size + size) % size
}

/**
 * The channel [delta] steps away from [current] in [launchBlock]'s list,
 * wrapping at both ends; null when the list is empty. If [current] isn't in the
 * list the step starts from the first entry.
 */
fun zapTarget(
    channels: List<Channel>,
    launchGroup: String,
    current: Channel,
    delta: Int,
    mode: GroupMode = GroupMode.BLOCKS,
): Channel? {
    val list = zapList(channels, launchGroup, mode)
    if (list.isEmpty()) return null
    val index = list.indexOfFirst {
        it.portal == current.portal && it.channelId == current.channelId
    }
    return list.getOrNull(zapIndex(list.size, if (index < 0) 0 else index, delta))
}

/**
 * Whether the player should start in full-screen (immersive) mode. TV is always
 * full-screen already, so only phones matter, and there a phone in landscape
 * fills the screen while portrait keeps the video above the now/next sheet.
 */
fun shouldAutoFullscreen(isTv: Boolean, isLandscape: Boolean): Boolean = !isTv && isLandscape

/** How long a zapped-to channel must play before it counts as watched. */
const val RECENT_MIN_WATCH_SECONDS = 5L

/** True when a channel tuned at [tunedAt] was only passed through on the way elsewhere. */
fun passedThrough(tunedAt: Instant, now: Instant): Boolean =
    now.isBefore(tunedAt.plusSeconds(RECENT_MIN_WATCH_SECONDS))

/**
 * Whether the lineup's spinner or error covers the picture. The stream starts before the
 * lineup arrives (the route already names the channel), so only while there's no stream:
 * a lineup that fails to load while the channel plays doesn't stop it.
 */
fun lineupBlocksPicture(state: PlayerUiState): Boolean =
    state.streamUrl == null && (state.loading || state.lineupError != null)

/** Automatic restarts of the single player allowed within [PLAYER_AUTO_RESTART_WINDOW_MS]. */
const val PLAYER_MAX_AUTO_RESTARTS = 2
const val PLAYER_AUTO_RESTART_WINDOW_MS = 120_000L

/**
 * Whether a failure of a channel that was playing is worth a quiet restart before the
 * error shows: the stream dropped (no answer, a server hiccup) or the decoder tripped.
 * Never before it played (a channel that won't start says so at once), and never for a
 * refusal, a busy tuner, a channel that's gone or a redirect: trying again can't help.
 */
fun quietRestartWanted(error: PlaybackError, played: Boolean): Boolean = played && when (error) {
    PlaybackError.Unreachable, PlaybackError.CantPlay, is PlaybackError.ServerFailed -> true
    else -> false
}

/**
 * Whether another automatic restart fits: fewer than [max] in the last [windowMs]
 * ([restarts] are their times, ms), so a channel that keeps failing doesn't reconnect forever.
 */
fun restartAllowed(
    restarts: List<Long>,
    now: Long,
    max: Int = PLAYER_MAX_AUTO_RESTARTS,
    windowMs: Long = PLAYER_AUTO_RESTART_WINDOW_MS,
): Boolean = restarts.count { now - it < windowMs } < max

/** The longest channel number the remote can type. */
const val CHANNEL_NUMBER_MAX_DIGITS = 5

/** How long the typed number waits for another digit before tuning. */
const val CHANNEL_NUMBER_COMMIT_MS = 1_500L

/** How long "No channel 12" stays up. */
const val CHANNEL_NUMBER_MISS_MS = 2_000L

/** The number typed so far with [digit] added ("12" + '3' = "123"), keeping the last few digits. */
fun appendChannelDigit(entry: String?, digit: Char): String =
    ((entry ?: "") + digit).takeLast(CHANNEL_NUMBER_MAX_DIGITS)

/** The digit a remote or keyboard key types ([keyCode] is Android's), or null for any other key. */
fun digitForKeyCode(keyCode: Int): Char? = when (keyCode) {
    in KEYCODE_0..KEYCODE_9 -> '0' + (keyCode - KEYCODE_0)
    in KEYCODE_NUMPAD_0..KEYCODE_NUMPAD_9 -> '0' + (keyCode - KEYCODE_NUMPAD_0)
    else -> null
}

// android.view.KeyEvent's values, here so the logic stays JVM-testable.
private const val KEYCODE_0 = 7
private const val KEYCODE_9 = 16
private const val KEYCODE_NUMPAD_0 = 144
private const val KEYCODE_NUMPAD_9 = 153

/**
 * The channel a typed [number] means: one in the zap list first (the channels being
 * walked), else anywhere in the lineup. Leading zeros don't matter ("007" is 7).
 */
fun channelForNumber(zapList: List<Channel>, all: List<Channel>, number: String): Channel? {
    val wanted = normalisedNumber(number) ?: return null
    val matches = { channel: Channel -> channel.number?.let(::normalisedNumber) == wanted }
    return zapList.firstOrNull(matches) ?: all.firstOrNull(matches)
}

private fun normalisedNumber(text: String): String? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    return trimmed.trimStart('0').ifEmpty { "0" }
}
