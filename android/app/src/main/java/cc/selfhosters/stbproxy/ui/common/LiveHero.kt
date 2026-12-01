package cc.selfhosters.stbproxy.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.episodeLine
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.ui.picker.portalLabel
import cc.selfhosters.stbproxy.ui.theme.Tokens
import java.time.Instant

/**
 * A live programme as a hero (Home and Live TV): the channel's tint with its logo large,
 * LIVE, its portal and channel, the programme on now with its progress and description,
 * then Watch live (the [focus] target) and, given [onGuide], Guide. [onFocused] fires
 * when a button takes focus, so the caller can keep the whole hero in view.
 */
@Composable
fun LiveHero(
    channel: Channel,
    nowNext: NowNext?,
    now: Instant,
    focus: FocusRequester,
    onWatch: () -> Unit,
    onGuide: (() -> Unit)?,
    onFocused: () -> Unit,
    height: Dp? = null,
) {
    val isTv = isTvDevice()
    val sizes = designSizes()
    val programme = nowNext?.now
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height ?: if (isTv) 340.dp else 500.dp)
            .background(artBrush(channel.name)),
    ) {
        // The show's artwork (TVmaze), blurred, over the channel's tint when there is some;
        // the scrims below keep the copy legible.
        ShowArt(programme?.showImage, scrim = Brush.verticalGradient(listOf(Color(0x33000000), Color(0x66000000))), blurred = true)
        // The channel's logo, large, on the right (on phones, above the copy).
        ChannelLogoTile(
            channel,
            if (isTv) 150.dp else 120.dp,
            modifier = Modifier
                .align(if (isTv) Alignment.CenterEnd else Alignment.TopCenter)
                .padding(end = if (isTv) 120.dp else 0.dp, top = if (isTv) 0.dp else 110.dp),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    if (isTv) {
                        Brush.horizontalGradient(0f to Color(0xF208080B), 0.45f to Color(0x9908080B), 0.8f to Color.Transparent)
                    } else {
                        Brush.verticalGradient(0.3f to Color.Transparent, 0.7f to Color(0xCC08080B), 1f to Tokens.Bg)
                    },
                ),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Tokens.Bg)))
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = sizes.gutter, end = sizes.gutter, bottom = if (isTv) 28.dp else 20.dp)
                .widthIn(max = 560.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiveBadge()
                Spacer(Modifier.width(10.dp))
                PortalTag(portalLabel(channel), Modifier.padding(end = 10.dp), onArt = true)
                Text(
                    "ON ${channel.name.uppercase()}" + (channel.number?.let { " · CH $it" } ?: ""),
                    color = Tokens.Text2,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                programme?.title ?: channel.name,
                style = if (isTv) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineLarge,
                color = Tokens.Text1,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (programme != null) {
                EpisodeLine(
                    programme.isNew,
                    programme.episodeLine,
                    Tokens.Text1,
                    if (isTv) 16.sp else 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.widthIn(max = 380.dp)) {
                    Text(clock(programme.start), color = Tokens.Text2, fontSize = 12.sp)
                    ProgressBar(
                        nowFraction(nowNext, now) ?: 0f,
                        Modifier.weight(1f).padding(horizontal = 10.dp),
                        color = Tokens.Live,
                    )
                    programme.stop?.let { Text(clock(it), color = Tokens.Text2, fontSize = 12.sp) }
                }
                programme.description?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = Tokens.Text2, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .padding(top = 4.dp)
                    .onFocusChanged { if (it.hasFocus) onFocused() },
            ) {
                PillButton(
                    "Watch live",
                    onClick = onWatch,
                    icon = Icons.Filled.PlayArrow,
                    primary = true,
                    modifier = Modifier.focusRequester(focus),
                )
                if (onGuide != null) PillButton("Guide", onClick = onGuide, icon = Icons.Filled.DateRange)
            }
        }
    }
}
