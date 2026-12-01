package cc.selfhosters.stbproxy.ui.guide

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import cc.selfhosters.stbproxy.data.epg.ClockFormat
import cc.selfhosters.stbproxy.data.epg.episodeLine
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.GuideProgramme
import cc.selfhosters.stbproxy.ui.common.ChannelLogoTile
import cc.selfhosters.stbproxy.ui.common.EpisodeLine
import cc.selfhosters.stbproxy.ui.common.LiveBadge
import cc.selfhosters.stbproxy.ui.common.NewMark
import cc.selfhosters.stbproxy.ui.common.TvmazeCredit
import cc.selfhosters.stbproxy.ui.common.PillButton
import cc.selfhosters.stbproxy.ui.common.PortalTag
import cc.selfhosters.stbproxy.ui.common.ProgressBar
import cc.selfhosters.stbproxy.ui.common.ScrollingText
import java.time.ZoneId
import cc.selfhosters.stbproxy.ui.picker.portalLabel
import cc.selfhosters.stbproxy.ui.common.designSizes
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.theme.Tokens
import java.time.Instant

private fun label(epochSec: Long): String = ClockFormat.format(Instant.ofEpochSecond(epochSec))

/**
 * The timeline Guide: a sticky row of half-hour times, a sticky channel column, one row
 * of programme cells per channel and a red line at now (like Plex / YouTube TV). All rows
 * share one horizontal scroll. Choosing a programme opens its details with Watch now.
 */
@Composable
fun GuideGrid(
    channels: List<Channel>,
    window: GridWindow?,
    grid: Map<String, List<GuideProgramme>>,
    loading: Boolean,
    error: String?,
    nowSec: Long,
    onPlay: (Channel) -> Unit,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = true,
    /** Called once focus has landed in the grid through [autoFocus]. */
    onAutoFocused: () -> Unit = {},
) {
    val isTv = isTvDevice()
    val sizes = designSizes()
    val ppm: Dp = if (isTv) 4.4.dp else 3.2.dp
    val channelWidth: Dp = if (isTv) 190.dp else 64.dp
    val rowHeight: Dp = if (isTv) 60.dp else 64.dp
    val hScroll = rememberScrollState()
    var selected by remember { mutableStateOf<Pair<Channel, GuideProgramme>?>(null) }

    if (window == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator() else Text(error ?: "", color = Tokens.Text3)
        }
        return
    }
    val totalWidth = ppm * window.minutes.toFloat()
    // On a page further on (Tonight, Later) now is off the grid: no red line.
    val nowShown = nowSec >= window.from && nowSec < window.to
    val nowX = ppm * window.minuteOf(nowSec)
    val zone = ZoneId.systemDefault()
    // A new page starts at its beginning.
    LaunchedEffect(window.from) { hScroll.scrollTo(0) }
    val firstFocus = remember { FocusRequester() }
    if (isTv && autoFocus) {
        LaunchedEffect(window, channels.firstOrNull()?.let(::gridKey), grid.isNotEmpty()) {
            if (grid.isNotEmpty() && runCatching { firstFocus.requestFocus() }.isSuccess) onAutoFocused()
        }
    }

    Column(modifier.fillMaxSize()) {
        // Times header
        Row(
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .drawBehind {
                    drawRect(Tokens.Line, Offset(0f, size.height - 1f), Size(size.width, 1f))
                },
        ) {
            Box(Modifier.width(channelWidth + sizes.gutter.coerceAtMost(40.dp)))
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .horizontalScroll(hScroll, enabled = false),
            ) {
                Box(Modifier.width(totalWidth).fillMaxHeight()) {
                    window.slots.forEach { slot ->
                        Text(
                            if (startsDay(slot, zone)) "${dayWord(slot, nowSec, zone)} ${label(slot)}" else label(slot),
                            color = Tokens.Text3,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .offset(x = ppm * window.minuteOf(slot))
                                .align(Alignment.CenterStart)
                                .padding(start = 8.dp),
                        )
                    }
                    if (nowShown) {
                        Box(
                            Modifier
                                .offset(x = nowX - 4.dp)
                                .align(Alignment.BottomStart)
                                .padding(bottom = 0.dp)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Tokens.Live),
                        )
                    }
                }
            }
        }
        if (error != null && grid.isEmpty()) {
            Text(error, color = Tokens.Live, fontSize = 13.sp, modifier = Modifier.padding(sizes.gutter))
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().focusGroup(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            items(channels, key = { gridKey(it) }) { channel ->
                val index = channels.indexOf(channel)
                GridRow(
                    channel = channel,
                    programmes = grid[gridKey(channel)],
                    loading = loading,
                    window = window,
                    nowSec = nowSec,
                    ppm = ppm,
                    totalWidth = totalWidth,
                    nowX = nowX.takeIf { nowShown },
                    channelWidth = channelWidth,
                    leading = sizes.gutter.coerceAtMost(40.dp),
                    rowHeight = rowHeight,
                    hScroll = hScroll,
                    focusRequester = if (index == 0) firstFocus else null,
                    onSelect = { programme ->
                        if (programme == null) onPlay(channel) else selected = channel to programme
                    },
                )
            }
        }
    }

    selected?.let { (channel, programme) ->
        ProgrammeDetails(
            channel = channel,
            programme = programme,
            nowSec = nowSec,
            onWatch = {
                selected = null
                onPlay(channel)
            },
            onDismiss = { selected = null },
        )
    }
}

@Composable
private fun GridRow(
    channel: Channel,
    programmes: List<GuideProgramme>?,
    loading: Boolean,
    window: GridWindow,
    nowSec: Long,
    ppm: Dp,
    totalWidth: Dp,
    /** Where now's red line goes; null when now isn't in the window. */
    nowX: Dp?,
    channelWidth: Dp,
    leading: Dp,
    rowHeight: Dp,
    hScroll: ScrollState,
    focusRequester: FocusRequester?,
    onSelect: (GuideProgramme?) -> Unit,
) {
    val isTv = isTvDevice()
    val density = LocalDensity.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(rowHeight)
            .drawBehind { drawRect(Tokens.Line, Offset(0f, size.height - 1f), Size(size.width, 1f)) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Sticky channel column
        Row(
            Modifier
                .width(channelWidth + leading)
                .fillMaxHeight()
                .background(Tokens.Bg)
                .padding(start = leading, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isTv) {
                ChannelLogoTile(channel, 38.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        channel.number?.let {
                            Text(it, color = Tokens.Text3, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 6.dp))
                        }
                        PortalTag(portalLabel(channel))
                    }
                    Text(channel.name, color = Tokens.Text1, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                // Phone: just the logo, with the portal under it.
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ChannelLogoTile(channel, 40.dp)
                    Text(
                        portalLabel(channel),
                        color = Tokens.Text3,
                        fontSize = 9.sp,
                        lineHeight = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(hScroll),
        ) {
            Box(
                Modifier
                    .width(totalWidth)
                    .fillMaxHeight()
                    .drawBehind {
                        if (nowX != null) {
                            val x = with(density) { nowX.toPx() }
                            drawRect(Tokens.Live, Offset(x - 1f, 0f), Size(2f * density.density, size.height))
                        }
                    },
            ) {
                val cells = programmes?.let { gridCells(it, window, nowSec) }.orEmpty()
                if (cells.isEmpty()) {
                    GridCellBox(
                        title = if (programmes == null && loading) "Loading…" else channel.name,
                        subtitle = if (programmes == null && loading) "" else "No guide data",
                        x = 0.dp,
                        width = totalWidth,
                        airing = false,
                        past = false,
                        progress = 0f,
                        focusRequester = focusRequester,
                        onClick = { onSelect(null) },
                    )
                } else {
                    cells.forEachIndexed { i, cell ->
                        GridCellBox(
                            title = cell.programme.title,
                            subtitle = listOfNotNull(
                                "${label(cell.programme.start)} – ${label(cell.programme.stop)}",
                                cell.programme.episodeLine,
                            ).joinToString(" · "),
                            isNew = cell.programme.isNew,
                            x = ppm * cell.startMin,
                            width = ppm * (cell.endMin - cell.startMin),
                            airing = cell.airing,
                            past = cell.past,
                            progress = if (cell.airing) programmeProgress(cell.programme, nowSec) else 0f,
                            // The row's entry point is what's on now (else its first cell).
                            focusRequester = if (cell.airing || (i == 0 && cells.none { it.airing })) focusRequester else null,
                            onClick = { onSelect(cell.programme) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GridCellBox(
    title: String,
    subtitle: String,
    x: Dp,
    width: Dp,
    airing: Boolean,
    past: Boolean,
    progress: Float,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
    isNew: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    val base = if (airing) Tokens.Accent.copy(alpha = 0.16f).compositeOver(Tokens.Surface1) else Tokens.Surface1
    Box(
        Modifier
            .offset(x = x + 2.dp)
            .width((width - 4.dp).coerceAtLeast(4.dp))
            .fillMaxHeight()
            .padding(vertical = 5.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .alpha(if (past && !focused) 0.45f else 1f)
            .clip(shape)
            .background(if (focused) Tokens.Text1 else base)
            .drawBehind {
                if (progress > 0f && !focused) {
                    drawRect(Tokens.Accent.copy(alpha = 0.14f), size = Size(size.width * progress, size.height))
                }
            }
            .border(1.dp, if (airing && !focused) Tokens.Accent.copy(alpha = 0.35f) else Tokens.Line, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isNew) NewMark(Modifier.padding(end = 5.dp))
                Text(
                    title,
                    color = if (focused) Color.Black else Tokens.Text1,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    color = if (focused) Color(0xFF333333) else Tokens.Text3,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun Color.compositeOver(background: Color): Color {
    val a = alpha
    return Color(
        red = red * a + background.red * (1 - a),
        green = green * a + background.green * (1 - a),
        blue = blue * a + background.blue * (1 - a),
        alpha = 1f,
    )
}

/** A programme's details over the Guide, with Watch now while it airs. */
@Composable
internal fun ProgrammeDetails(
    channel: Channel,
    programme: GuideProgramme,
    nowSec: Long,
    onWatch: () -> Unit,
    onDismiss: () -> Unit,
) {
    val airing = programme.start <= nowSec && programme.stop > nowSec
    val watchFocus = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .widthIn(max = 440.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Tokens.Surface2)
                .border(1.dp, Tokens.Line2, RoundedCornerShape(18.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChannelLogoTile(channel, 32.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    listOfNotNull(channel.name, channel.number?.let { "CH $it" }, portalLabel(channel)).joinToString(" · "),
                    color = Tokens.Text2,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (airing) LiveBadge()
            }
            Text(programme.title, color = Tokens.Text1, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            EpisodeLine(programme.isNew, programme.episodeLine, Tokens.Text1, 14.sp)
            Text(
                "${label(programme.start)} – ${label(programme.stop)} · ${(programme.stop - programme.start) / 60} min",
                color = Tokens.Text2,
                fontSize = 13.sp,
            )
            if (airing) ProgressBar(programmeProgress(programme, nowSec), color = Tokens.Live)
            if (programme.desc.isNotBlank()) {
                // The whole description: a long one scrolls (TV: focus it, then Up/Down).
                ScrollingText(programme.desc, color = Tokens.Text2, fontSize = 14.sp, lineHeight = 20.sp, maxHeight = 240.dp)
            }
            if (programme.tvmazeId != null) TvmazeCredit()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                PillButton(
                    if (airing) "Watch now" else "Watch channel",
                    onClick = onWatch,
                    icon = Icons.Filled.PlayArrow,
                    primary = true,
                    modifier = Modifier.focusRequester(watchFocus),
                )
                PillButton("Close", onClick = onDismiss)
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { watchFocus.requestFocus() } }
}
