package cc.selfhosters.stbproxy.ui.common

/**
 * Where TV focus goes when [removed] leaves [keys] (a row or grid, in order): the item
 * after it, else the one before it; null when it was the only one (or not there), so the
 * screen falls back to something outside the list.
 */
fun <K> focusAfterRemoval(keys: List<K>, removed: K): K? {
    val index = keys.indexOf(removed)
    if (index < 0) return null
    return keys.getOrNull(index + 1) ?: keys.getOrNull(index - 1)
}

/** The short confirmation after a long press took a channel out of Recent. */
fun removedFromRecentText(channelName: String): String = "Removed $channelName from Recent"
