package cc.selfhosters.stbproxy.ui.common

import kotlinx.coroutines.flow.MutableStateFlow

/*
 * What Home, Live TV and On Demand share as browse screens: the notice for portals that
 * didn't answer, TV Back's "top first" rule, and the hand-off a Home "See all" makes to
 * the screen it opens.
 */

/**
 * "Backup isn't answering — its channels are hidden" for the lineup's failed portals
 * (their names), "A and B aren't answering — their channels are hidden" for more; null
 * when every portal answered.
 */
fun failedPortalsNotice(names: List<String>): String? {
    val shown = names.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    return when (shown.size) {
        0 -> null
        1 -> "${shown[0]} isn't answering — its channels are hidden"
        else -> "${shown.dropLast(1).joinToString(", ")} and ${shown.last()} aren't answering — their channels are hidden"
    }
}

/**
 * TV Back on a screen that opens on a hero: true when it should first go back up to the
 * hero (scrolled down, or focus elsewhere), false when it is already there and Back
 * should leave. Without a hero there is no top to return to.
 */
fun backReturnsToTop(hasHero: Boolean, atTop: Boolean, heroFocused: Boolean): Boolean =
    hasHero && !(atTop && heroFocused)

/** What a Home "See all" asks Live TV to open. */
sealed interface LiveRequest {
    /** The Favourites filter's grid. */
    data object Favourites : LiveRequest

    /** One Block's grid. */
    data class Block(val name: String) : LiveRequest
}

/** What a Home "See all" asks On Demand to open. */
sealed interface OnDemandRequest {
    /** Every title, in the Filter's sort (newest first unless changed). */
    data object RecentlyAdded : OnDemandRequest

    /** The Movies tab. */
    data object Movies : OnDemandRequest

    /** The Series tab. */
    data object Series : OnDemandRequest

    /** One category's titles (a title page's category chip, on TV). */
    data class Category(val id: String) : OnDemandRequest
}

/**
 * The hand-off between Home's "See all" and the screen it switches to: Home leaves the
 * request here, then navigates; the screen applies it (to its kept state, too) and
 * clears it.
 */
object BrowseRequests {
    val live = MutableStateFlow<LiveRequest?>(null)
    val onDemand = MutableStateFlow<OnDemandRequest?>(null)
}
