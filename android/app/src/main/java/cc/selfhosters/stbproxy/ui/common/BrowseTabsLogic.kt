package cc.selfhosters.stbproxy.ui.common

/*
 * Pure logic behind the browse screens' tab row and Filter (Live TV, On Demand, Guide;
 * `.scratch/ui-filters-prototype`, variant A): which tabs show, which go behind "More",
 * and whether the Filter's dot shows.
 */

/** One tab: its [key] (what the screen selects by), its [label], and a [count] for the More list. */
data class BrowseTab(val key: String, val label: String, val count: Int? = null)

/** At most this many group tabs (Blocks, Genres, categories) show; the rest go behind More. */
const val MAX_GROUP_TABS = 8

/** The key of the More tab, which opens the rest of the groups as a list. */
const val MORE_TAB = "\u0000more"

/**
 * The tab row: the [fixed] tabs (All, Favourites, …), then the first [max] [groups], and,
 * when more are left, a last "More" tab holding them. A selected group that sits behind
 * More names it ("Kids ⌄"), so the row always says what is showing. One group left over
 * isn't worth a More: it shows as a tab of its own.
 */
data class TabStrip(
    val tabs: List<BrowseTab>,
    /** The groups behind More, in order (empty: no More tab). */
    val more: List<BrowseTab>,
    /** The More tab's label: "More", or the selected group behind it. */
    val moreLabel: String,
    /** A group behind More is the one selected. */
    val moreSelected: Boolean,
)

fun tabStrip(
    fixed: List<BrowseTab>,
    groups: List<BrowseTab>,
    selected: String?,
    max: Int = MAX_GROUP_TABS,
): TabStrip {
    if (groups.size <= max + 1) return TabStrip(fixed + groups, emptyList(), MORE_LABEL, false)
    val shown = groups.take(max)
    val rest = groups.drop(max)
    val picked = rest.firstOrNull { it.key == selected }
    return TabStrip(fixed + shown, rest, picked?.label ?: MORE_LABEL, picked != null)
}

const val MORE_LABEL = "More"

/** The Live TV Filter's choices, each at its default when the screen is as it first opens. */
data class LiveFilters(
    val groupByGenres: Boolean,
    val blockFavouritesOnly: Boolean,
    val portal: String?,
)

/**
 * True when a Filter choice is off its default, so the Filter control gets its dot.
 * [groupByOffered] is false when there are no Blocks to group by (Genres is then the only
 * grouping, not a choice).
 */
fun liveFiltersChanged(filters: LiveFilters, groupByOffered: Boolean): Boolean =
    (groupByOffered && filters.groupByGenres) || filters.blockFavouritesOnly || filters.portal != null

/** On Demand's Filter: a sort other than Recently added (null), or one portal. */
fun onDemandFiltersChanged(sortIsDefault: Boolean, portal: String?): Boolean = !sortIsDefault || portal != null

/** The Guide's Filter: grouping by Genres (when Blocks are offered), one portal, or hiding channels without a guide. */
fun guideFiltersChanged(groupByGenres: Boolean, groupByOffered: Boolean, portal: String?, hideNoGuide: Boolean): Boolean =
    (groupByOffered && groupByGenres) || portal != null || hideNoGuide

/** "1 channel", "45 channels" (and the same for titles). */
fun countLabel(count: Int, one: String, many: String): String = if (count == 1) "1 $one" else "$count $many"
