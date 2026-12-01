package cc.selfhosters.stbproxy.ui.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.recentKey
import cc.selfhosters.stbproxy.ui.common.focusRing
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.common.RemovalFocus
import cc.selfhosters.stbproxy.ui.common.rememberRemovalFocus
import cc.selfhosters.stbproxy.ui.picker.portalLabel
import coil.compose.AsyncImage

/** What the player's recent-channels strip shows and does. */
class RecentStripActions(
    /** Watched before the current channel, newest first. */
    val channels: List<Channel>,
    val onPrevious: () -> Unit,
    val onPick: (Channel) -> Unit,
    val onClear: () -> Unit,
    /** A long press on a tile (holding OK on a remote): that one channel leaves Recent. */
    val onRemove: (Channel) -> Unit,
    /** The Previous button, which TV focus reaches with Left from the top buttons. */
    val focus: FocusRequester,
)

/** Roughly the strip's height, for what must stay clear of it. */
internal val RecentStripHeight = 80.dp

private val TileShape = RoundedCornerShape(10.dp)

/**
 * Along the bottom of the player while its controls show: Previous, the last few
 * channels as tiles, and Clear. On TV, Right past Clear goes back to [backTo]. A long
 * press on a tile removes it; TV focus moves to its neighbour, or [backTo] once the
 * strip empties (and hides).
 */
@Composable
internal fun RecentStrip(recent: RecentStripActions, backTo: FocusRequester?) {
    val tv = isTvDevice()
    val removal = rememberRemovalFocus()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0x99000000))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = recent.onPrevious,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            modifier = Modifier
                .focusRequester(recent.focus)
                .focusRing(RoundedCornerShape(50)),
        ) {
            Text("↺ Previous", fontSize = 13.sp, maxLines = 1, softWrap = false)
        }
        RecentTiles(recent, removal, backTo = backTo, tv = tv)
        ClearTile(
            onClick = recent.onClear,
            modifier = if (backTo != null) Modifier.focusProperties { right = backTo } else Modifier,
        )
    }
}

/**
 * The player's guide on TV: the recent channels as a "Recent" row above the channel
 * list (nothing when there are none). OK switches to one, holding OK removes it (focus
 * moves to its neighbour, or to [backTo] in the list once the row empties), and Clear
 * empties it. Up and Down move between this row and the list.
 */
@Composable
internal fun RecentRow(recent: RecentStripActions, backTo: FocusRequester?, modifier: Modifier = Modifier) {
    if (recent.channels.isEmpty()) return
    val tv = isTvDevice()
    val removal = rememberRemovalFocus()
    // The title leads the row (not above it), to keep the guide low on the picture.
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = if (tv) 40.dp else 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Recent",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(end = 8.dp),
        )
        RecentTiles(recent, removal, backTo = backTo, tv = tv)
        ClearTile(onClick = {
            backTo?.let { runCatching { it.requestFocus() } }
            recent.onClear()
        })
    }
}

/** One tile per recent channel: OK picks it, a long press (holding OK) removes it. */
@Composable
private fun RecentTiles(recent: RecentStripActions, removal: RemovalFocus, backTo: FocusRequester?, tv: Boolean) {
    recent.channels.forEach { channel ->
        val id = recentKey(channel)
        key(id) {
            val removable = removal.item(id) {
                if (tv) removal.moveOff(recent.channels.map(::recentKey), id, fallback = backTo)
                recent.onRemove(channel)
            }
            RecentTile(
                channel = channel,
                onClick = { recent.onPick(channel) },
                onLongClick = removable.onLongClick,
                modifier = removable.modifier,
            )
        }
    }
}

@Composable
private fun ClearTile(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(TileShape)
            .background(Color(0x66000000))
            .focusRing(TileShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text("✕ Clear", color = Color(0xFFB8C0CC), fontSize = 12.sp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentTile(
    channel: Channel,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(92.dp)
            .clip(TileShape)
            .background(Color(0x66000000))
            .focusRing(TileShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0x33FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = channel.number?.let { "CH $it" } ?: "",
                color = Color(0xFFB8C0CC),
                fontSize = 10.sp,
                maxLines = 1,
            )
            if (!channel.logo.isNullOrBlank()) {
                AsyncImage(
                    model = channel.logo,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().height(30.dp),
                )
            }
        }
        Text(
            text = channel.name,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            text = portalLabel(channel),
            color = Color(0xFFB8C0CC),
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
