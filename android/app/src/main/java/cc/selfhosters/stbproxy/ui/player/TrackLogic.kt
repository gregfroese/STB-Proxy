package cc.selfhosters.stbproxy.ui.player

import cc.selfhosters.stbproxy.data.SubtitlePreference
import cc.selfhosters.stbproxy.data.TrackPreference
import java.util.Locale

/*
 * Pure logic behind the players' Audio / Subtitles / Quality menu: the stream's tracks
 * (read from Media3 by PlayerTracks.kt) become menu entries, and the language chosen
 * last on this device is matched against a new stream's tracks. No Media3 types here,
 * so all of it runs on the JVM.
 */

enum class TrackKind { AUDIO, TEXT, VIDEO }

/** One track of the playing stream, as the menus see it. */
data class TrackInfo(
    val kind: TrackKind,
    /** Its group's index in Media3's `Tracks.groups`. */
    val groupIndex: Int,
    val trackIndex: Int,
    val language: String? = null,
    val label: String? = null,
    /** Audio channels; null when unknown. */
    val channels: Int? = null,
    /** Video height in pixels; null when unknown. */
    val height: Int? = null,
    /** Bits per second; null when unknown. */
    val bitrate: Int? = null,
    val mimeType: String? = null,
    val selected: Boolean = false,
    val supported: Boolean = true,
    val forced: Boolean = false,
) {
    val ref: TrackRef get() = TrackRef(groupIndex, trackIndex)
}

data class TrackRef(val groupIndex: Int, val trackIndex: Int)

/**
 * What the player has chosen: the [tracks], whether an audio / video track was picked
 * by hand ([audioOverridden], [videoOverridden]) or the device prefers an audio language
 * ([audioPreferred]), whether subtitles are switched off, and the height playing now
 * (for "Auto · 720p").
 */
data class TrackState(
    val tracks: List<TrackInfo> = emptyList(),
    val audioOverridden: Boolean = false,
    val audioPreferred: Boolean = false,
    val textDisabled: Boolean = false,
    val videoOverridden: Boolean = false,
    val playingHeight: Int? = null,
    /**
     * Leave out closed-caption tracks (CEA-608/708) until one has shown a caption
     * ([captionsSeen]): Media3 lists one on most live H.264 channels whether or not they
     * carry any (the live player).
     */
    val hideUnprovenCaptions: Boolean = false,
    /** A closed-caption track has produced a cue during this stream. */
    val captionsSeen: Boolean = false,
)

/** A menu entry's effect. */
sealed interface TrackChoice {
    data object DefaultAudio : TrackChoice
    data class Audio(val track: TrackInfo) : TrackChoice
    data object SubtitlesOff : TrackChoice
    data class Subtitles(val track: TrackInfo) : TrackChoice
    data object AutoQuality : TrackChoice
    data class Quality(val track: TrackInfo) : TrackChoice
}

data class MenuEntry(
    val label: String,
    val detail: String? = null,
    val selected: Boolean,
    val choice: TrackChoice,
)

data class TrackMenu(val kind: TrackKind, val title: String, val entries: List<MenuEntry>)

/**
 * The menus worth showing, in order Audio, Subtitles, Quality. Each appears only when
 * it is a real choice: two or more audio tracks, any subtitle track (Off is the other
 * option), two or more video qualities. Tracks the device can't play are left out.
 */
fun trackMenus(state: TrackState, display: Locale = Locale.getDefault()): List<TrackMenu> = listOfNotNull(
    audioMenu(state, display),
    subtitleMenu(state, display),
    qualityMenu(state),
)

private fun audioMenu(state: TrackState, display: Locale): TrackMenu? {
    val tracks = state.tracks.filter { it.kind == TrackKind.AUDIO && it.supported }
    if (tracks.size < 2) return null
    val chosen = state.audioOverridden || state.audioPreferred
    val playing = tracks.firstOrNull { it.selected }
    val entries = mutableListOf(
        MenuEntry(
            label = "Default",
            detail = playing?.takeIf { !chosen }?.let { audioName(it, display) },
            selected = !chosen,
            choice = TrackChoice.DefaultAudio,
        ),
    )
    tracks.mapIndexed { i, track ->
        MenuEntry(
            label = audioName(track, display) ?: "Track ${i + 1}",
            detail = joinDetail(
                shownLabel(track)?.takeIf { languageName(track.language, display) != null && !sameText(it, languageName(track.language, display)) },
                channelsLabel(track.channels),
                codecLabel(track.mimeType),
            ),
            selected = chosen && track.selected,
            choice = TrackChoice.Audio(track),
        )
    }.let { entries += distinctLabels(it) }
    return TrackMenu(TrackKind.AUDIO, "Audio", entries)
}

private fun subtitleMenu(state: TrackState, display: Locale): TrackMenu? {
    val hideCaptions = state.hideUnprovenCaptions && !state.captionsSeen
    val tracks = state.tracks.filter {
        it.kind == TrackKind.TEXT && it.supported && !(hideCaptions && isClosedCaptions(it.mimeType))
    }
    if (tracks.isEmpty()) return null
    val on = !state.textDisabled && tracks.any { it.selected }
    val entries = mutableListOf(MenuEntry("Off", selected = !on, choice = TrackChoice.SubtitlesOff))
    tracks.mapIndexed { i, track ->
        val captions = isClosedCaptions(track.mimeType)
        val name = languageName(track.language, display)
        MenuEntry(
            label = name ?: shownLabel(track) ?: if (captions) "Closed captions" else "Subtitles ${i + 1}",
            detail = joinDetail(
                shownLabel(track)?.takeIf { name != null && !sameText(it, name) },
                if (captions && name != null) "CC" else null,
                if (track.forced) "Forced" else null,
            ),
            selected = on && track.selected,
            choice = TrackChoice.Subtitles(track),
        )
    }.let { entries += distinctLabels(it) }
    return TrackMenu(TrackKind.TEXT, "Subtitles", entries)
}

private fun qualityMenu(state: TrackState): TrackMenu? {
    val tracks = state.tracks
        .filter { it.kind == TrackKind.VIDEO && it.supported && it.height != null }
        .distinctBy { it.height to it.bitrate }
        .sortedWith(compareByDescending<TrackInfo> { it.height }.thenByDescending { it.bitrate ?: 0 })
    if (tracks.size < 2) return null
    val entries = mutableListOf(
        MenuEntry(
            label = "Auto",
            detail = state.playingHeight?.takeIf { !state.videoOverridden }?.let(::heightLabel),
            selected = !state.videoOverridden,
            choice = TrackChoice.AutoQuality,
        ),
    )
    tracks.forEach { track ->
        entries += MenuEntry(
            label = heightLabel(track.height!!),
            detail = track.bitrate?.let(::bitrateLabel),
            selected = state.videoOverridden && track.selected,
            choice = TrackChoice.Quality(track),
        )
    }
    return TrackMenu(TrackKind.VIDEO, "Quality", entries)
}

/**
 * The controls-row button: "Audio", "Subtitles" or "Quality" for one menu, "Audio &
 * quality" for two, "Audio & subtitles" for all three (Quality is in it too); null for none.
 */
fun tracksButtonLabel(menus: List<TrackMenu>): String? = when (menus.size) {
    0 -> null
    1 -> menus[0].title
    2 -> menus.joinToString(" & ") { it.title.lowercase() }.replaceFirstChar { it.uppercase() }
    else -> "Audio & subtitles"
}

/** Android's `KEYCODE_MEDIA_AUDIO_TRACK` and `KEYCODE_CAPTIONS`: the remote's audio and subtitle keys. */
const val KEYCODE_MEDIA_AUDIO_TRACK = 222
const val KEYCODE_CAPTIONS = 175

/** The menu section a remote key opens: audio, or subtitles; null for other keys. */
fun trackKindForKeyCode(keyCode: Int): TrackKind? = when (keyCode) {
    KEYCODE_MEDIA_AUDIO_TRACK -> TrackKind.AUDIO
    KEYCODE_CAPTIONS -> TrackKind.TEXT
    else -> null
}

/**
 * What a remote key says when the stream has nothing to choose for it ([kind] null: the
 * menu as a whole); null when there is a menu to open.
 */
fun noTrackChoiceText(menus: List<TrackMenu>, kind: TrackKind?): String? = when {
    kind == null && menus.isEmpty() -> "Nothing to choose on this stream"
    kind == null || menus.any { it.kind == kind } -> null
    kind == TrackKind.AUDIO -> "This stream has one audio track"
    kind == TrackKind.TEXT -> "This stream has no subtitles"
    else -> "This stream has one quality"
}

/** Labels a packager made up ("stream_5", "Track 2", "audio1"), which tell a viewer nothing. */
private val MACHINE_LABEL = Regex("""(?i)^(stream|track|audio|sub|subs|subtitle|subtitles|text|aud|a|s)[ _-]?\d+$""")

/** A track's label worth showing: trimmed, not blank, not a made-up one. */
fun shownLabel(track: TrackInfo): String? =
    track.label?.trim()?.takeIf { it.isNotEmpty() && !MACHINE_LABEL.matches(it) }

/** An audio track's name: its language, else its label. */
private fun audioName(track: TrackInfo, display: Locale): String? =
    languageName(track.language, display) ?: shownLabel(track)

/** Entries that would read the same get "(2)", "(3)"… so each can be told apart. */
private fun distinctLabels(entries: List<MenuEntry>): List<MenuEntry> {
    val seen = mutableMapOf<String, Int>()
    return entries.map { entry ->
        val key = "${entry.label}|${entry.detail}"
        val n = (seen[key] ?: 0) + 1
        seen[key] = n
        if (n == 1) entry else entry.copy(label = "${entry.label} ($n)")
    }
}

private fun joinDetail(vararg parts: String?): String? =
    parts.filterNotNull().filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { null }

private fun sameText(a: String?, b: String?): Boolean = a != null && b != null && a.trim().equals(b.trim(), ignoreCase = true)

fun channelsLabel(channels: Int?): String? = when (channels) {
    null -> null
    1 -> "Mono"
    2 -> "Stereo"
    6 -> "5.1"
    8 -> "7.1"
    else -> if (channels > 2) "$channels channels" else null
}

/** Named only where it tells the viewer something (surround formats). */
fun codecLabel(mimeType: String?): String? = when (mimeType) {
    "audio/ac3" -> "Dolby Digital"
    "audio/eac3" -> "Dolby Digital Plus"
    "audio/eac3-joc" -> "Dolby Atmos"
    "audio/ac4" -> "Dolby AC-4"
    "audio/vnd.dts", "audio/vnd.dts.hd", "audio/vnd.dts.uhd;profile=p2" -> "DTS"
    else -> null
}

fun isClosedCaptions(mimeType: String?): Boolean =
    mimeType == "application/cea-608" || mimeType == "application/cea-708"

fun heightLabel(height: Int): String = when {
    height >= 2160 -> "4K"
    else -> "${height}p"
}

/** 3_200_000 → "3.2 Mbps", 800_000 → "800 kbps". */
fun bitrateLabel(bitrate: Int): String = when {
    bitrate >= 1_000_000 -> "%.1f Mbps".format(Locale.ROOT, bitrate / 1_000_000.0)
    else -> "${bitrate / 1000} kbps"
}

// ---- languages ----

/** Codes that name no language: undetermined, multiple, none, the private-use range. */
private val NO_LANGUAGE = setOf("und", "mul", "zxx", "mis", "xx")

/** ISO 639-2 bibliographic codes → the terminology codes Java knows. */
private val BIBLIOGRAPHIC = mapOf(
    "alb" to "sqi", "arm" to "hye", "baq" to "eus", "bur" to "mya", "chi" to "zho",
    "cze" to "ces", "dut" to "nld", "fre" to "fra", "geo" to "kat", "ger" to "deu",
    "gre" to "ell", "ice" to "isl", "mac" to "mkd", "mao" to "mri", "may" to "msa",
    "per" to "fas", "rum" to "ron", "slo" to "slk", "tib" to "bod", "wel" to "cym",
)

private val THREE_TO_TWO: Map<String, String> by lazy {
    Locale.getISOLanguages().mapNotNull { two ->
        runCatching { Locale.forLanguageTag(two).isO3Language }.getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?.let { it to two }
    }.toMap()
}

/**
 * A language code reduced to one comparable form, the ISO 639-1 two-letter code where
 * there is one: "eng", "en-US", "EN" and "en" all give "en"; "ger" and "deu" give "de".
 * Null for none, or a code that names no language ("und").
 */
fun normalizeLanguage(code: String?): String? {
    val primary = code?.trim()?.lowercase()?.split('-', '_')?.firstOrNull()?.takeIf { it.isNotEmpty() } ?: return null
    if (primary in NO_LANGUAGE || primary.startsWith("qa")) return null
    val terminology = BIBLIOGRAPHIC[primary] ?: primary
    return if (terminology.length == 3) THREE_TO_TWO[terminology] ?: terminology else terminology
}

/** "English", "Français"… in [display]'s language; null when the code isn't one Java can name. */
fun languageName(code: String?, display: Locale = Locale.getDefault()): String? {
    val normalized = normalizeLanguage(code) ?: return null
    val name = Locale.forLanguageTag(normalized).getDisplayLanguage(display)
    if (name.isBlank() || name.equals(normalized, ignoreCase = true)) return null
    return name.replaceFirstChar { it.titlecase(display) }
}

// ---- the device's preference ----

/** What picking [track] remembers: its language (or label); null when it has neither. */
fun preferenceFor(track: TrackInfo): TrackPreference? =
    TrackPreference(normalizeLanguage(track.language), track.label?.trim()?.takeIf { it.isNotEmpty() })
        .takeUnless { it.isEmpty }

fun TrackInfo.matches(preference: TrackPreference): Boolean {
    val language = preference.language
    return if (language != null) {
        normalizeLanguage(this.language) == language
    } else {
        sameText(label, preference.label)
    }
}

/**
 * The track of [kind] to switch to so the device's [preference] is honoured, or null when
 * nothing should change: no preference, a matching track already plays, or none matches.
 * Among several matches the one with the same label wins (e.g. a commentary track picked
 * last time), then the first; for subtitles a forced track comes last.
 */
fun preferredTrack(tracks: List<TrackInfo>, kind: TrackKind, preference: TrackPreference?): TrackInfo? {
    if (preference == null || preference.isEmpty) return null
    val candidates = tracks.filter { it.kind == kind && it.supported && it.matches(preference) }
    if (candidates.isEmpty() || candidates.any { it.selected }) return null
    return candidates.sortedWith(
        compareBy<TrackInfo> { if (sameText(it.label, preference.label)) 0 else 1 }.thenBy { if (it.forced) 1 else 0 },
    ).first()
}
