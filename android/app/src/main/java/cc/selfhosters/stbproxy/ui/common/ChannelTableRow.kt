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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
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
 * Live TV on a phone as a table (`.scratch/live-tv-list`, variant B): one channel per row,
 * its number, logo, name and portal, and what's on underneath. Easier to read at phone
 * width than poster cards, whose titles had to scroll. TVs keep the logo cards.
 */

/** Phones (anything that isn't a TV) list Live TV's channels as rows. */
@Composable
fun liveAsList(): Boolean = !isTvDevice()

private val NumberWidth = 44.dp
private val ThumbSize = 36.dp
private val ColumnGap = 10.dp
private val Hairline = Color(0x12FFFFFF)

/** The column heads over a list: No., Channel, Portal. [gutter] matches the rows'. */
@Composable
fun ChannelTableHeader(gutter: Dp, modifier: Modifier = Modifier) {
    val style = TextStyle(color = Tokens.Text3, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
    Row(
        modifier
            .fillMaxWidth()
            .hairline()
            .padding(horizontal = gutter, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("NO.", style = style, modifier = Modifier.width(NumberWidth))
        Spacer(Modifier.width(ThumbSize + ColumnGap))
        Text("CHANNEL", style = style, modifier = Modifier.weight(1f))
        Text("PORTAL", style = style)
    }
}

/**
 * One channel as a table row: number, logo, name (★ for a favourite) and portal, then
 * what's on and the time left (or "No guide data") in grey, with the Tuner mark first when
 * one applies. Nothing scrolls: text that doesn't fit ends in "…". [current] (Multiview's
 * Tile) gets an accent bar; [striped] shades every other row.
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
    striped: Boolean = false,
    /** A long press: Recent's "remove this one". */
    onLongClick: (() -> Unit)? = null,
) {
    val programme = nowNext?.now?.takeIf { it.title.isNotBlank() }
    val mark = LocalTunerMarks.current?.markFor(channel, current)
    Box(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(
                when {
                    current -> Tokens.Accent.copy(alpha = 0.10f)
                    striped -> Color(0x05FFFFFF)
                    else -> Color.Transparent
                },
            )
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
                .padding(horizontal = gutter, vertical = 8.dp),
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        channel.name,
                        color = Tokens.Text1,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (channel.favourite) {
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = "Favourite",
                            tint = Tokens.Star,
                            modifier = Modifier.padding(start = 5.dp).size(14.dp),
                        )
                    }
                  }
                    PortalTag(portalLabel(channel), Modifier.padding(start = 8.dp))
                }
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (mark != null) TunerMarkLabel(mark, Modifier.padding(end = 8.dp))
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
