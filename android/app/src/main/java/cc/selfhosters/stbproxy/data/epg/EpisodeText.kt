package cc.selfhosters.stbproxy.data.epg

import cc.selfhosters.stbproxy.data.model.GuideHit
import cc.selfhosters.stbproxy.data.model.GuideProgramme

/**
 * How a Programme's episode reads (data from TVmaze, via the server): "S2 E5" for a
 * numbered episode, null unless both numbers are known.
 */
fun episodeNumberLabel(season: Int?, number: Int?): String? =
    if (season != null && number != null && season > 0 && number > 0) "S$season E$number" else null

/** "S2 E5 · Lucky Shot", either part alone, or null when neither is known. */
fun episodeLine(season: Int?, number: Int?, episodeTitle: String?): String? =
    listOfNotNull(episodeNumberLabel(season, number), episodeTitle?.trim()?.takeIf { it.isNotEmpty() })
        .joinToString(" · ")
        .ifEmpty { null }

/**
 * The episode as plain text for one-line places with no room for the NEW mark:
 * "NEW · S2 E5 · Lucky Shot", "NEW", or null when there's nothing to say.
 */
fun episodeTeaser(isNew: Boolean, line: String?): String? =
    listOfNotNull("NEW".takeIf { isNew }, line).joinToString(" · ").ifEmpty { null }

val Programme.episodeLine: String? get() = episodeLine(season, number, episodeTitle)
val GuideProgramme.episodeLine: String? get() = episodeLine(season, number, episodeTitle)
val GuideHit.episodeLine: String? get() = episodeLine(season, number, episodeTitle)
