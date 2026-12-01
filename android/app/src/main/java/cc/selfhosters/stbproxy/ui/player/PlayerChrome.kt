package cc.selfhosters.stbproxy.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.selfhosters.stbproxy.data.epg.episodeLine
import cc.selfhosters.stbproxy.data.epg.resolvedFor
import cc.selfhosters.stbproxy.ui.common.ChannelLogoTile
import cc.selfhosters.stbproxy.ui.common.EpisodeLine
import cc.selfhosters.stbproxy.ui.common.LiveBadge
import cc.selfhosters.stbproxy.ui.common.ShowTile
import cc.selfhosters.stbproxy.ui.common.Pill
import cc.selfhosters.stbproxy.ui.common.PortalTag
import cc.selfhosters.stbproxy.ui.picker.portalLabel
import cc.selfhosters.stbproxy.ui.common.ProgressBar
import cc.selfhosters.stbproxy.ui.common.clock
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.common.minutesLeft
import cc.selfhosters.stbproxy.ui.common.nowFraction
import cc.selfhosters.stbproxy.ui.theme.Tokens

/**
 * The player's top bar while its controls show: a gradient over the picture with the
 * channel's logo, LIVE (or BUFFERING / CONNECTING), its portal, the channel and scope, what's on
 * and how far through it is. [endInset] keeps it clear of the buttons on the right.
 */
@Composable
internal fun PlayerInfoBar(
    state: PlayerUiState,
    playing: Boolean,
    buffering: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
    endInset: Dp = 0.dp,
) {
    val channel = state.channel ?: return
    val nowNext = state.nowNext.resolvedFor(channel.epgId, state.now)
    val programme = nowNext?.now
    val tv = isTvDevice()
    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.85f), Color.Black.copy(alpha = 0.45f), Color.Transparent)))
            .padding(start = if (tv) 40.dp else 16.dp, end = endInset, top = if (compact) 56.dp else if (tv) 28.dp else 16.dp, bottom = 40.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChannelLogoTile(channel, if (compact) 40.dp else 56.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.widthIn(max = 720.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        buffering -> Pill("BUFFERING")
                        playing -> LiveBadge()
                        else -> Pill("CONNECTING")
                    }
                    PortalTag(portalLabel(channel), onArt = true)
                    Text(
                        listOfNotNull(channel.number?.let { "CH $it" }, channel.name, state.scopeLabel.takeIf { it.isNotBlank() })
                            .joinToString("  ·  "),
                        color = Tokens.Text2,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    programme?.title ?: channel.name,
                    color = Tokens.Text1,
                    fontSize = if (compact) 18.sp else if (tv) 28.sp else 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (programme != null && !compact) {
                    EpisodeLine(programme.isNew, programme.episodeLine, Tokens.Text2, 13.sp, Modifier.padding(top = 2.dp))
                }
            }
        }
        val fraction = nowFraction(nowNext, state.now)
        if (programme != null && fraction != null && !compact) {
            Row(
                Modifier
                    .padding(top = 12.dp)
                    .widthIn(max = 640.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(clock(programme.start), color = Tokens.Text2, fontSize = 12.sp)
                ProgressBar(fraction, Modifier.weight(1f).padding(horizontal = 10.dp), color = Tokens.Live)
                programme.stop?.let { Text(clock(it), color = Tokens.Text2, fontSize = 12.sp) }
                minutesLeft(nowNext, state.now)?.let {
                    Text("  ·  $it", color = Tokens.Text3, fontSize = 12.sp)
                }
            }
            nowNext.next?.let { next ->
                Text(
                    "Next ${clock(next.start)} · ${next.title}",
                    color = Tokens.Text3,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/**
 * The "Channels" strip along the bottom of the player: the zap list as show tiles,
 * opening scrolled to (and on TV focused on) the channel playing, under a row of the
 * [recent] channels when there are any. Choosing a card switches channel; Back (or the
 * Channels button) closes it.
 */
@Composable
internal fun ChannelStrip(
    state: PlayerUiState,
    onSelectChannel: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** The recent channels, shown as a row above the list when there are any. */
    recent: RecentStripActions? = null,
) {
    val tv = isTvDevice()
    val currentFocus = remember { FocusRequester() }
    val showRecent = recent != null && recent.channels.isNotEmpty()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (state.currentIndex - 1).coerceAtLeast(0))
    LaunchedEffect(Unit) { runCatching { currentFocus.requestFocus() } }
    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f), Color.Black.copy(alpha = 0.94f))))
            .padding(top = if (showRecent) 32.dp else 48.dp, bottom = if (tv) 24.dp else 12.dp),
    ) {
        if (recent != null && showRecent) RecentRow(recent, backTo = currentFocus, modifier = Modifier.padding(bottom = 4.dp))
        Row(Modifier.padding(horizontal = if (tv) 40.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Channels", color = Tokens.Text1, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (state.scopeLabel.isNotBlank()) {
                Text("  ·  ${state.scopeLabel}", color = Tokens.Text3, fontSize = 14.sp, maxLines = 1)
            }
        }
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = if (tv) 40.dp else 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(state.zapList, key = { _, c -> "${c.portal}/${c.channelId}" }) { i, channel ->
                ShowTile(
                    channel = channel,
                    nowNext = state.nowNext.resolvedFor(channel.epgId, state.now),
                    onClick = { onSelectChannel(i) },
                    width = if (tv) 200.dp else 170.dp,
                    current = i == state.currentIndex,
                    focusRequester = if (i == state.currentIndex) currentFocus else null,
                    now = state.now,
                )
            }
        }
    }
}
