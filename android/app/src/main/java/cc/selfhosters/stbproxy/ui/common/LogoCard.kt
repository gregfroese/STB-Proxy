package cc.selfhosters.stbproxy.ui.common

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.episodeLine
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.ui.picker.logoCardMeta
import cc.selfhosters.stbproxy.ui.picker.portalLabel
import cc.selfhosters.stbproxy.ui.picker.showTileHeadline
import cc.selfhosters.stbproxy.ui.theme.Tokens
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.time.Instant
import kotlin.math.abs

/** A logo card's art is square: as tall as it is wide (On Demand's poster width). */
@Composable
fun logoCardArtHeight(): Dp = designSizes().posterWidth

/**
 * A live channel as a square logo card (`.scratch/live-tv-cards`, variant B): the
 * channel's logo big on a dark or light plate (whichever it reads on; its initials without
 * one), its number, the favourite star and a progress line on the art; under it what's on
 * now, its episode (with NEW), the channel's name with the time left, and its portal. On a
 * phone a title too long for the card scrolls by on its own; on a TV, while it is focused.
 * Sized like On Demand's posters, so Live TV reads like the other pages.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LogoCard(
    channel: Channel,
    nowNext: NowNext?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = designSizes().posterWidth,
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
    val programme = nowNext?.now
    val scrolls = (if (tv) focused else true) && !reducedMotion()
    Column(modifier = modifier.then(if (width != Dp.Unspecified) Modifier.width(width) else Modifier)) {
        Box(
            modifier = Modifier
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .fillMaxWidth()
                .aspectRatio(1f)
                .focusLift(shape, onFocus = {
                    focused = it
                    if (it) onFocused()
                })
                .clip(shape)
                .then(if (current) Modifier.border(3.dp, Tokens.Accent, shape) else Modifier)
                .then(
                    if (onLongClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                    else Modifier.clickable(onClick = onClick),
                ),
        ) {
            var plate by remember(channel.logo) { mutableStateOf(channel.logo?.let(LogoPlates::get) ?: LogoPlate.DARK) }
            LogoArt(channel, plate, { plate = it }, Modifier.fillMaxSize())
            channel.number?.let {
                Text(
                    it,
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0x8C000000))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
            if (channel.favourite) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = "Favourite",
                    tint = Tokens.Star,
                    modifier = Modifier.align(Alignment.TopEnd).padding(7.dp).size(14.dp),
                )
            }
            if (fraction != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 8.dp, end = 8.dp, bottom = 7.dp)
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (plate == LogoPlate.LIGHT) Color(0x2E000000) else Color(0x59000000)),
                ) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(if (plate == LogoPlate.LIGHT) Color(0xFF26262E) else Tokens.Text1))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                showTileHeadline(channel, nowNext),
                color = Tokens.Text1,
                fontSize = sizes.cardTitle,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = if (scrolls) TextOverflow.Clip else TextOverflow.Ellipsis,
                // Text that fits never moves; staggered so a row doesn't scroll in step.
                modifier = if (scrolls) {
                    Modifier.basicMarquee(
                        iterations = Int.MAX_VALUE,
                        initialDelayMillis = if (tv) 700 else 1200 + (abs(channel.channelId.hashCode()) % 4) * 700,
                        repeatDelayMillis = 1800,
                    )
                } else {
                    Modifier
                },
            )
        }
        // NEW sits here, not on the title line, so the title has the card's whole width.
        programme?.let { EpisodeLine(it.isNew, it.episodeLine, Tokens.Text2, sizes.cardMeta, Modifier.padding(top = 2.dp)) }
        Text(
            logoCardMeta(channel, nowNext, now),
            color = Tokens.Text3,
            fontSize = sizes.cardMeta,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 1.dp),
        )
        // "Playing on another screen" / "Main is full", where the screen follows the Tuners.
        val mark = LocalTunerMarks.current?.markFor(channel, current)
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PortalTag(portalLabel(channel), Modifier.padding(end = 6.dp))
            if (mark != null) TunerMarkLabel(mark)
        }
    }
}

/** The logo on its plate, or the channel's initials on its tint when it has none (or it won't load). */
@Composable
private fun LogoArt(
    channel: Channel,
    plate: LogoPlate,
    onPlate: (LogoPlate) -> Unit,
    modifier: Modifier,
    initialsSize: TextUnit = 26.sp,
    /** How much of the plate the logo may fill (width, height). */
    logoFill: Pair<Float, Float> = 0.7f to 0.62f,
) {
    val url = channel.logo?.takeIf { it.isNotBlank() }
    var failed by remember(url) { mutableStateOf(false) }
    val hue = nameHue(channel.name)
    Box(
        modifier = modifier.drawBehind {
            if (plate == LogoPlate.LIGHT) {
                drawRect(Brush.verticalGradient(listOf(Color(0xFFF3F3F6), Color(0xFFD9DAE0))))
            } else {
                drawRect(Brush.linearGradient(listOf(Tokens.Surface3, Color(0xFF141419)), Offset.Zero, Offset(size.width * 0.5f, size.height)))
                drawRect(
                    Brush.radialGradient(
                        listOf(Color.hsl(hue, 0.45f, 0.30f).copy(alpha = 0.55f), Color.Transparent),
                        Offset(size.width, 0f),
                        size.width * 1.1f,
                    ),
                )
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        if (url == null || failed) {
            // Initials are white: never on the light plate.
            LaunchedEffect(plate) { if (plate == LogoPlate.LIGHT) onPlate(LogoPlate.DARK) }
            Text(
                initials(channel.name),
                color = Color.White,
                fontSize = initialsSize,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
            )
        } else {
            val context = LocalContext.current
            // Software bitmaps, so the first load can be looked at to choose the plate.
            val request = remember(url) { ImageRequest.Builder(context).data(url).allowHardware(false).build() }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onError = { failed = true },
                onSuccess = { state ->
                    if (LogoPlates.get(url) == null) {
                        val chosen = (state.result.drawable as? BitmapDrawable)?.bitmap?.let(::platePixels)?.let(::logoPlate) ?: LogoPlate.DARK
                        LogoPlates.put(url, chosen)
                        onPlate(chosen)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth(logoFill.first)
                    .fillMaxHeight(logoFill.second),
            )
        }
    }
}

/** A channel's logo on its plate at [size] (a phone's channel list): the same plate as its card. */
@Composable
fun LogoThumb(channel: Channel, size: Dp, modifier: Modifier = Modifier) {
    var plate by remember(channel.logo) { mutableStateOf(channel.logo?.let(LogoPlates::get) ?: LogoPlate.DARK) }
    LogoArt(
        channel,
        plate,
        { plate = it },
        modifier.size(size).clip(RoundedCornerShape(size * 0.22f)),
        initialsSize = (size.value * 0.36f).sp,
        logoFill = 0.86f to 0.76f,
    )
}

/** A small copy of a logo's pixels, enough to judge its ink. */
private fun platePixels(bitmap: Bitmap): IntArray? = runCatching {
    val small = Bitmap.createScaledBitmap(bitmap, 32, 32, true)
    IntArray(32 * 32).also { small.getPixels(it, 0, 32, 0, 0, 32, 32) }
}.getOrNull()

/** The system's "remove animations" setting: then titles stay still. */
@Composable
private fun reducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        runCatching { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
}
