package cc.selfhosters.stbproxy.ui.common

/*
 * Pure logic behind the portal filter on Live TV and On Demand: which portals it
 * offers, which one is in force, and the portal tag's text.
 */

/** One portal the filter offers: its id (what `?portal=` and a channel's `portal` carry) and name. */
data class PortalOption(val id: String, val name: String)

/** The filter's first chip: no portal chosen. */
const val ALL_PORTALS_LABEL = "All portals"

/** The filter only shows when there is a choice to make. */
fun showPortalFilter(portals: List<PortalOption>): Boolean = portals.size >= 2

/**
 * The portal a screen keeps to: the [saved] choice while the filter shows and still
 * offers it, else null (all portals): a portal that has gone falls back to All.
 */
fun effectivePortal(saved: String?, portals: List<PortalOption>): String? =
    saved?.takeIf { id -> showPortalFilter(portals) && portals.any { it.id == id } }

/** Distinct portals in first-seen order; a blank name reads as the id. */
fun distinctPortals(pairs: List<Pair<String, String>>): List<PortalOption> {
    val seen = linkedMapOf<String, String>()
    pairs.forEach { (id, name) -> if (id !in seen) seen[id] = name.ifBlank { id } }
    return seen.map { (id, name) -> PortalOption(id, name) }
}
