package cc.selfhosters.stbproxy.data.model

import kotlinx.serialization.Serializable

/**
 * `GET /api/tuners`: how many Tuners are free right now, per switched-on portal too, and
 * which channels this viewer (its Account, on any device or Tile) is playing. Nothing
 * about anyone else's streams beyond the count in [used].
 */
@Serializable
data class TunerStatus(
    val total: Int = 0,
    /** Live shared streams open now, any viewer's: a count only. */
    val used: Int = 0,
    val free: Int = 0,
    /** Each switched-on portal: Tuners free there for a channel not already playing. */
    val portals: List<PortalTuners> = emptyList(),
    /** Channels this viewer is playing now: joining one needs no Tuner. Empty when anonymous. */
    val mine: List<TunerChannel> = emptyList(),
)

@Serializable
data class PortalTuners(
    val portal: String,
    val name: String = "",
    val free: Int = 0,
)

@Serializable
data class TunerChannel(
    val portal: String,
    val channelId: String,
)
