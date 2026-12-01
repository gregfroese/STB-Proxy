package cc.selfhosters.stbproxy.data

/*
 * The audio and subtitle languages chosen last on this device (the players' Audio /
 * Subtitles menu), as [ViewerPreferences] keeps them.
 */

/** The audio or subtitle language chosen last on this device ([label] when a track had none). */
data class TrackPreference(val language: String?, val label: String? = null) {
    val isEmpty: Boolean get() = language == null && label.isNullOrBlank()
}

/** Subtitles chosen last on this device: none chosen yet (null), Off, or a language. */
sealed interface SubtitlePreference {
    data object Off : SubtitlePreference
    data class On(val preference: TrackPreference) : SubtitlePreference
}

/** A [TrackPreference] as one stored line: `language<TAB>label`. */
fun encodeTrackPreference(preference: TrackPreference?): String? =
    preference?.takeUnless { it.isEmpty }?.let { "${it.language.orEmpty()}\t${it.label.orEmpty()}" }

fun decodeTrackPreference(stored: String?): TrackPreference? {
    if (stored.isNullOrEmpty()) return null
    val language = stored.substringBefore('\t').takeIf { it.isNotEmpty() }
    val label = stored.substringAfter('\t', missingDelimiterValue = "").takeIf { it.isNotEmpty() }
    return TrackPreference(language, label).takeUnless { it.isEmpty }
}

private const val SUBTITLES_OFF = "off"

fun encodeSubtitlePreference(preference: SubtitlePreference?): String? = when (preference) {
    null -> null
    SubtitlePreference.Off -> SUBTITLES_OFF
    is SubtitlePreference.On -> encodeTrackPreference(preference.preference)
}

fun decodeSubtitlePreference(stored: String?): SubtitlePreference? = when (stored) {
    null, "" -> null
    SUBTITLES_OFF -> SubtitlePreference.Off
    else -> decodeTrackPreference(stored)?.let { SubtitlePreference.On(it) }
}
