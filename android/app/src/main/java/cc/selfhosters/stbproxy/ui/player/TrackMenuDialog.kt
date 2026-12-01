package cc.selfhosters.stbproxy.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.theme.Tokens

/**
 * The Audio / Subtitles / Quality menu: a panel at the side of the picture (TV) or over
 * it (phone), one section per [TrackMenu], the current choice ticked. It opens with focus
 * on [focusKind]'s current entry (the remote's audio or captions key), else the first
 * section's. Choosing an entry applies it and closes the menu; Back closes it too.
 */
@Composable
fun TrackMenuDialog(
    menus: List<TrackMenu>,
    focusKind: TrackKind?,
    onChoose: (TrackChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    val tv = isTvDevice()
    val first = remember { FocusRequester() }
    val target = menus.firstOrNull { it.kind == focusKind } ?: menus.firstOrNull()
    val focusEntry = target?.entries?.firstOrNull { it.selected } ?: target?.entries?.firstOrNull()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Keep the picture visible behind the menu.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0.3f) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                .safeDrawingPadding()
                .padding(if (tv) 28.dp else 12.dp),
            contentAlignment = if (tv) Alignment.CenterEnd else Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = if (tv) 380.dp else 420.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Tokens.Surface2)
                    .border(1.dp, Tokens.Line2, RoundedCornerShape(18.dp))
                    // Taps on the panel itself don't close it.
                    .pointerInput(Unit) { detectTapGestures { } }
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 12.dp),
            ) {
                menus.forEachIndexed { index, menu ->
                    Text(
                        menu.title,
                        color = Tokens.Text3,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = if (index == 0) 4.dp else 14.dp, bottom = 4.dp),
                    )
                    menu.entries.forEach { entry ->
                        EntryRow(
                            entry = entry,
                            focusRequester = if (menu === target && entry === focusEntry) first else null,
                            onClick = { onChoose(entry.choice) },
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun EntryRow(entry: MenuEntry, focusRequester: FocusRequester?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val ink = if (focused) Color(0xFF0A0A0A) else Tokens.Text1
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) Tokens.Text1 else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
            if (entry.selected) {
                Icon(Icons.Filled.Check, contentDescription = "Chosen", tint = if (focused) ink else Tokens.Accent, modifier = Modifier.size(18.dp))
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                entry.label,
                color = ink,
                fontSize = 15.sp,
                fontWeight = if (entry.selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            entry.detail?.let {
                Text(it, color = if (focused) Color(0xFF333333) else Tokens.Text3, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(4.dp))
    }
}
