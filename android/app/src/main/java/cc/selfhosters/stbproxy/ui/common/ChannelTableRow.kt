package cc.selfhosters.stbproxy.ui.common

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.ui.picker.channelRowLine
import cc.selfhosters.stbproxy.ui.picker.portalLabel
import cc.selfhosters.stbproxy.ui.theme.Tokens
import java.time.Instant

/*
 * Live TV as a table (`.scratch/live-tv-list`, variant B), on phones and TVs: one channel
 * per row, its number and logo, then three lines: its name, its portal, and what's on.
 * Easier to read than poster cards, whose titles had to scroll.
 */

private val NumberWidth = 44.dp
private val ThumbSize = 44.dp
private val ColumnGap = 12.dp
private val Hairline = Color(0x12FFFFFF)
private val TvInset = 14.dp
private val TvShape = RoundedCornerShape(10.dp)

/**
 * The rows' side padding. A phone's rows run edge to edge (the caller bleeds them into the
 * [gutter]) and pad by it; a TV's sit inside the gutter, so the focus ring has room.
 */
@Composable
private fun rowInset(gutter: Dp): Dp = if (isTvDevice()) TvInset else gutter

/** The column heads over a list: No., Channel. [gutter] matches the rows'. */
@Composable
fun ChannelTableHeader(gutter: Dp, modifier: Modifier = Modifier) {
    val style = TextStyle(color = Tokens.Text3, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
    Row(
        modifier
            .fillMaxWidth()
            .hairline()
            .padding(horizontal = rowInset(gutter), vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("NO.", style = style, modifier = Modifier.width(NumberWidth))
        Spacer(Modifier.width(ThumbSize + ColumnGap))
        Text("CHANNEL", style = style, modifier = Modifier.weight(1f))
    }
}

/**
 * One channel as a table row: number and logo, then its name (★ for a favourite), its
 * portal (with the Tuner mark when one applies), and what's on with the time left (or "No
 * guide data") in grey. Nothing scrolls: the name wraps to show in full (event
 * channels name the game); other text that doesn't fit ends in "…". [current]
 * (Multiview's Tile) gets an accent bar. On TV the focused row gets a white ring;
 * [focusRequester] and [onFocused] let a screen seed focus on it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChannelTableRow(
    channel: Channel,
    nowNext: NowNext?,
    onClick: () -> Unit,
    gutter: Dp,
    modifier: Modifier = Modifier,
    now: Instant = Instant.now(),
    current: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    /** A long press (holding OK on a remote): Recent's "remove this one". */
    onLongClick: (() -> Unit)? = null,
) {
    val tv = isTvDevice()
    val programme = nowNext?.now?.takeIf { it.title.isNotBlank() }
    val mark = LocalTunerMarks.current?.markFor(channel, current)
    Box(
        modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .then(if (tv) Modifier.focusLift(TvShape, scale = 1f, ring = 2.dp, onFocus = { if (it) onFocused() }).clip(TvShape) else Modifier)
            .background(if (current) Tokens.Accent.copy(alpha = 0.10f) else Color.Transparent)
            .hairline()
            .then(
                if (onLongClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                else Modifier.clickable(onClick = onClick),
            ),
    ) {
        if (current) Box(Modifier.width(3.dp).fillMaxHeight().background(Tokens.Accent))
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = rowInset(gutter), vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                channel.number.orEmpty(),
                color = Tokens.Text2,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Clip,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.width(NumberWidth),
            )
            LogoThumb(channel, ThumbSize)
            Spacer(Modifier.width(ColumnGap))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        channel.name,
                        color = Tokens.Text1,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 19.sp,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (channel.favourite) {
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = "Favourite",
                            tint = Tokens.Star,
                            modifier = Modifier.padding(start = 5.dp, top = 2.5.dp).size(14.dp),
                        )
                    }
                }
                Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    PortalTag(portalLabel(channel), Modifier.padding(end = 8.dp))
                    if (mark != null) TunerMarkLabel(mark)
                }
                Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (programme?.isNew == true) NewMark(Modifier.padding(end = 5.dp), fontSize = 8.sp)
                    Text(
                        channelRowLine(nowNext, now),
                        color = Tokens.Text3,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** A hairline along the bottom, edge to edge. */
private fun Modifier.hairline(): Modifier = drawBehind {
    val y = size.height - 0.5.dp.toPx()
    drawLine(Hairline, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
}
