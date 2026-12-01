package cc.selfhosters.stbproxy.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.selfhosters.stbproxy.data.epg.ClockFormat
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.episodeLine
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.picker.portalLabel
import cc.selfhosters.stbproxy.ui.picker.showTileHeadline
import cc.selfhosters.stbproxy.ui.picker.showTileMeta
import cc.selfhosters.stbproxy.ui.picker.timeLeftLabel
import cc.selfhosters.stbproxy.ui.theme.Tokens
import coil.compose.AsyncImage
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/*
 * The redesign's shared building blocks (`.scratch/ui-redesign`): cards, shelves, chips
 * and pill buttons, used by phone and TV alike. On TV a focused card lifts (scale +
 * white ring + shadow); there is no other focus colour.
 */

/** Sizes that change between phone and TV (10-foot) layouts. */
data class DesignSizes(
    val gutter: Dp,
    val posterWidth: Dp,
    val landscapeWidth: Dp,
    val liveWidth: Dp,
    val circle: Dp,
    val rowGap: Dp,
    val shelfTitle: TextUnit,
    val cardTitle: TextUnit,
    val cardMeta: TextUnit,
)

@Composable
fun designSizes(): DesignSizes = if (isTvDevice()) {
    DesignSizes(40.dp, 116.dp, 210.dp, 210.dp, 72.dp, 14.dp, 18.sp, 13.sp, 11.sp)
} else {
    DesignSizes(16.dp, 112.dp, 236.dp, 236.dp, 68.dp, 10.dp, 17.sp, 14.sp, 12.sp)
}

/**
 * The TV focus lift: while focused the element scales up and gets a white ring and a
 * shadow. [onFocus] reports focus to the caller (e.g. to show details elsewhere).
 */
@Composable
fun Modifier.focusLift(
    shape: Shape = RoundedCornerShape(12.dp),
    scale: Float = 1.08f,
    ring: Dp = 3.dp,
    onFocus: (Boolean) -> Unit = {},
): Modifier {
    var focused by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (focused) scale else 1f, tween(180), label = "lift")
    return this
        .onFocusChanged {
            focused = it.isFocused
            onFocus(it.isFocused)
        }
        // Scale the drawing only. A graphicsLayer scale would also scale the bounds the
        // card asks its rows to scroll into view, and those grow while the lift animates:
        // a TV row then settled a few pixels off on each move, so it jittered up and down.
        .drawWithContent {
            scale(s) { this@drawWithContent.drawContent() }
        }
        .then(if (focused) Modifier.shadow(18.dp, shape, clip = false) else Modifier)
        .border(if (focused) ring else 0.dp, if (focused) Color.White else Color.Transparent, shape)
}

/** A focus-lift that only lifts the artwork: use [onFocus] to track state for the outer card. */
@Composable
fun rememberFocused() = remember { mutableStateOf(false) }

/** A deterministic gradient for a name, standing in where there is no artwork. */
fun artBrush(name: String): Brush {
    val hue = nameHue(name)
    return Brush.linearGradient(
        listOf(
            Color.hsl(hue, 0.55f, 0.30f),
            Color.hsl((hue + 50f) % 360f, 0.45f, 0.12f),
        ),
    )
}

/** The red LIVE badge. */
@Composable
fun LiveBadge(modifier: Modifier = Modifier, big: Boolean = false) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Tokens.Live)
            .padding(horizontal = if (big) 10.dp else 7.dp, vertical = if (big) 4.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(if (big) 7.dp else 5.dp).clip(CircleShape).background(Color.White))
        Spacer(Modifier.width(5.dp))
        Text("LIVE", color = Color.White, fontSize = if (big) 13.sp else 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp)
    }
}

/** A small translucent tag (SERIES, ratings, UP NEXT). */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier, background: Color = Tokens.GlassStrong, color: Color = Tokens.Text1) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(background)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(text, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp, maxLines = 1)
    }
}

/**
 * Which portal a channel or title comes from: a small, quiet tag in the secondary text
 * colour. [onArt] darkens it for use over artwork. Nothing for a blank name.
 */
@Composable
fun PortalTag(name: String, modifier: Modifier = Modifier, onArt: Boolean = false) {
    if (name.isBlank()) return
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (onArt) Color(0xA6000000) else Tokens.Surface3)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(
            name,
            color = Tokens.Text2,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The portal filter: "All portals" and a chip per portal, the [selected] one white.
 * Shown only when there are two or more portals. [wrap] lays the chips out over
 * several lines (a narrow pane) instead of one scrolling row.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PortalFilterChips(
    portals: List<PortalOption>,
    selected: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
    wrap: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    if (!showPortalFilter(portals)) return
    val chips: @Composable () -> Unit = { PortalChips(portals, selected, onSelect) }
    if (wrap) {
        FlowRow(
            modifier = modifier.fillMaxWidth().padding(contentPadding),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) { chips() }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(contentPadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) { chips() }
    }
}

/** The portal filter's chips alone, for a row that already holds other chips. */
@Composable
fun PortalChips(portals: List<PortalOption>, selected: String?, onSelect: (String?) -> Unit) {
    AppChip(label = ALL_PORTALS_LABEL, selected = selected == null, onClick = { onSelect(null) })
    portals.forEach { portal ->
        AppChip(label = portal.name, selected = portal.id == selected, onClick = { onSelect(portal.id) })
    }
}

/** A thin rounded progress bar. */
@Composable
fun ProgressBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = Tokens.Accent,
    height: Dp = 3.dp,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(Color(0x2EFFFFFF)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(CircleShape)
                .background(color),
        )
    }
}

/** A shelf header: a bold title and an optional "See all ›". */
@Composable
fun ShelfHeader(title: String, modifier: Modifier = Modifier, onSeeAll: (() -> Unit)? = null) {
    val sizes = designSizes()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = sizes.gutter, end = sizes.gutter, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            title,
            fontSize = sizes.shelfTitle,
            fontWeight = FontWeight.Bold,
            color = Tokens.Text1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (onSeeAll != null && !isTvDevice()) {
            Text(
                "See all ›",
                color = Tokens.Text3,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(start = 12.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onSeeAll)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
}

/**
 * A titled horizontal shelf of cards. A phone shows [onSeeAll] as "See all ›" in the
 * header; a TV (where the header can't take focus) as a last card [seeAllHeight] tall,
 * the height of the row's artwork.
 */
@Composable
fun Shelf(
    title: String,
    modifier: Modifier = Modifier,
    onSeeAll: (() -> Unit)? = null,
    state: LazyListState = rememberLazyListState(),
    seeAllHeight: Dp? = null,
    /** Lets the screen put TV focus back on the See all card. */
    seeAllFocus: FocusRequester? = null,
    content: LazyListScope.() -> Unit,
) {
    val sizes = designSizes()
    val seeAllCard = onSeeAll.takeIf { isTvDevice() && seeAllHeight != null }
    Column(modifier = modifier.fillMaxWidth()) {
        ShelfHeader(title, onSeeAll = onSeeAll)
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = sizes.gutter, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(sizes.rowGap),
        ) {
            content()
            if (seeAllCard != null && seeAllHeight != null) {
                item(key = "__see_all__") {
                    SeeAllCard(
                        seeAllCard,
                        seeAllHeight,
                        if (seeAllFocus != null) Modifier.focusRequester(seeAllFocus) else Modifier,
                    )
                }
            }
        }
    }
}

/** A TV shelf's last card: "See all ›", opening everything the row is a taste of. */
@Composable
fun SeeAllCard(onClick: () -> Unit, height: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .width(maxOf(height * 0.75f, 120.dp))
            .height(height)
            .focusLift(shape)
            .clip(shape)
            .background(Tokens.Surface2)
            .clickable(onClickLabel = "See all", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text("See all ›", color = Tokens.Text1, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** The height of a [PosterCard]'s artwork, for its shelf's [SeeAllCard]. */
@Composable
fun posterArtHeight(): Dp = designSizes().posterWidth * 1.5f

/** The height of a [ShowTile]'s artwork, for its shelf's [SeeAllCard]. */
@Composable
fun showTileArtHeight(): Dp = designSizes().liveWidth * 9f / 16f

/** A filter/category chip: grey, white when selected. */
@Composable
fun AppChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int? = null,
    leading: ImageVector? = null,
) {
    val tv = isTvDevice()
    val bg = if (selected) Tokens.Text1 else Tokens.Surface3
    val fg = if (selected) Color.Black else Tokens.Text2
    Row(
        modifier = modifier
            .focusLift(CircleShape, scale = 1.06f, ring = 2.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = if (tv) 16.dp else 14.dp, vertical = if (tv) 8.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            Icon(leading, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        if (count != null) {
            Spacer(Modifier.width(6.dp))
            Text(count.toString(), color = fg.copy(alpha = 0.6f), fontSize = 11.sp)
        }
    }
}

/** A pill button: white primary, translucent secondary. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    val tv = isTvDevice()
    val bg = if (primary) Tokens.Text1 else Tokens.GlassStrong
    val fg = if (primary) Color(0xFF0A0A0A) else Tokens.Text1
    Row(
        modifier = modifier
            .focusLift(CircleShape, scale = 1.06f)
            .clip(CircleShape)
            .background(if (enabled) bg else bg.copy(alpha = 0.4f))
            .clickable(enabled = enabled, onClick = onClick)
            .height(if (tv) 44.dp else 44.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** A round translucent icon button (start over, watched, download, more). */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Tokens.Text1,
) {
    Box(
        modifier = modifier
            .size(44.dp)
            .focusLift(CircleShape, scale = 1.1f)
            .clip(CircleShape)
            .background(Tokens.GlassStrong.copy(alpha = if (enabled) 0.22f else 0.1f))
            .clickable(enabled = enabled, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(20.dp))
    }
}

/** A channel's logo (or its initials on a gradient) in a rounded square. */
@Composable
fun ChannelLogoTile(channel: Channel, size: Dp, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(size * 0.22f)) {
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(if (channel.logo.isNullOrBlank()) artBrush(channel.name) else Brush.linearGradient(listOf(Color(0x33FFFFFF), Color(0x1AFFFFFF)))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            initials(channel.name),
            color = Color.White,
            fontSize = (size.value * 0.3f).sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
        if (!channel.logo.isNullOrBlank()) {
            AsyncImage(
                model = channel.logo,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF1C1C24))
                    .padding(size * 0.12f),
            )
        }
    }
}

fun initials(name: String): String =
    name.split(' ').filter { it.isNotBlank() }.map { it.first().uppercaseChar() }.joinToString("").take(3)

/** A time of day the way the device writes it (12- or 24-hour). */
fun clock(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): String = ClockFormat.format(instant, zone)

/** How far through the airing programme we are (0..1), or null without guide data. */
fun nowFraction(nowNext: NowNext?, now: Instant = Instant.now()): Float? {
    val p = nowNext?.now ?: return null
    val stop = p.stop ?: return null
    val total = stop.epochSecond - p.start.epochSecond
    if (total <= 0) return null
    return ((now.epochSecond - p.start.epochSecond).toFloat() / total).coerceIn(0f, 1f)
}

/** "12 min left" (or "1h 50m left") for the airing programme, or null. */
fun minutesLeft(nowNext: NowNext?, now: Instant = Instant.now()): String? = timeLeftLabel(nowNext?.now?.stop, now)

/**
 * One line of card text: still, with an ellipsis, until the card is [focused]; then, if
 * it does not fit, it scrolls by (a marquee) so it can be read whole. Text that fits
 * never moves.
 */
@Composable
fun CardText(
    text: String,
    focused: Boolean,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
) {
    Text(
        text,
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        maxLines = 1,
        softWrap = false,
        overflow = if (focused) TextOverflow.Clip else TextOverflow.Ellipsis,
        modifier = modifier.then(if (focused) Modifier.cardMarquee() else Modifier),
    )
}

/** The focused-card marquee: a short pause, then round and round while focus stays. */
fun Modifier.cardMarquee(): Modifier =
    basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 700, repeatDelayMillis = 1500)

/** A name's hue (0..360): the tint its art is drawn in. */
fun nameHue(name: String): Float = (abs(name.hashCode()) % 360).toFloat()

/** A show tile's art: a dark surface lit from the top-right corner in the channel's hue. */
private fun Modifier.showTileArt(name: String): Modifier {
    val tint = Color.hsl(nameHue(name), 0.5f, 0.32f).copy(alpha = 0.8f)
    return drawBehind {
        drawRect(Brush.linearGradient(listOf(Tokens.Surface3, Tokens.Surface1), Offset.Zero, Offset(size.width * 0.4f, size.height)))
        drawRect(Brush.radialGradient(listOf(tint, Color.Transparent), Offset(size.width, 0f), size.width * 0.95f))
    }
}

/**
 * A live channel as a show tile (`.scratch/live-tv-polish`, variant C): 16:9 art in the
 * channel's tint with what's on now drawn big on it (the channel's name without guide
 * data), the logo and number in the corner, the favourite star, a thin progress line;
 * under it the channel's name, the time left and what's next, and its portal. No LIVE
 * badge: everything here is live. Focused, lines that don't fit scroll by.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShowTile(
    channel: Channel,
    nowNext: NowNext?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = designSizes().liveWidth,
    current: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    now: Instant = Instant.now(),
    /** A long press (or holding OK on a remote): Recent's "remove this one". */
    onLongClick: (() -> Unit)? = null,
) {
    val sizes = designSizes()
    val tv = isTvDevice()
    val shape = RoundedCornerShape(12.dp)
    var focused by remember { mutableStateOf(false) }
    val fraction = nowFraction(nowNext, now)
    Column(modifier = modifier.then(if (width != Dp.Unspecified) Modifier.width(width) else Modifier)) {
        Box(
            modifier = Modifier
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .focusLift(shape, onFocus = {
                    focused = it
                    if (it) onFocused()
                })
                .clip(shape)
                .showTileArt(channel.name)
                .then(if (current) Modifier.border(3.dp, Tokens.Accent, shape) else Modifier)
                .then(
                    if (onLongClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                    else Modifier.clickable(onClick = onClick),
                ),
        ) {
            // The show's own artwork (TVmaze) over the channel's tint, when there is some.
            ShowArt(
                nowNext?.now?.showImage,
                scrim = Brush.verticalGradient(0f to Color(0x55000000), 0.45f to Color(0x88000000), 1f to Color(0xE6000000)),
            )
            Row(
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChannelLogoTile(channel, if (tv) 28.dp else 30.dp, shape = RoundedCornerShape(7.dp))
                channel.number?.let {
                    Spacer(Modifier.width(7.dp))
                    Text(it, color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            if (channel.favourite) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = "Favourite",
                    tint = Tokens.Star,
                    modifier = Modifier.align(Alignment.TopEnd).padding(9.dp).size(15.dp),
                )
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, end = 12.dp, bottom = 17.dp),
            ) {
                nowNext?.now?.let { programme ->
                    EpisodeLine(
                        programme.isNew,
                        programme.episodeLine,
                        Tokens.Text2,
                        11.sp,
                        Modifier.padding(bottom = 3.dp),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                ShowHeadline(
                    text = showTileHeadline(channel, nowNext),
                    focused = focused,
                    fontSize = if (tv) 16.sp else 17.sp,
                )
            }
            if (fraction != null) {
                ProgressBar(
                    fraction,
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                    color = Tokens.Text1,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        CardText(channel.name, focused, Tokens.Text1, sizes.cardTitle, fontWeight = FontWeight.SemiBold)
        CardText(showTileMeta(nowNext, now), focused, Tokens.Text3, sizes.cardMeta, Modifier.padding(top = 1.dp))
        // "Playing on another screen" / "Main is full", where the screen follows the Tuners.
        val mark = LocalTunerMarks.current?.markFor(channel, current)
        Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            PortalTag(portalLabel(channel), Modifier.padding(end = 6.dp))
            if (mark != null) TunerMarkLabel(mark)
        }
    }
}

/**
 * The show on a tile's art: bold, two lines at most with an ellipsis; focused, a title
 * that did not fit becomes one scrolling line.
 */
@Composable
private fun ShowHeadline(text: String, focused: Boolean, fontSize: TextUnit, modifier: Modifier = Modifier) {
    var overflows by remember(text) { mutableStateOf(false) }
    val scrolling = focused && overflows
    Text(
        text,
        color = Tokens.Text1,
        fontSize = fontSize,
        lineHeight = fontSize * 1.1f,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.2).sp,
        maxLines = if (scrolling) 1 else 2,
        softWrap = !scrolling,
        overflow = if (scrolling) TextOverflow.Clip else TextOverflow.Ellipsis,
        onTextLayout = { if (!scrolling) overflows = it.hasVisualOverflow },
        modifier = modifier.then(if (scrolling) Modifier.cardMarquee() else Modifier),
    )
}

/**
 * A recent channel as a circle with its name, and its portal, under it. [onLongClick]
 * (a long press, or holding OK on a remote) takes it out of Recent.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChannelCircle(
    channel: Channel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val sizes = designSizes()
    Column(modifier = modifier.width(sizes.circle + 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(sizes.circle)
                .focusLift(CircleShape, scale = 1.1f)
                .clip(CircleShape)
                .then(
                    if (onLongClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                    else Modifier.clickable(onClick = onClick),
                ),
        ) {
            ChannelLogoTile(channel, sizes.circle, shape = CircleShape)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            channel.name,
            color = Tokens.Text2,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Text(
            channel.portalName.ifBlank { channel.portal },
            color = Tokens.Text3,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** A title's artwork: its poster (fetched with the login), else its name on a gradient. */
@Composable
fun TitleArt(poster: String?, name: String, modifier: Modifier = Modifier, showName: Boolean = true) {
    val url = LocalAppContainer.current.apiClient.onDemandPosterUrl(poster)
    Box(modifier = modifier.background(artBrush(name)), contentAlignment = Alignment.BottomStart) {
        if (showName) {
            Text(
                name.uppercase(),
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 15.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(10.dp),
            )
        }
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** An On Demand title as a 2:3 poster with SERIES / ✓ / progress badges, and its facts and portal below. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    item: OnDemandItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = designSizes().posterWidth,
    progress: Float? = null,
    facts: String? = null,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
) {
    val sizes = designSizes()
    val shape = RoundedCornerShape(12.dp)
    var focused by remember { mutableStateOf(false) }
    Column(modifier = modifier.then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())) {
        Box(
            modifier = Modifier
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .focusLift(shape, onFocus = {
                    focused = it
                    if (it) onFocused()
                })
                .clip(shape)
                .then(
                    if (onLongClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                    else Modifier.clickable(onClick = onClick),
                ),
        ) {
            TitleArt(item.poster, item.name, Modifier.fillMaxSize())
            // No HD badge: portals flag nearly every title HD, so it would say nothing.
            if (item.isSeries) {
                Row(Modifier.align(Alignment.TopStart).padding(7.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Pill("SERIES", background = Color(0x99000000))
                }
            }
            if (item.progress?.watched == true) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color(0x99000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Check, contentDescription = "Watched", tint = Tokens.Ok, modifier = Modifier.size(14.dp))
                }
            }
            progress?.let {
                ProgressBar(it, Modifier.align(Alignment.BottomCenter).padding(8.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        CardText(item.name, focused, Tokens.Text1, sizes.cardTitle, fontWeight = FontWeight.SemiBold)
        if (facts != null) {
            // Kept even when blank (no year or rating), so every card in a row lines up.
            Text(facts.ifBlank { " " }, color = Tokens.Text3, fontSize = sizes.cardMeta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PortalTag(item.portalName.ifBlank { item.portal }, Modifier.padding(top = 4.dp))
    }
}

/** A 16:9 Continue watching card: artwork, play glyph, progress, title, its portal and what's left. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LandscapeCard(
    item: OnDemandItem,
    subtitle: String,
    progress: Float?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = designSizes().landscapeWidth,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
) {
    val sizes = designSizes()
    val shape = RoundedCornerShape(12.dp)
    var focused by remember { mutableStateOf(false) }
    Column(modifier = modifier.width(width)) {
        Box(
            modifier = Modifier
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .focusLift(shape, onFocus = {
                    focused = it
                    if (it) onFocused()
                })
                .clip(shape)
                .then(
                    if (onLongClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                    else Modifier.clickable(onClick = onClick),
                ),
        ) {
            TitleArt(item.poster, item.name, Modifier.fillMaxSize())
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000)))),
            )
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color(0xE6FFFFFF)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.Black, modifier = Modifier.size(24.dp))
            }
            progress?.let { ProgressBar(it, Modifier.align(Alignment.BottomCenter).padding(10.dp)) }
        }
        Spacer(Modifier.height(8.dp))
        CardText(item.name, focused, Tokens.Text1, sizes.cardTitle, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
            PortalTag(item.portalName.ifBlank { item.portal }, Modifier.padding(end = 6.dp))
            if (subtitle.isNotBlank()) {
                Text(subtitle, color = Tokens.Text3, fontSize = sizes.cardMeta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A large page title with an optional subtitle and trailing tools. */
@Composable
fun PageHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    tools: @Composable RowScope.() -> Unit = {},
) {
    val sizes = designSizes()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = sizes.gutter, end = sizes.gutter, top = 20.dp, bottom = 12.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = Tokens.Text1, maxLines = 1)
            subtitle?.let { Text(it, color = Tokens.Text3, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        tools()
    }
}
