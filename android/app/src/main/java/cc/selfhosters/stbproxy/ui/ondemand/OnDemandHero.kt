package cc.selfhosters.stbproxy.ui.ondemand

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.ui.common.PillButton
import cc.selfhosters.stbproxy.ui.common.Pill
import cc.selfhosters.stbproxy.ui.common.PortalTag
import cc.selfhosters.stbproxy.ui.common.TitleArt
import cc.selfhosters.stbproxy.ui.common.designSizes
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.theme.Tokens

/**
 * On Demand's hero, the twin of Home's live one: the newest title with a poster, its
 * poster large (right on TV, on top on a phone) over its blurred backdrop, "New on"
 * its portal, the name, facts and synopsis ([state]'s detail, once loaded), then Play
 * (the [focus] target: TV focus lands here) and Details. A failed Play shows under them.
 */
@Composable
internal fun OnDemandHero(
    item: OnDemandItem,
    state: TitleDetailState,
    focus: FocusRequester,
    onPlay: () -> Unit,
    onDetails: () -> Unit,
    onFocused: () -> Unit,
) {
    val tv = isTvDevice()
    val sizes = designSizes()
    val detail = state.detail.takeIf { state.key == itemKey(item) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (tv) 340.dp else 540.dp),
    ) {
        TitleBackdrop(item.poster, item.name, Modifier.matchParentSize())
        TitleArt(
            item.poster,
            item.name,
            Modifier
                .align(if (tv) Alignment.CenterEnd else Alignment.TopCenter)
                .padding(end = if (tv) 120.dp else 0.dp, top = if (tv) 0.dp else 56.dp)
                .height(if (tv) 250.dp else 210.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp)),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Tokens.Bg)),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = sizes.gutter, end = sizes.gutter, bottom = if (tv) 24.dp else 16.dp)
                .widthIn(max = 560.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "NEW ON",
                    color = Tokens.Text2,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp,
                )
                Spacer(Modifier.width(8.dp))
                PortalTag(portalLabel(item), onArt = true)
                if (item.isSeries) Pill("SERIES", Modifier.padding(start = 8.dp), background = Color(0x99000000))
            }
            Text(
                item.name,
                style = if (tv) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineLarge,
                color = Tokens.Text1,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            detailFacts(item, detail).takeIf { it.isNotEmpty() }?.let {
                Text(it, color = Tokens.Text2, fontSize = 13.sp, maxLines = 1)
            }
            detail?.description?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Tokens.Text2, fontSize = 14.sp, maxLines = if (tv) 2 else 3, overflow = TextOverflow.Ellipsis)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .padding(top = 4.dp)
                    .onFocusChanged { if (it.hasFocus) onFocused() },
            ) {
                PillButton(
                    if (state.busy) "Starting…" else heroPlayLabel(state.buttons.takeIf { detail != null }),
                    onClick = onPlay,
                    icon = Icons.Filled.PlayArrow,
                    primary = true,
                    modifier = Modifier.focusRequester(focus),
                )
                PillButton("Details", onClick = onDetails, icon = Icons.Filled.Info)
            }
            state.actionError?.takeIf { detail != null }?.let {
                Text(it, color = Tokens.Live, fontSize = 13.sp, maxLines = 3)
            }
        }
    }
}
