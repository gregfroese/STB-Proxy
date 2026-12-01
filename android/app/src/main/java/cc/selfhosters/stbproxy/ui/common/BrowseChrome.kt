package cc.selfhosters.stbproxy.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cc.selfhosters.stbproxy.ui.theme.Tokens
import kotlinx.coroutines.delay

/*
 * The browse screens' chrome (Live TV, On Demand, Guide; `.scratch/ui-filters-prototype`,
 * variant A): a title line with a Filter control, one row of tabs, and the Filter itself —
 * a bottom sheet on phones, a panel from the right on TV. Phone sizes are the
 * prototype's; TV ones are its 1920 px frame halved.
 */

private val Ink = Color(0xFF0A0A0A)

/**
 * TV focus for one browse screen's chrome: [tabs] lands on the selected tab (Up from the
 * content, or a screen parking focus while it swaps the content), [filter] is the Filter
 * button, which sits right of the last tab in the focus order.
 */
@Stable
class BrowseFocus {
    val tabs = FocusRequester()
    val filter = FocusRequester()

    /** The selected tab and the last one (the Filter's Left), as the row last drew them. */
    internal var selectedTab: FocusRequester? = null
    internal var lastTab: FocusRequester? = null

    /** Focus is on the tab row. */
    var tabsFocused by mutableStateOf(false)
        internal set

    /** Focus is being put on a tab by code (not the D-pad), so it doesn't switch tabs. */
    internal var placing = false

    /**
     * Tries for a moment to put focus on the selected tab; true once it is there. Waits a
     * moment first so a tab chosen just now (from More, by Back) has been drawn as selected.
     */
    suspend fun focusTabs(): Boolean {
        placing = true
        try {
            repeat(20) {
                delay(25)
                runCatching { (selectedTab ?: tabs).requestFocus() }
                if (tabsFocused) return true
            }
            return false
        } finally {
            placing = false
        }
    }

    /** Tries for a moment to put focus back on the Filter button (after its panel closes). */
    suspend fun focusFilter() {
        repeat(10) {
            delay(50)
            if (runCatching { filter.requestFocus() }.isSuccess) return
        }
    }
}

@Composable
fun rememberBrowseFocus(): BrowseFocus = remember { BrowseFocus() }

/**
 * The title line. Phone: the title large, then [phoneActions] and the Filter's tune icon.
 * TV: the title, the muted [meta] ("45 channels"), then [tvActions] and the Filter pill.
 * [filterChanged] puts the accent dot on the Filter control.
 */
@Composable
fun BrowseHeader(
    title: String,
    meta: String?,
    filterChanged: Boolean,
    onFilter: () -> Unit,
    focus: BrowseFocus,
    modifier: Modifier = Modifier,
    showFilter: Boolean = true,
    phoneActions: @Composable RowScope.() -> Unit = {},
    tvActions: @Composable RowScope.() -> Unit = {},
) {
    val tv = isTvDevice()
    val sizes = designSizes()
    if (!tv) {
        Row(
            modifier = modifier.fillMaxWidth().padding(start = sizes.gutter, end = 8.dp, top = 8.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                color = Tokens.Text1,
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            phoneActions()
            if (showFilter) HeaderIcon(TuneIcon, "Filter", onFilter, dot = filterChanged)
        }
        return
    }
    Row(
        modifier = modifier.fillMaxWidth().padding(start = sizes.gutter, end = sizes.gutter, top = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, color = Tokens.Text1, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp, maxLines = 1)
        meta?.let {
            Text(
                it,
                color = Tokens.Text3,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp).weight(1f, fill = false),
            )
        }
        Spacer(Modifier.weight(1f))
        tvActions()
        if (showFilter) {
            TvPill(
                "Filter",
                onClick = onFilter,
                icon = TuneIcon,
                dot = filterChanged,
                modifier = Modifier
                    .focusRequester(focus.filter)
                    .focusProperties {
                        focus.lastTab?.let { left = it }
                        focus.selectedTab?.let { down = it }
                    },
            )
        }
    }
}

/** A phone title-line icon (40 dp touch target), with the Filter's accent [dot]. */
@Composable
fun HeaderIcon(icon: ImageVector, description: String, onClick: () -> Unit, dot: Boolean = false) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = Tokens.Text1, modifier = Modifier.size(22.dp))
        if (dot) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 9.dp, end = 9.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(Tokens.Bg)
                    .padding(1.dp)
                    .clip(CircleShape)
                    .background(Tokens.Accent),
            )
        }
    }
}

/** A TV pill button on the title line (Filter, Clear): translucent, white while focused. */
@Composable
fun TvPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    dot: Boolean = false,
    trailing: ImageVector? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val fg = if (focused) Ink else Tokens.Text1
    Row(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(CircleShape)
            .background(if (focused) Tokens.Text1 else Tokens.Glass)
            .clickable(onClick = onClick)
            .height(30.dp)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon?.let { Icon(it, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp)) }
        Text(text, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        trailing?.let { Icon(it, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp)) }
        if (dot) Box(Modifier.size(6.dp).clip(CircleShape).background(Tokens.Accent))
    }
}

/**
 * The tab row. Phone: compact chips in a horizontal scroll (white when selected). TV:
 * text tabs (bold with an underline when selected, a white pill while focused) that switch
 * once focus rests on one for [TAB_SWITCH_DELAY_MS], or at once on OK; Up from the content
 * lands on the selected tab, and Right from the last tab reaches the Filter. [leading] is
 * a control before the tabs (the Guide's time); the More tab ([TabStrip.more]) opens [onMore].
 */
@Composable
fun BrowseTabRow(
    strip: TabStrip,
    selected: String,
    onSelect: (String) -> Unit,
    onMore: () -> Unit,
    focus: BrowseFocus,
    modifier: Modifier = Modifier,
    leading: BrowseTab? = null,
    onLeading: () -> Unit = {},
    starred: String? = null,
) {
    val tv = isTvDevice()
    val sizes = designSizes()
    val select by rememberUpdatedState(onSelect)
    val current by rememberUpdatedState(selected)
    val keys = listOfNotNull(leading?.key) + strip.tabs.map { it.key } + listOfNotNull(MORE_TAB.takeIf { strip.more.isNotEmpty() })
    val requesters = remember(keys) { keys.associateWith { FocusRequester() } }
    val selectedKey = if (strip.moreSelected) MORE_TAB else selected
    focus.selectedTab = requesters[selectedKey] ?: requesters[keys.firstOrNull()]
    focus.lastTab = requesters[keys.lastOrNull()]

    if (!tv) {
        // A tab chosen elsewhere (Back to All, a See all, More) is brought into view.
        val scroll = rememberScrollState()
        LaunchedEffect(selectedKey) {
            val index = keys.indexOf(selectedKey)
            when {
                selectedKey == MORE_TAB -> scroll.animateScrollTo(scroll.maxValue)
                index in 0..2 -> scroll.animateScrollTo(0)
            }
        }
        Row(
            modifier = modifier
                .fillMaxWidth()
                .horizontalScroll(scroll)
                .padding(horizontal = sizes.gutter),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading?.let { PhoneTabChip(it.label, selected = false, chevron = true, control = true, onClick = onLeading) }
            strip.tabs.forEach { tab ->
                PhoneTabChip(tab.label, tab.key == selected, star = tab.key == starred, onClick = { onSelect(tab.key) })
            }
            if (strip.more.isNotEmpty()) PhoneTabChip(strip.moreLabel, strip.moreSelected, chevron = true, onClick = onMore)
        }
        return
    }

    // A tab focus rests on becomes the selected one, after a moment (not while passing over it).
    var pending by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pending) {
        val key = pending ?: return@LaunchedEffect
        delay(TAB_SWITCH_DELAY_MS)
        if (key != current) select(key)
        pending = null
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focus.tabs)
            // Up from the content (or Right from the nav rail) lands on the selected tab; Left
            // from the Filter keeps its own target, the last tab.
            .focusProperties {
                onEnter = {
                    if (requestedFocusDirection != FocusDirection.Left) focus.selectedTab?.requestFocus()
                }
            }
            .onFocusChanged {
                focus.tabsFocused = it.hasFocus
                if (!it.hasFocus) pending = null
            }
            .focusGroup()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = sizes.gutter - 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val last = keys.lastOrNull()
        fun Modifier.linked(key: String): Modifier = this
            .focusRequester(requesters.getValue(key))
            .then(if (key == last) Modifier.focusProperties { right = focus.filter } else Modifier)
        leading?.let {
            TvPill(
                it.label,
                onClick = onLeading,
                icon = ClockIcon,
                trailing = Icons.Filled.KeyboardArrowDown,
                modifier = Modifier
                    .linked(it.key)
                    .padding(end = 8.dp)
                    .onFocusChanged { f -> if (f.isFocused) pending = null },
            )
        }
        strip.tabs.forEach { tab ->
            TvTab(
                tab.label,
                selected = tab.key == selected,
                onClick = {
                    pending = null
                    if (tab.key != current) select(tab.key)
                },
                onFocused = { pending = if (focus.placing) null else tab.key },
                star = tab.key == starred,
                modifier = Modifier.linked(tab.key),
            )
        }
        if (strip.more.isNotEmpty()) {
            TvTab(
                strip.moreLabel,
                selected = strip.moreSelected,
                chevron = true,
                onClick = onMore,
                onFocused = { pending = null },
                modifier = Modifier.linked(MORE_TAB),
            )
        }
    }
}

/** How long focus rests on a TV tab before it switches. */
const val TAB_SWITCH_DELAY_MS = 300L

@Composable
private fun PhoneTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    chevron: Boolean = false,
    star: Boolean = false,
    /** A control rather than a tab (the Guide's time): outlined, with a clock. */
    control: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(8.dp)
    val fg = if (selected) Ink else if (control) Tokens.Text1 else Tokens.Text2
    // A 40 dp touch target around the 32 dp chip.
    Box(
        modifier = Modifier
            .height(44.dp)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .height(32.dp)
                .clip(shape)
                .background(if (selected) Tokens.Text1 else if (control) Color.Transparent else Tokens.Surface3)
                .then(if (control) Modifier.border(1.dp, Tokens.Line2, shape) else Modifier)
                .indication(interaction, ripple())
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (star) Icon(Icons.Filled.Star, contentDescription = null, tint = Tokens.Star, modifier = Modifier.size(14.dp))
            if (control) Icon(ClockIcon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
            Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (chevron) Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun TvTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    chevron: Boolean = false,
    star: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val fg = when {
        focused -> Ink
        selected -> Tokens.Text1
        else -> Tokens.Text2
    }
    val underline = selected && !focused
    Row(
        modifier = modifier
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clip(CircleShape)
            .background(if (focused) Tokens.Text1 else Color.Transparent)
            .clickable(onClick = onClick)
            .height(30.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (star) Icon(Icons.Filled.Star, contentDescription = null, tint = Tokens.Star, modifier = Modifier.padding(end = 5.dp).size(13.dp))
        Text(
            label,
            color = fg,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.drawBehind {
                if (underline) {
                    val h = 2.dp.toPx()
                    drawRect(Tokens.Text1, Offset(0f, size.height + 2.dp.toPx()), Size(size.width, h))
                }
            },
        )
        if (chevron) Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = fg, modifier = Modifier.padding(start = 2.dp).size(16.dp))
    }
}

/** The phone's muted line under the tabs: the count, and a [trailing] text button (Downloads, Clear). */
@Composable
fun BrowseMetaLine(text: String?, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = designSizes().gutter, end = 8.dp).heightIn(min = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text.orEmpty(),
            color = Tokens.Text3,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

/** A small text button for the phone's meta line ("Downloads", "Clear"), 40 dp tall to touch. */
@Composable
fun MetaTextButton(text: String, onClick: () -> Unit, icon: ImageVector? = null) {
    Row(
        modifier = Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        icon?.let { Icon(it, contentDescription = null, tint = Tokens.Text2, modifier = Modifier.size(15.dp)) }
        Text(text, color = Tokens.Text2, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * Phone: pull-to-refresh around a browse screen's content (it has no refresh button);
 * TV: just the content (a remote can't pull; the screens refresh themselves).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseRefresh(refreshing: Boolean, onRefresh: () -> Unit, content: @Composable () -> Unit) {
    if (isTvDevice()) {
        content()
        return
    }
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) { content() }
}

// ---- the Filter: a sheet (phone) or a side panel (TV) ----

/** One choice in a [FilterSection]. */
data class FilterOption(val key: String, val label: String, val count: Int? = null)

/**
 * One group of a Filter panel ("Group channels by", "Sort by", "Portal"): its options, the
 * [selected] one, and what choosing does. A phone shows two or three short options as a
 * segmented control, more (or [list]) as a list.
 */
data class FilterSection(
    val label: String?,
    val options: List<FilterOption>,
    val selected: String?,
    val onSelect: (String) -> Unit,
    val list: Boolean = false,
)

/**
 * A Filter panel: a bottom sheet with Done on phones; on TV a panel from the right that the
 * D-pad walks (Back closes it). Choices apply at once; with [closeOnSelect] (a list to pick
 * one from: More, the Guide's time) choosing also closes it. The caller puts focus back
 * on what opened it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterPanel(
    title: String,
    sections: List<FilterSection>,
    onDismiss: () -> Unit,
    closeOnSelect: Boolean = false,
) {
    val dismiss by rememberUpdatedState(onDismiss)
    fun choose(section: FilterSection, key: String) {
        section.onSelect(key)
        if (closeOnSelect) dismiss()
    }
    if (isTvDevice()) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            val first = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                repeat(10) {
                    if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect
                    delay(30)
                }
            }
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { dismiss() } }) {
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(320.dp)
                        .background(Color(0xF715151B))
                        .pointerInput(Unit) { detectTapGestures { } }
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 32.dp),
                ) {
                    Text(title, color = Tokens.Text1, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
                    var firstPlaced = false
                    sections.forEach { section ->
                        section.label?.let { SectionLabel(it, tv = true) }
                        section.options.forEach { option ->
                            val isSelected = option.key == section.selected
                            val target = !firstPlaced && (isSelected || section.selected !in section.options.map { it.key })
                            if (target) firstPlaced = true
                            TvOptionRow(
                                option,
                                isSelected,
                                onClick = { choose(section, option.key) },
                                modifier = if (target) Modifier.focusRequester(first) else Modifier,
                            )
                        }
                    }
                }
            }
        }
        return
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Tokens.Surface1,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(Tokens.Line2),
            )
        },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                title,
                color = Tokens.Text1,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 6.dp),
            )
            sections.forEach { section ->
                val segmented = !section.list && section.options.size in 2..3 && section.options.all { it.label.length <= 18 && it.count == null }
                section.label?.let { SectionLabel(it, tv = false) }
                if (segmented) {
                    Segmented(section, onChoose = { choose(section, it) })
                } else {
                    section.options.forEach { option ->
                        PhoneOptionRow(option, option.key == section.selected) { choose(section, option.key) }
                    }
                }
            }
            if (!closeOnSelect) {
                Box(
                    Modifier
                        .padding(start = 20.dp, end = 20.dp, top = 18.dp)
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(CircleShape)
                        .background(Tokens.Text1)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Done", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, tv: Boolean) {
    Text(
        text.uppercase(),
        color = Tokens.Text3,
        fontSize = if (tv) 10.sp else 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = if (tv) 0.8.sp else 0.7.sp,
        modifier = if (tv) Modifier.padding(top = 16.dp, bottom = 6.dp) else Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 8.dp),
    )
}

@Composable
private fun Segmented(section: FilterSection, onChoose: (String) -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Tokens.Surface3)
            .padding(3.dp),
    ) {
        section.options.forEach { option ->
            val on = option.key == section.selected
            Box(
                Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (on) Tokens.Text1 else Color.Transparent)
                    .clickable { onChoose(option.key) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    option.label,
                    color = if (on) Ink else Tokens.Text2,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun PhoneOptionRow(option: FilterOption, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            option.label,
            color = if (selected) Tokens.Accent else Tokens.Text1,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        option.count?.let { Text(it.toString(), color = Tokens.Text3, fontSize = 13.sp) }
        if (selected) Icon(Icons.Filled.Check, contentDescription = "Selected", tint = Tokens.Accent, modifier = Modifier.padding(start = 8.dp).size(18.dp))
    }
}

@Composable
private fun TvOptionRow(option: FilterOption, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val fg = when {
        focused -> Ink
        selected -> Tokens.Text1
        else -> Tokens.Text2
    }
    Row(
        modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) Tokens.Text1 else Color.Transparent)
            .clickable(onClick = onClick)
            .height(36.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            option.label,
            color = fg,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        option.count?.let { Text(it.toString(), color = if (focused) Ink.copy(alpha = 0.6f) else Tokens.Text3, fontSize = 11.sp) }
        if (selected) Box(Modifier.padding(start = 10.dp).size(6.dp).clip(CircleShape).background(Tokens.Accent))
    }
}

// ---- glyphs the core icon set lacks ----

/** Two sliders: the Filter control. */
val TuneIcon: ImageVector by lazy {
    ImageVector.Builder("Tune", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.White), strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(4f, 7f); lineTo(14f, 7f)
            moveTo(18f, 7f); lineTo(20f, 7f)
            moveTo(4f, 17f); lineTo(8f, 17f)
            moveTo(12f, 17f); lineTo(20f, 17f)
            moveTo(18f, 7f); arcToRelative(2f, 2f, 0f, true, true, -4f, 0f); arcToRelative(2f, 2f, 0f, true, true, 4f, 0f)
            moveTo(12f, 17f); arcToRelative(2f, 2f, 0f, true, true, -4f, 0f); arcToRelative(2f, 2f, 0f, true, true, 4f, 0f)
        }
    }.build()
}

/** A clock face: the Guide's time control and recent searches. */
val ClockIcon: ImageVector by lazy {
    ImageVector.Builder("Clock", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.White), strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(21f, 12f); arcToRelative(9f, 9f, 0f, true, true, -18f, 0f); arcToRelative(9f, 9f, 0f, true, true, 18f, 0f)
            moveTo(12f, 7f); lineTo(12f, 12f); lineTo(15f, 14f)
        }
    }.build()
}

/** A history arrow: a recent search. */
val HistoryIcon: ImageVector by lazy {
    ImageVector.Builder("History", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.White), strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(3f, 12f); arcToRelative(9f, 9f, 0f, true, false, 3f, -6.7f); lineTo(3f, 8f)
            moveTo(3f, 3f); lineTo(3f, 8f); lineTo(8f, 8f)
            moveTo(12f, 7f); lineTo(12f, 12f); lineTo(15f, 14f)
        }
    }.build()
}
