package cc.selfhosters.stbproxy.ui.home

import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.resolvedFor
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.ui.picker.sortChannels
import java.time.Instant

/** The most channels one "On now" row shows. */
const val HOME_ROW_LIMIT = 20

/**
 * What is airing on [channel] now, if the guide knows. The snapshot is resolved
 * against [now] first, so once its programme ends the following one takes over
 * instead of the channel dropping off Home.
 */
fun airing(channel: Channel, nowNext: Map<String, NowNext>, now: Instant): NowNext? {
    val entry = nowNext.resolvedFor(channel.epgId, now) ?: return null
    val current = entry.now ?: return null
    val stop = current.stop
    if (current.start > now || (stop != null && stop <= now)) return null
    return entry
}

/**
 * The hero's channel: the favourite whose programme has the most time left; else the
 * first favourite with guide data; else any channel with guide data; else null.
 */
fun featuredChannel(channels: List<Channel>, nowNext: Map<String, NowNext>, now: Instant): Channel? {
    fun left(c: Channel): Long =
        airing(c, nowNext, now)?.now?.stop?.let { it.epochSecond - now.epochSecond } ?: -1
    val favourites = channels.filter { it.favourite && airing(it, nowNext, now) != null }
    favourites.maxByOrNull(::left)?.let { return it }
    return sortChannels(channels).firstOrNull { airing(it, nowNext, now) != null }
}

/** Favourites that have something on now, in channel order. */
fun favouritesOnNow(channels: List<Channel>, nowNext: Map<String, NowNext>, now: Instant): List<Channel> =
    sortChannels(channels.filter { it.favourite }).filter { airing(it, nowNext, now) != null }.take(HOME_ROW_LIMIT)

/** One "On now · Block" row per Block that has channels with guide data. */
fun onNowByBlock(
    blocks: List<String>,
    channels: List<Channel>,
    nowNext: Map<String, NowNext>,
    now: Instant,
): List<Pair<String, List<Channel>>> = blocks.mapNotNull { block ->
    val inBlock = sortChannels(channels.filter { block in it.blocks })
        .filter { airing(it, nowNext, now) != null }
        .take(HOME_ROW_LIMIT)
    if (inBlock.isEmpty()) null else block to inBlock
}

/** Recently added titles split into Movies and Series. */
fun splitByKind(items: List<OnDemandItem>): Pair<List<OnDemandItem>, List<OnDemandItem>> =
    items.partition { !it.isSeries }

/** The Block a Home card plays in: the channel's first Block, else "Other". */
fun homeLaunchBlock(channel: Channel, rowBlock: String? = null): String =
    rowBlock?.takeIf { it in channel.blocks } ?: channel.blocks.firstOrNull() ?: cc.selfhosters.stbproxy.ui.picker.OTHER_BLOCK
