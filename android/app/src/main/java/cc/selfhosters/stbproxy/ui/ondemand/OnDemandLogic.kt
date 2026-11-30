package cc.selfhosters.stbproxy.ui.ondemand

import cc.selfhosters.stbproxy.data.model.OnDemandCategory
import cc.selfhosters.stbproxy.data.model.OnDemandDetail
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.data.model.OnDemandPortalStatus
import cc.selfhosters.stbproxy.data.model.OnDemandProgress
import cc.selfhosters.stbproxy.data.network.ApiException
import cc.selfhosters.stbproxy.ui.common.PortalOption
import cc.selfhosters.stbproxy.ui.common.distinctPortals
import kotlin.math.roundToInt

/*
 * Pure logic behind On Demand browse (ticket 13, the Android UX decision, variant C):
 * the list query, paging, row text, the categories pane and the portal status pills.
 */

/** Items asked for per page (`limit`). */
const val PAGE_SIZE = 60

/** The next page is fetched once focus (or the last visible row) is this close to the end. */
const val PREFETCH_ROWS = 16

/** The TV preview pane waits this long for focus to settle before asking for details. */
const val PREVIEW_SETTLE_MS = 300L

/** A search applies from this many characters (the server's minimum). */
const val MIN_SEARCH_LENGTH = 2

/** The categories pane's Continue watching entry. */
const val CONTINUE_ID = "\u0000continue"

/** The categories pane's All entry: no `category=`. */
const val ALL_ID = ""

/** The four sorts, as the server names them and as the chips read. */
enum class OnDemandSort(val param: String, val label: String) {
    ADDED("added", "Recently added"),
    NAME("name", "A–Z"),
    YEAR("year", "Year"),
    RATING("rating", "Rating"),
}

/** What one title list asks `/items` for; [portal] keeps it to one portal's titles. */
data class ListQuery(
    val category: String?,
    val q: String?,
    val sort: OnDemandSort?,
    val portal: String? = null,
) {
    /** The chip shown selected: Recently added while browsing, none for best match. */
    val shownSort: OnDemandSort? get() = sort ?: if (q == null) OnDemandSort.ADDED else null
}

/**
 * The query for a category, the search box's text, the chosen sort (null = default) and
 * the portal filter's portal (null = all).
 */
fun listQuery(category: String?, search: String, sort: OnDemandSort?, portal: String? = null): ListQuery = ListQuery(
    category = category?.takeIf { it != ALL_ID && it != CONTINUE_ID },
    q = search.trim().takeIf { it.length >= MIN_SEARCH_LENGTH },
    sort = sort,
    portal = portal,
)

/** The portals with On Demand, in the server's order: what the portal filter offers. */
fun onDemandPortals(statuses: List<OnDemandPortalStatus>): List<PortalOption> =
    distinctPortals(statuses.map { it.portal to it.name })

/** The titles from [portal]; all of them when it is null (Continue watching has no `?portal=`). */
fun itemsOfPortal(items: List<OnDemandItem>, portal: String?): List<OnDemandItem> =
    if (portal == null) items else items.filter { it.portal == portal }

/** A title's portal name for its tag, falling back to the portal's id. */
fun portalLabel(item: OnDemandItem): String = item.portalName.ifBlank { item.portal }

/** "Best match first · in Drama" while searching, else null. */
fun searchHint(query: ListQuery, categoryName: String): String? =
    query.q?.let { "${query.sort?.label ?: "Best match first"} · in $categoryName" }

fun emptyListText(query: ListQuery, categoryName: String): String =
    query.q?.let { "No titles match “$it” in $categoryName" } ?: "Nothing here yet"

/** A title row's identity: list key and focus-restore key. */
fun itemKey(item: OnDemandItem): String = "${item.portal}/${item.id}"

/** True when the row at [focusIndex] is close enough to the loaded end to fetch the next page. */
fun shouldLoadMore(focusIndex: Int, loaded: Int, total: Int?, loading: Boolean): Boolean =
    !loading && total != null && loaded < total && focusIndex >= loaded - PREFETCH_ROWS

/** The list's last row: "Loading more… (60 of 200)", then "200 titles". */
fun footerText(loaded: Int, total: Int): String = when {
    loaded < total -> "Loading more… ($loaded of $total)"
    total == 1 -> "1 title"
    else -> "$total titles"
}

/** "1995 · ★ 8.3" (the portal shows as its own tag beside it). */
fun factsLine(item: OnDemandItem): String = listOfNotNull(
    item.year?.toString(),
    item.rating?.let { "★ ${ratingText(it)}" },
).joinToString(" · ")

/** 8.3 stays 8.3; 7.0 reads 7. */
fun ratingText(rating: Double): String =
    if (rating % 1.0 == 0.0) rating.toLong().toString() else "%.1f".format(java.util.Locale.ROOT, rating)

/** How far through an unwatched Resume point is, for the thin line; null for none. */
fun progressFraction(progress: OnDemandProgress?): Float? {
    if (progress == null || progress.watched) return null
    val position = progress.positionSec ?: return null
    val duration = progress.durationSec?.takeIf { it > 0 } ?: return null
    return (position.toFloat() / duration).coerceIn(0f, 1f)
}

/** A row's thin line: a Movie's Resume point, or its Series' Up next Episode's. */
fun rowProgress(item: OnDemandItem): Float? =
    progressFraction(item.progress)
        ?: item.upNext?.let { progressFraction(OnDemandProgress(it.positionSec, it.durationSec)) }

/** The preview's facts: "1995 · 170 min · R · ★ 8.3", or "2 Seasons" for a Series. */
fun detailFacts(item: OnDemandItem, detail: OnDemandDetail?): String = listOfNotNull(
    item.year?.toString(),
    detail?.durationMin?.takeIf { it > 0 }?.let { "$it min" },
    detail?.takeIf { it.isSeries && it.seasons.isNotEmpty() }?.seasons?.size
        ?.let { if (it == 1) "1 Season" else "$it Seasons" },
    detail?.ageRating,
    item.rating?.let { "★ ${ratingText(it)}" },
).joinToString(" · ")

/** Director, Cast (the first [CAST_SHOWN], "+n more") and Country, where known. */
fun credits(detail: OnDemandDetail): List<Pair<String, String>> {
    val cast = detail.actors.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
    return listOfNotNull(
        detail.director?.let { "Director" to it },
        cast.takeIf { it.isNotEmpty() }?.let {
            val more = it.size - CAST_SHOWN
            "Cast" to it.take(CAST_SHOWN).joinToString(", ") + if (more > 0) " +$more more" else ""
        },
        detail.country?.let { "Country" to it },
    )
}

private const val CAST_SHOWN = 5

/** Continue watching's second line: "80 min left", or "S2 · E4 · Name · Up next". */
fun continueSubtitle(item: OnDemandItem): String {
    item.upNext?.let { next ->
        return listOfNotNull(
            next.seasonNumber?.let { "S$it" },
            next.episodeNumber?.let { "E$it" },
            next.name?.takeIf { it.isNotBlank() },
            "Up next",
        ).joinToString(" · ")
    }
    val progress = item.progress ?: return ""
    val position = progress.positionSec ?: 0
    val duration = progress.durationSec
    return if (duration != null && duration > 0) {
        "${maxOf(1, ((duration - position) / 60.0).roundToInt())} min left"
    } else {
        "${formatTime(position)} in"
    }
}

/** Seconds as m:ss, or h:mm:ss. */
fun formatTime(seconds: Int): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** The web's wording for the On Demand error codes a viewer can meet (ticket 10). */
val ON_DEMAND_ERROR_TEXT: Map<String, String> = mapOf(
    ApiException.BUSY to "Someone else on this login is already watching — On Demand uses the same " +
        "stream as live TV. Stop the other stream and try again.",
    ApiException.NOT_FOUND to "This title isn't available any more.",
    ApiException.PORTAL_ERROR to "The portal didn't answer. Try again in a moment.",
)

/** What a failed load says: the code's wording, the server's text, the status, or unreachable. */
fun loadErrorText(error: Exception): String = when (error) {
    is ApiException -> error.errorCode?.let(ON_DEMAND_ERROR_TEXT::get)
        ?: error.serverMessage
        ?: "Couldn't load On Demand (HTTP ${error.code})"
    else -> "Couldn't reach the server"
}

/**
 * One entry of the categories pane (or the phone's category list). [source] is the
 * smaller line under the name: which portals the category's titles come from.
 */
data class CategoryEntry(val id: String, val name: String, val count: Int?, val source: String? = null)

/**
 * Continue watching first, then All, then every category with its count and, when more
 * than one portal has On Demand ([portalCount]), the portals it comes from.
 */
fun categoryEntries(
    categories: List<OnDemandCategory>,
    continueCount: Int?,
    allCount: Int?,
    portalCount: Int = 0,
): List<CategoryEntry> =
    listOf(
        CategoryEntry(CONTINUE_ID, "Continue watching", continueCount),
        CategoryEntry(ALL_ID, "All", allCount),
    ) + categories.map { CategoryEntry(it.id, it.name, it.count, categorySource(it, portalCount)) }

/**
 * "Backup" or "Main · Backup": the portals a category's titles come from, or null with
 * a single portal (it would say the same everywhere) or an older server that doesn't say.
 */
fun categorySource(category: OnDemandCategory, portalCount: Int): String? =
    category.portals.takeIf { it.isNotEmpty() && portalCount > 1 }?.joinToString(" · ")

/** The pill for a portal whose index isn't ready ("Main: Partly indexed"), else null. */
fun statusPill(status: OnDemandPortalStatus, nowEpochSec: Long): String? {
    val text = when (status.status) {
        "indexing" -> status.progress
            ?.let { "Still indexing ($it%) — newest first" }
            ?: "Still indexing — newest first"
        "stale" -> "Not refreshed for ${since(status.lastRefresh, nowEpochSec)}"
        "partial" -> "Partly indexed"
        "failed" -> "Couldn't load — showing nothing from it"
        else -> return null
    }
    return "${status.name}: $text"
}

private fun since(lastRefresh: Long?, now: Long): String {
    if (lastRefresh == null) return "a while"
    val hours = (now - lastRefresh) / 3_600
    val days = hours / 24
    return when {
        days >= 2 -> "$days days"
        days == 1L -> "a day"
        hours >= 2 -> "$hours hours"
        else -> "an hour"
    }
}
