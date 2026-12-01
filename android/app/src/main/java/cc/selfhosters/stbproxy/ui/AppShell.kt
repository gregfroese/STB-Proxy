package cc.selfhosters.stbproxy.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import cc.selfhosters.stbproxy.R
import cc.selfhosters.stbproxy.ui.common.MultiviewIcon
import cc.selfhosters.stbproxy.ui.common.LiveTvIcon
import cc.selfhosters.stbproxy.ui.ondemand.DownloadIcon
import cc.selfhosters.stbproxy.ui.theme.Tokens
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.foundation.layout.navigationBarsPadding

/**
 * The app's top-level destinations. Every browse screen shows the
 * [visibleDestinations], in this order: a left rail on TV, a bottom bar on phones.
 * Multiview opens full screen (like the player) and Back returns to where you were.
 */
enum class Destination(val route: String, @StringRes val label: Int, val icon: ImageVector) {
    HOME(Routes.HOME, R.string.nav_home, Icons.Filled.Home),
    CHANNELS(Routes.PICKER, R.string.nav_channels, LiveTvIcon),
    GUIDE(Routes.GUIDE, R.string.nav_guide, Icons.Filled.DateRange),
    ON_DEMAND(Routes.ON_DEMAND, R.string.nav_on_demand, Icons.Filled.PlayArrow),
    DOWNLOADS(Routes.DOWNLOADS, R.string.nav_downloads, DownloadIcon),
    MULTIVIEW(Routes.MULTIVIEW, R.string.nav_multiview, MultiviewIcon),
    SETTINGS(Routes.SETTINGS, R.string.nav_settings, Icons.Filled.Settings),
    SEARCH(Routes.SEARCH, R.string.nav_search, Icons.Filled.Search),
    ;

    companion object {
        /** The destination a route belongs to, or null for full-screen routes (the player). */
        fun of(route: String?): Destination? = entries.firstOrNull { it.route == route }
    }
}

/**
 * The destinations the nav shows: On Demand only when the lineup offers it (ADR 0004),
 * Downloads only when [downloads] (see [cc.selfhosters.stbproxy.data.showDownloads]).
 * The TV rail opens with Search, then Home, Live TV, Guide, On Demand, Downloads,
 * Multiview and Settings. The phone bar is Home, Live TV, Guide, On Demand and Search:
 * Multiview opens from Live TV's header (and the player), Downloads from On Demand's,
 * Settings from Home's gear.
 */
fun visibleDestinations(onDemand: Boolean, tv: Boolean, downloads: Boolean = false): List<Destination> {
    val order = if (tv) {
        listOf(
            Destination.SEARCH, Destination.HOME, Destination.CHANNELS, Destination.GUIDE, Destination.ON_DEMAND,
            Destination.DOWNLOADS, Destination.MULTIVIEW, Destination.SETTINGS,
        )
    } else {
        listOf(Destination.HOME, Destination.CHANNELS, Destination.GUIDE, Destination.ON_DEMAND, Destination.SEARCH)
    }
    return order.filter {
        (it != Destination.ON_DEMAND || onDemand) && (it != Destination.DOWNLOADS || (downloads && onDemand))
    }
}

/**
 * Opens the Downloads screen, where a screen offers it (the phone's On Demand header);
 * null when Downloads isn't offered, or on TV (the rail has it).
 */
val LocalOpenDownloads = compositionLocalOf<(() -> Unit)?> { null }

/** True when [route] is one of On Demand's screens and On Demand has gone: back to Channels. */
fun leavesOnDemand(route: String?, onDemand: Boolean): Boolean =
    !onDemand && route != null && Routes.isOnDemand(route)

/**
 * The TV nav rail, for screens that send focus to it (Back from Live TV's and On Demand's rows).
 * Requesting focus lands on the current destination. Null on phones.
 */
val LocalNavRail = staticCompositionLocalOf<FocusRequester?> { null }

private val RailCollapsed = 76.dp
private val RailExpanded = 232.dp

/**
 * TV shell: a slim icon rail on the left that widens to show labels while it has
 * focus (the usual Google TV pattern), overlaying the screen beside it. Press Left
 * from a screen's leftmost item to reach it; entering always lands on the current
 * destination.
 */
@Composable
fun TvShell(
    current: Destination?,
    destinations: List<Destination>,
    showRail: Boolean,
    onSelect: (Destination) -> Unit,
    content: @Composable () -> Unit,
) {
    val railFocus = remember { FocusRequester() }
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = if (showRail) RailCollapsed else 0.dp),
        ) {
            CompositionLocalProvider(LocalNavRail provides railFocus.takeIf { showRail }) {
                content()
            }
        }
        if (showRail) {
            TvNavRail(
                current = current,
                destinations = destinations,
                onSelect = onSelect,
                modifier = Modifier
                    .zIndex(1f)
                    .focusRequester(railFocus),
            )
        }
    }
}

@Composable
private fun TvNavRail(
    current: Destination?,
    destinations: List<Destination>,
    onSelect: (Destination) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val width by animateDpAsState(if (expanded) RailExpanded else RailCollapsed, label = "rail")
    val requesters = remember { Destination.entries.associateWith { FocusRequester() } }
    val background = if (expanded) {
        Brush.horizontalGradient(0f to Tokens.Bg, 0.7f to Tokens.Bg.copy(alpha = 0.97f), 1f to Tokens.Bg.copy(alpha = 0.85f))
    } else {
        Brush.horizontalGradient(0f to Tokens.Bg, 1f to Tokens.Bg.copy(alpha = 0.9f))
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(width)
            .background(background)
            .onFocusChanged { expanded = it.hasFocus }
            .focusProperties {
                onEnter = { current?.takeIf { it in destinations }?.let { requesters.getValue(it).requestFocus() } }
            }
            .focusGroup()
            .padding(horizontal = 14.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        destinations.forEach { destination ->
            RailItem(
                destination = destination,
                selected = destination == current,
                expanded = expanded,
                modifier = Modifier.focusRequester(requesters.getValue(destination)),
                onClick = { onSelect(destination) },
            )
        }
    }
}

@Composable
private fun RailItem(
    destination: Destination,
    selected: Boolean,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val label = stringResource(destination.label)
    val shape = RoundedCornerShape(50)
    val tint = when {
        focused -> Color.Black
        selected -> Tokens.Text1
        else -> Tokens.Text3
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(shape)
            .background(if (focused) Tokens.Text1 else Color.Transparent)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.BottomCenter) {
            Icon(destination.icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
            if (selected && !focused && !expanded) {
                Box(
                    Modifier
                        .padding(top = 30.dp)
                        .size(width = 14.dp, height = 3.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Tokens.Accent),
                )
            }
        }
        AnimatedVisibility(visible = expanded, enter = fadeIn(), exit = fadeOut()) {
            Text(
                text = label,
                color = tint,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = 18.dp),
            )
        }
    }
}

/** Phone bottom navigation, shown on the browse screens: frosted, white when selected. */
@Composable
fun PhoneNavBar(
    current: Destination?,
    destinations: List<Destination>,
    onSelect: (Destination) -> Unit,
) {
    Column {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Tokens.Line))
        NavigationBar(containerColor = Tokens.Bg.copy(alpha = 0.96f), tonalElevation = 0.dp) {
            destinations.forEach { destination ->
                NavigationBarItem(
                    selected = destination == current,
                    onClick = { onSelect(destination) },
                    icon = { Icon(destination.icon, contentDescription = null) },
                    label = { Text(stringResource(destination.label), maxLines = 1, fontWeight = FontWeight.SemiBold) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Tokens.Text1,
                        selectedTextColor = Tokens.Text1,
                        indicatorColor = Tokens.Glass,
                        unselectedIconColor = Tokens.Text3,
                        unselectedTextColor = Tokens.Text3,
                    ),
                )
            }
        }
    }
}
