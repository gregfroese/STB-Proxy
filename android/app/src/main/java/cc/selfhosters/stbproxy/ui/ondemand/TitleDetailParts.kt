package cc.selfhosters.stbproxy.ui.ondemand

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cc.selfhosters.stbproxy.data.model.OnDemandDownloadBrief
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.data.model.OnDemandCategory
import cc.selfhosters.stbproxy.ui.common.AppChip
import cc.selfhosters.stbproxy.ui.common.focusRing
import cc.selfhosters.stbproxy.ui.picker.PickerPalette
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import cc.selfhosters.stbproxy.ui.common.Pill
import cc.selfhosters.stbproxy.ui.common.PortalTag
import cc.selfhosters.stbproxy.ui.common.ProgressBar
import cc.selfhosters.stbproxy.ui.common.artBrush
import cc.selfhosters.stbproxy.ui.common.focusLift
import cc.selfhosters.stbproxy.ui.theme.Tokens
import kotlinx.coroutines.delay


/**
 * Follows the shown title's downloads (every 15 s while one is queued or running) for
 * as long as the screen is composed and started; it stops when the screen goes away.
 */
@Composable
internal fun FollowDownloads(controller: TitleDetailController) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(controller, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { controller.watchDownloads() }
    }
}

/** What the detail's buttons and chips do. */
internal class TitleDetailActions(
    val onPlay: (PlayChoice?) -> Unit,
    val onToggleWatched: () -> Unit,
    val onRetry: () -> Unit,
    val onSeason: (String) -> Unit,
    /** A Movie's Download (or Download failed – try again). */
    val onDownload: () -> Unit,
    /** A Series' "Download Season N" for the shown Season. */
    val onDownloadSeason: () -> Unit,
    /** A Movie's Cancel download (the viewer's own, unfinished). */
    val onCancelDownload: () -> Unit,
    /** "Remove…"'s choice for the title; throws on failure (the dialog shows it). */
    val onRemove: suspend (OnDemandItem, RemoveAction) -> Unit,
    /** An Episode marked watched (true) or not, from a long press on its row. */
    val onMarkEpisode: (EpisodeRow, Boolean) -> Unit = { _, _ -> },
    /** The shown Season's Episodes all marked watched (true) or cleared. */
    val onMarkSeason: (Boolean) -> Unit = {},
)

/**
 * A title's detail, shared by the TV preview pane ([tv]) and the phone detail page:
 * the poster, kind and portal, title, `originalName` and facts; the Play buttons (and a
 * Movie's Download) with the inline errors under them; a Series' Season chips, "Download
 * Season N" and Episodes; then the description, genre tags (phone) and credits. [entry] goes on the main Play button (TV:
 * OK/→ on a row lands there).
 */
@Composable
internal fun TitleDetailBody(
    item: OnDemandItem,
    state: TitleDetailState,
    palette: PickerPalette,
    actions: TitleDetailActions,
    tv: Boolean,
    modifier: Modifier = Modifier,
    entry: FocusRequester? = null,
    posterWidth: Dp = 120.dp,
    /** Names for the detail's category ids (chips for those it names). */
    categories: List<OnDemandCategory> = emptyList(),
    /** A category chip: open that category; null shows no chips. */
    onCategory: ((OnDemandCategory) -> Unit)? = null,
) {
    val detail = state.detail?.takeIf { state.key == itemKey(item) }
    val shown = if (state.key == itemKey(item)) state else TitleDetailState(item = item)
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Poster(
                item.poster,
                item.name,
                posterWidth,
                palette,
                modifier = Modifier.shadow(16.dp, RoundedCornerShape(12.dp), clip = false),
            )
            Spacer(Modifier.width(20.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
                    Label(
                        if (item.isSeries) "SERIES" else "MOVIE",
                        Tokens.Accent,
                        11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    PortalTag(portalLabel(item))
                    if (item.hd == true || detail?.hd == true) {
                        Pill("HD", Modifier.padding(start = 8.dp), background = Tokens.Surface3, color = Tokens.Text1)
                    }
                }
                Label(item.name, Tokens.Text1, if (tv) 30.sp else 26.sp, fontWeight = FontWeight.ExtraBold, maxLines = 3)
                detail?.originalName?.takeIf { it.isNotBlank() && it != item.name }?.let {
                    Label(it, Tokens.Text3, 12.sp, modifier = Modifier.padding(top = 2.dp))
                }
                Label(detailFacts(item, detail), Tokens.Text2, 13.sp, modifier = Modifier.padding(top = 8.dp))
                rowProgress(item)?.let {
                    ProgressBar(it, Modifier.padding(top = 10.dp).width(180.dp))
                }
            }
        }

        shown.buttons?.let { buttons ->
            PlayActions(buttons, shown, palette, actions, tv, entry, Modifier.padding(top = 16.dp))
        }
        shown.actionError?.let { InlineError(it, palette, actions.onRetry, Modifier.padding(top = 10.dp)) }
        if (shown.movieDownload != null) {
            shown.downloadError?.let { InlineError(it, palette, null, Modifier.padding(top = 10.dp)) }
        }

        val description = detail?.description?.takeIf { it.isNotBlank() }
        val series = detail != null && detail.isSeries && detail.seasons.isNotEmpty()
        if (series && description != null) {
            // A Series' synopsis leads its Episodes (clamped, with More), not a long scroll below them.
            Synopsis(description, Modifier.padding(top = 18.dp))
        }
        if (series) {
            SeasonsAndEpisodes(shown, palette, actions, Modifier.padding(top = 18.dp))
        }

        if (!series && description != null) {
            Label(description, Tokens.Text2, 14.sp, modifier = Modifier.padding(top = 18.dp))
        }
        if (!tv) detail?.genres?.let { GenreTags(it, palette, Modifier.padding(top = 10.dp)) }
        if (onCategory != null && detail != null) {
            val chips = categoryChips(detail.categories, categories)
            if (chips.isNotEmpty()) CategoryChips(chips, onCategory, Modifier.padding(top = 14.dp))
        }
        detail?.let { credits(it) }?.forEach { (label, value) ->
            Row(modifier = Modifier.padding(top = 6.dp)) {
                Label(label, Tokens.Text3, 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(76.dp))
                Label(value, Tokens.Text2, 12.sp)
            }
        }
    }
}

/** Opens the title's "Remove…" choices. */
internal const val REMOVE_LABEL = "Remove…"

/**
 * The Play buttons: a white Play/Resume pill, then round icon buttons with captions
 * (Start over, Mark watched, Download / Cancel download, Remove…). TV keeps them on
 * one row; the phone puts Play full width above them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayActions(
    buttons: PlayButtons,
    state: TitleDetailState,
    palette: PickerPalette,
    actions: TitleDetailActions,
    tv: Boolean,
    entry: FocusRequester?,
    modifier: Modifier = Modifier,
) {
    val primary = @Composable { m: Modifier ->
        ActionButton(
            label = buttons.primary.label,
            primary = true,
            enabled = buttons.primary.choice != null,
            busy = state.busy,
            palette = palette,
            onClick = { actions.onPlay(buttons.primary.choice) },
            modifier = m.then(if (entry != null) Modifier.focusRequester(entry) else Modifier),
            icon = Icons.Filled.PlayArrow,
        )
    }
    val secondary = @Composable {
        buttons.startOver?.let {
            RoundAction(Icons.Filled.Refresh, it.label, enabled = true, busy = false, onClick = { actions.onPlay(it.choice) })
        }
        buttons.watchedToggle?.let {
            val watched = it == watchedToggleText(true)
            RoundAction(
                if (watched) Icons.Filled.CheckCircle else Icons.Filled.Check,
                if (watched) "Watched" else it,
                enabled = true,
                busy = false,
                onClick = actions.onToggleWatched,
                color = if (watched) Tokens.Ok else null,
            )
        }
    }
    val removable = state.removeActions
    var removing by remember { mutableStateOf(false) }
    val remove = @Composable {
        if (removable.isNotEmpty()) {
            RoundAction(Icons.Filled.Delete, "Remove", enabled = true, busy = false, onClick = { removing = true })
        }
    }
    val item = state.item
    if (removing && item != null && removable.isNotEmpty()) {
        RemoveTitleDialog(
            item = item,
            actions = removable,
            palette = palette,
            onRemove = { action -> actions.onRemove(item, action) },
            onDismiss = { removing = false },
        )
    }
    val download = state.movieDownload
    val downloadFocus = remember { FocusRequester() }
    val downloads = @Composable {
        download?.let {
            val done = state.detail?.download?.status == OnDemandDownloadBrief.DONE
            RoundAction(
                if (done) Icons.Filled.CheckCircle else DownloadIcon,
                it.label,
                enabled = it.canStart,
                busy = state.downloadBusy,
                onClick = actions.onDownload,
                modifier = Modifier.focusRequester(downloadFocus),
                color = if (done) Tokens.Ok else null,
            )
        }
        if (download != null && state.canCancelMovieDownload) {
            RoundAction(Icons.Filled.Close, CANCEL_DOWNLOAD, enabled = !state.downloadBusy, busy = false, onClick = {
                // TV: Cancel download goes away once it works; keep focus on the Download button.
                runCatching { downloadFocus.requestFocus() }
                actions.onCancelDownload()
            })
        }
    }
    val note = @Composable { m: Modifier ->
        buttons.note?.let { Label(it, Tokens.Text3, 12.sp, maxLines = 2, modifier = m) }
    }
    if (tv) {
        Column(modifier = modifier) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.Top,
            ) {
                primary(Modifier.padding(top = 2.dp))
                secondary()
                downloads()
                remove()
            }
            note(Modifier.padding(top = 4.dp))
        }
    } else {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            primary(Modifier.fillMaxWidth())
            note(Modifier)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                secondary()
                downloads()
                remove()
            }
        }
    }
}

@Composable
private fun ActionButton(
    label: String,
    primary: Boolean,
    enabled: Boolean,
    busy: Boolean,
    palette: PickerPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color? = null,
    icon: ImageVector? = null,
) {
    val shape = CircleShape
    val fg = color ?: if (primary) Color(0xFF0A0A0A) else Tokens.Text1
    Box(
        modifier = modifier
            .focusLift(shape, scale = 1.05f)
            .clip(shape)
            .background(if (primary) Tokens.Text1 else Tokens.GlassStrong)
            // Stays focusable while it can't start yet, so TV focus has somewhere to land.
            .clickable(onClick = { if (enabled && !busy) onClick() })
            .heightIn(min = 46.dp)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = fg)
                Spacer(Modifier.width(10.dp))
            } else if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg.copy(alpha = if (enabled) 1f else 0.5f), modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
            }
            Label(
                // The icon stands in for a leading "▶" in the label.
                if (icon != null) label.removePrefix("▶").trimStart() else label,
                fg.copy(alpha = if (enabled) 1f else 0.5f),
                15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/** A round icon button with its caption underneath (Prime / Netflix style). */
@Composable
private fun RoundAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color? = null,
) {
    val tint = (color ?: Tokens.Text1).copy(alpha = if (enabled) 1f else 0.45f)
    Column(Modifier.width(76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = modifier
                .size(48.dp)
                .focusLift(CircleShape, scale = 1.1f)
                .clip(CircleShape)
                .background(Tokens.GlassStrong)
                .border(1.dp, Tokens.Line2, CircleShape)
                // Stays focusable while it can't start yet, so TV focus has somewhere to land.
                .clickable(onClickLabel = label, onClick = { if (enabled && !busy) onClick() }),
            contentAlignment = Alignment.Center,
        ) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Tokens.Text1)
            } else {
                Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
            }
        }
        Text(
            label,
            color = color ?: Tokens.Text2,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** The error under Play (or under the Episodes), with Try again when [onRetry] is set. */
@Composable
internal fun InlineError(text: String, palette: PickerPalette, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Label(text, MaterialTheme.colorScheme.error, 13.sp)
        onRetry?.let { ActionButton("Try again", false, true, false, palette, it) }
    }
}

/**
 * Season tabs (opening on Up next's Season), "Download Season N" when downloads are
 * on, then the chosen Season's Episodes.
 */
@Composable
private fun SeasonsAndEpisodes(
    state: TitleDetailState,
    palette: PickerPalette,
    actions: TitleDetailActions,
    modifier: Modifier = Modifier,
) {
    val seasons = state.detail?.seasons.orEmpty()
    // TV: Down from any tab lands on "Download Season N" (a tab far right has it out of line).
    val seasonDownloadFocus = remember { FocusRequester() }
    val hasSeasonDownload = state.seasonDownload != null
    // The Episode a long press is marking (its dialog's open).
    var marking by remember { mutableStateOf<EpisodeRow?>(null) }
    // Where focus goes back to once that dialog closes (else it falls to the top of the page).
    val rowFocus = remember { mutableMapOf<String, FocusRequester>() }
    var refocus by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(refocus, marking, state.busy) {
        val id = refocus ?: return@LaunchedEffect
        if (marking != null || state.busy) return@LaunchedEffect
        // After the dialog's window has gone: closing it hands this window its focus back.
        delay(DIALOG_REFOCUS_DELAY_MS)
        runCatching { rowFocus[id]?.requestFocus() }
        refocus = null
    }
    Column(modifier = modifier) {
        Label("Episodes", Tokens.Text1, 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind { drawRect(Tokens.Line, Offset(0f, size.height - 1f), Size(size.width, 1f)) },
            contentPadding = PaddingValues(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(seasons, key = { it.id }) { season ->
                val selected = season.id == state.seasonId
                var focused by remember { mutableStateOf(false) }
                Column(
                    modifier = Modifier
                        .focusProperties { if (hasSeasonDownload) down = seasonDownloadFocus }
                        .onFocusChanged { focused = it.isFocused }
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (focused) Tokens.Text1 else Color.Transparent)
                        .clickable { actions.onSeason(season.id) }
                        .padding(start = 12.dp, end = 12.dp, top = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Label(
                        seasonTabLabel(season, seasons.indexOf(season)),
                        when {
                            focused -> Color(0xFF0A0A0A)
                            selected -> Tokens.Text1
                            else -> Tokens.Text3
                        },
                        15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Box(
                        Modifier
                            .padding(top = 6.dp)
                            .size(width = 28.dp, height = 3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (selected) Tokens.Accent else Color.Transparent),
                    )
                }
            }
        }
        state.seasonDownload?.let { button ->
            ActionButton(
                button.label,
                primary = false,
                enabled = button.canStart,
                busy = state.downloadBusy,
                palette = palette,
                onClick = actions.onDownloadSeason,
                modifier = Modifier
                    .padding(top = 12.dp)
                    .focusRequester(seasonDownloadFocus),
                color = if (button.label == SEASON_DOWNLOADED) Tokens.Ok else null,
                icon = if (button.label == SEASON_DOWNLOADED) Icons.Filled.CheckCircle else DownloadIcon,
            )
            state.downloadError?.let { InlineError(it, palette, null, Modifier.padding(top = 10.dp)) }
        }
        val rows = state.episodeRows
        when {
            state.episodesError != null && rows == null ->
                InlineError(state.episodesError, palette, actions.onRetry, Modifier.padding(top = 10.dp))
            rows == null -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator(modifier = Modifier.size(24.dp)) }
            rows.isEmpty() -> Label("No Episodes", Tokens.Text3, 13.sp, modifier = Modifier.padding(top = 10.dp))
            else -> Column(
                modifier = Modifier.padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                rows.forEach { row ->
                    EpisodeRowView(
                        row,
                        state.item?.name.orEmpty(),
                        onLongClick = { marking = row },
                        modifier = Modifier.focusRequester(rowFocus.getOrPut(row.id) { FocusRequester() }),
                    ) { actions.onPlay(row.choice) }
                }
            }
        }
        if (rows != null && rows.isNotEmpty()) {
            // Also as a button, for remotes whose OK has no long press.
            val allWatched = seasonAllWatched(state.season?.let { state.episodes[it.id] })
            Label(
                seasonMarkLabel(allWatched),
                Tokens.Text3,
                13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier
                    .padding(top = 10.dp)
                    .focusLift(RoundedCornerShape(8.dp))
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !state.busy) { actions.onMarkSeason(!allWatched) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
    marking?.let { row ->
        EpisodeMarkDialog(
            row = row,
            seasonWatched = seasonAllWatched(state.season?.let { state.episodes[it.id] }),
            palette = palette,
            onMarkEpisode = { watched -> actions.onMarkEpisode(row, watched) },
            onMarkSeason = actions.onMarkSeason,
            onDismiss = {
                refocus = row.id
                marking = null
            },
        )
    }
}

/** A Series' synopsis: three lines, then "More" opens the rest (and "Less" folds it). */
@Composable
private fun Synopsis(text: String, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    var overflows by remember(text) { mutableStateOf(false) }
    Column(modifier = modifier) {
        Text(
            text,
            color = Tokens.Text2,
            fontSize = 14.sp,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
        )
        if (overflows || expanded) {
            Label(
                if (expanded) "Less" else "More",
                Tokens.Text1,
                13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .focusLift(RoundedCornerShape(8.dp))
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

/**
 * One Episode: a 16:9 tile with its number (and progress), the name,
 * "✓ Watched" / "mm:ss in", its download status ("Downloading 42%") and the Up next badge.
 */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun EpisodeRowView(
    row: EpisodeRow,
    seriesName: String,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(
                when {
                    focused -> Tokens.Surface3
                    row.upNext -> Tokens.Accent.copy(alpha = 0.10f)
                    else -> Color.Transparent
                },
            )
            .border(if (focused) 2.dp else 0.dp, if (focused) Color.White else Color.Transparent, shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 112.dp, height = 63.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(artBrush(seriesName + row.number)),
            contentAlignment = Alignment.Center,
        ) {
            if (focused) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Tokens.Text1, modifier = Modifier.size(28.dp))
            } else {
                Label(row.number, Tokens.Text1.copy(alpha = 0.85f), 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            }
            row.progress?.let {
                ProgressBar(
                    it,
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Label(row.name, Tokens.Text1, 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (row.status != null || row.download != null) {
                Row(modifier = Modifier.padding(top = 3.dp)) {
                    row.status?.let { Label(it, if (row.watched) Tokens.Ok else Tokens.Text3, 12.sp, maxLines = 1) }
                    row.download?.let {
                        Label(if (row.status != null) " · $it" else it, Tokens.Text3, 12.sp, maxLines = 1)
                    }
                }
            }
        }
        if (row.upNext) {
            Spacer(Modifier.width(8.dp))
            Pill("Up next", background = Tokens.Accent, color = Tokens.AccentInk)
        }
    }
}

/** The title's On Demand categories as chips: choosing one opens that category's titles. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryChips(chips: List<OnDemandCategory>, onCategory: (OnDemandCategory) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Label("In On Demand", Tokens.Text3, 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            chips.forEach { category ->
                AppChip(label = category.name, selected = false, onClick = { onCategory(category) })
            }
        }
    }
}

/** The phone's genre tags, from the portal's comma-separated genres. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GenreTags(genres: String, palette: PickerPalette, modifier: Modifier = Modifier) {
    val tags = genres.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    if (tags.isEmpty()) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        tags.forEach {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Tokens.Glass)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Label(it, Tokens.Text2, 11.sp, maxLines = 1)
            }
        }
    }
}

/** How long after the Episode menu closes before focus goes back to its row. */
private const val DIALOG_REFOCUS_DELAY_MS = 150L
