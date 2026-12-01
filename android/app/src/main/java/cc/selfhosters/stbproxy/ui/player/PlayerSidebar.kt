package cc.selfhosters.stbproxy.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.selfhosters.stbproxy.data.epg.NowNext
import cc.selfhosters.stbproxy.data.epg.Programme
import cc.selfhosters.stbproxy.data.epg.episodeLine
import cc.selfhosters.stbproxy.data.epg.episodeTeaser
import cc.selfhosters.stbproxy.data.epg.resolveNowNext
import cc.selfhosters.stbproxy.data.epg.resolvedFor
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.ui.common.EpisodeLine
import cc.selfhosters.stbproxy.ui.common.PortalTag
import cc.selfhosters.stbproxy.ui.common.focusRing
import cc.selfhosters.stbproxy.ui.picker.portalLabel
import java.time.Instant
import java.time.ZoneId

/** Fixed width of the TV sidebar. */
val SidebarWidth = 340.dp

/**
 * The persistent now/next sidebar (spec 2.6). On TV it is a right-hand pane; on
 * phone the same content fills the bottom sheet. TV uses a Compose-for-TV
 * surface, phone a mobile Material surface (spec 2.10).
 *
 * [focusCurrent] opens the channel list scrolled to the current channel with focus
 * on it, for a remote.
 */
@Composable
fun PlayerSidebar(
    state: PlayerUiState,
    isTv: Boolean,
    onSelectChannel: (Int) -> Unit,
    modifier: Modifier = Modifier,
    focusCurrent: Boolean = false,
) {
    if (isTv) {
        androidx.tv.material3.Surface(modifier = modifier) {
            SidebarContent(state, onSelectChannel, focusCurrent)
        }
    } else {
        androidx.compose.material3.Surface(
            modifier = modifier,
            color = MaterialTheme.colorScheme.surface,
        ) {
            SidebarContent(state, onSelectChannel, focusCurrent)
        }
    }
}

@Composable
private fun SidebarContent(
    state: PlayerUiState,
    onSelectChannel: (Int) -> Unit,
    focusCurrent: Boolean,
) {
    val zone = ZoneId.systemDefault()
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (state.currentIndex - 2).coerceAtLeast(0),
    )
    // Focus the current row once, when it is first composed.
    var focusPending by remember { mutableStateOf(focusCurrent) }
    val channel = state.channel
    val resolved = resolveNowNext(channel?.epgId?.let { state.nowNext[it] }, state.now)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        BasicLabel(
            text = "CH ${channel?.number ?: "—"} · ${state.scopeLabel}",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicLabel(
                text = channel?.name ?: "—",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.weight(1f, fill = false),
            )
            channel?.let { PortalTag(portalLabel(it), Modifier.padding(start = 8.dp)) }
        }

        Spacer(Modifier.height(10.dp))
        SectionLabel("On now")
        ProgrammeCard(resolved?.now, state.now, zone, showProgress = true)

        SectionLabel("Up next")
        ProgrammeCard(resolved?.next, state.now, zone, showProgress = false)

        SectionLabel("${state.scopeLabel} — channel up/down")
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(
                items = state.zapList,
                key = { _, c -> "${c.portal}/${c.channelId}" },
            ) { index, c ->
                ZapRow(
                    channel = c,
                    selected = index == state.currentIndex,
                    nowNext = state.nowNext.resolvedFor(c.epgId, state.now),
                    now = state.now,
                    takeFocus = focusPending && index == state.currentIndex,
                    onFocusTaken = { focusPending = false },
                    onClick = { onSelectChannel(index) },
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    BasicLabel(
        text = text.uppercase(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 10.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = 12.dp, bottom = 5.dp),
    )
}

@Composable
private fun ProgrammeCard(
    programme: Programme?,
    now: Instant,
    zone: ZoneId,
    showProgress: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(scheme.surfaceVariant)
            .padding(10.dp),
    ) {
        if (programme == null) {
            BasicLabel("No guide data", scheme.onSurfaceVariant, 13.sp)
            return@Column
        }
        BasicLabel(programme.title, scheme.onSurface, 13.sp, FontWeight.SemiBold, maxLines = 2)
        EpisodeLine(programme.isNew, programme.episodeLine, scheme.onSurface, 11.sp, Modifier.padding(vertical = 2.dp))
        BasicLabel(programme.timeRange(zone), scheme.onSurfaceVariant, 11.sp)
        programme.description?.let {
            BasicLabel(it, scheme.onSurfaceVariant, 11.sp, maxLines = 2)
        }
        if (showProgress) {
            Spacer(Modifier.height(7.dp))
            ProgressBar(programmeProgress(programme, now))
        }
    }
}

@Composable
private fun ProgressBar(fraction: Float) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(scheme.onSurface.copy(alpha = 0.14f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .background(scheme.primary),
        )
    }
}

@Composable
private fun ZapRow(
    channel: Channel,
    selected: Boolean,
    nowNext: NowNext?,
    now: Instant,
    takeFocus: Boolean,
    onFocusTaken: () -> Unit,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(9.dp)
    val focus = remember { FocusRequester() }
    LaunchedEffect(takeFocus) {
        if (takeFocus) {
            runCatching { focus.requestFocus() }
            onFocusTaken()
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) scheme.primary.copy(alpha = 0.16f) else Color.Transparent)
            .border(1.dp, if (selected) scheme.primary else Color.Transparent, shape)
            .focusRing(shape)
            .focusRequester(focus)
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelBadge(channel)
        Spacer(Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            BasicLabel(channel.name, scheme.onSurface, 13.sp, maxLines = 1)
            val nowTitle = resolveNowNext(nowNext, now)?.now
                ?.let { p -> listOfNotNull(p.title, episodeTeaser(p.isNew, p.episodeLine)).joinToString(" · ") }
                ?: "No guide data"
            BasicLabel(
                "CH ${channel.number ?: "—"} · ${portalLabel(channel)} · $nowTitle",
                scheme.onSurfaceVariant,
                11.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ChannelBadge(channel: Channel) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(scheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        BasicLabel(initials(channel.name), scheme.onSurfaceVariant, 12.sp, FontWeight.Bold)
    }
}

@Composable
private fun BasicLabel(
    text: String,
    color: Color,
    fontSize: TextUnit,
    fontWeight: FontWeight? = null,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(color = color, fontSize = fontSize, fontWeight = fontWeight, fontFamily = cc.selfhosters.stbproxy.ui.theme.Inter),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

private fun initials(name: String): String =
    name.split(' ')
        .filter { it.isNotBlank() }
        .map { it.first().uppercaseChar() }
        .joinToString("")
        .take(2)
