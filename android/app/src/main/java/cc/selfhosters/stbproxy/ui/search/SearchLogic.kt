package cc.selfhosters.stbproxy.ui.search

import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.GuideHit
import cc.selfhosters.stbproxy.data.model.GuideProgramme
import cc.selfhosters.stbproxy.ui.guide.GuideMode
import cc.selfhosters.stbproxy.ui.guide.channelKey

/*
 * The Search screen's rules, kept free of Android so they can be unit-tested: which
 * channels a query matches, how programme hits split into on now and later, and when
 * the server is asked at all.
 */

/** Typing settles for this long before Search asks the server. */
const val SEARCH_DEBOUNCE_MS = 300L

/** Programmes and On Demand titles are asked for from two characters; channels from one. */
const val MIN_REMOTE_QUERY = 2

/** At most this many channels are listed. */
const val CHANNELS_SHOWN = 30

/** Programme hits asked for. */
const val PROGRAMMES_LIMIT = 60

/** On Demand titles asked for. */
const val TITLES_LIMIT = 30

/** The match modes the field's tune icon offers, Words first (the default). */
val SEARCH_MODES: List<Pair<GuideMode, String>> = listOf(
    GuideMode.WORDS to "Words",
    GuideMode.PREFIX to "Starts with",
    GuideMode.CONTAINS to "Contains",
    GuideMode.EXACT to "Exact",
    GuideMode.REGEX to "Regex",
)

/** True when [query] is long enough to ask the server for programmes and titles. */
fun asksServer(query: String): Boolean = query.trim().length >= MIN_REMOTE_QUERY

/**
 * The lineup's channels [query] matches, best first: the number exactly, a number that
 * starts with it, a name that starts with it, a word in the name that does, then a name
 * that contains it. Ties keep lineup order; at most [limit].
 */
fun searchChannels(lineup: List<Channel>, query: String, limit: Int = CHANNELS_SHOWN): List<Channel> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    fun rank(channel: Channel): Int? {
        val number = channel.number?.trim()?.lowercase().orEmpty()
        val name = channel.name.lowercase()
        return when {
            number.isNotEmpty() && number == q -> 0
            number.isNotEmpty() && number.startsWith(q) -> 1
            name.startsWith(q) -> 2
            name.split(' ', '-', '_', '.', '/').any { it.startsWith(q) } -> 3
            name.contains(q) -> 4
            else -> null
        }
    }
    return lineup.asSequence()
        .distinctBy(::channelKey)
        .mapNotNull { channel -> rank(channel)?.let { channel to it } }
        .sortedBy { it.second }
        .map { it.first }
        .take(limit)
        .toList()
}

/** Programme hits split for the screen: [onNow] (playing now) first, then [later]. */
data class ProgrammeSections(val onNow: List<GuideHit>, val later: List<GuideHit>) {
    val isEmpty: Boolean get() = onNow.isEmpty() && later.isEmpty()
}

/**
 * [hits] as on now (in the server's order) and later (soonest first); those already
 * over are left out.
 */
fun programmeSections(hits: List<GuideHit>, nowSec: Long): ProgrammeSections = ProgrammeSections(
    onNow = hits.filter { it.start <= nowSec && it.stop > nowSec },
    later = hits.filter { it.start > nowSec }.sortedBy { it.start },
)

/** The lineup channel a hit airs on, or null when it isn't in this lineup any more. */
fun hitChannel(hit: GuideHit, lineup: List<Channel>): Channel? =
    lineup.firstOrNull { it.portal == hit.portal && it.channelId == hit.channelId }

/** A programme group (on now, later) shows this many until "Show all". */
const val PROGRAMMES_SHOWN = 5

/** The hits of one group to list: the first [PROGRAMMES_SHOWN] until [all]. */
fun shownHits(hits: List<GuideHit>, all: Boolean): List<GuideHit> = if (all) hits else hits.take(PROGRAMMES_SHOWN)

/** "Show all 23" while a group of [count] is folded and has more than it shows; else null. */
fun moreHits(count: Int, all: Boolean): String? = if (!all && count > PROGRAMMES_SHOWN) "Show all $count" else null

/** A hit as the Guide's programme (for its details). */
fun hitProgramme(hit: GuideHit): GuideProgramme = GuideProgramme(
    start = hit.start,
    stop = hit.stop,
    title = hit.title,
    desc = hit.desc,
    season = hit.season,
    number = hit.number,
    episodeTitle = hit.episodeTitle,
    isNew = hit.isNew,
    showImage = hit.showImage,
    tvmazeId = hit.tvmazeId,
    genres = hit.genres,
)

/** Nothing at all matched (once every section that was asked has answered). */
fun nothingFound(channels: List<Channel>, programmes: ProgrammeSections, titles: Int, settled: Boolean): Boolean =
    settled && channels.isEmpty() && programmes.isEmpty && titles == 0
