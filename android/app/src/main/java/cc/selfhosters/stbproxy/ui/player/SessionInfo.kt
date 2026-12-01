package cc.selfhosters.stbproxy.ui.player

/**
 * What the player's media session tells the system (headset and Bluetooth controls,
 * the PiP window, Google Assistant): a title, a line under it and artwork when known.
 */
data class SessionInfo(
    val title: String,
    val subtitle: String? = null,
    /** An absolute http(s) URL, or null. */
    val artworkUrl: String? = null,
)

/**
 * A live channel: the Programme on now as the title with the channel under it, or just
 * the channel's name when the Guide has nothing for it.
 */
fun liveSessionInfo(channelName: String, channelNumber: String?, programmeTitle: String?, logo: String?): SessionInfo {
    val channel = listOfNotNull(channelNumber?.takeIf { it.isNotBlank() }, channelName).joinToString(" · ")
    val programme = programmeTitle?.takeIf { it.isNotBlank() }
    return SessionInfo(
        title = programme ?: channelName,
        subtitle = if (programme != null) channel else channelNumber?.takeIf { it.isNotBlank() }?.let { "CH $it" },
        artworkUrl = logo.asArtworkUrl(),
    )
}

/** An On Demand title: its name, with "S2 E3 · Name" under it for an Episode. */
fun onDemandSessionInfo(title: String, subtitle: String?, posterUrl: String?): SessionInfo =
    SessionInfo(title = title, subtitle = subtitle?.takeIf { it.isNotBlank() }, artworkUrl = posterUrl.asArtworkUrl())

private fun String?.asArtworkUrl(): String? =
    this?.trim()?.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
