package cc.selfhosters.stbproxy.ui.downloads

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cc.selfhosters.stbproxy.data.model.OnDemandDownload
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.common.PageHeader
import cc.selfhosters.stbproxy.ui.common.PillButton
import cc.selfhosters.stbproxy.ui.common.PortalTag
import cc.selfhosters.stbproxy.ui.common.ProgressBar
import cc.selfhosters.stbproxy.ui.common.RoundIconButton
import cc.selfhosters.stbproxy.ui.common.ShelfHeader
import cc.selfhosters.stbproxy.ui.common.TitleArt
import cc.selfhosters.stbproxy.ui.common.designSizes
import cc.selfhosters.stbproxy.ui.common.focusLift
import cc.selfhosters.stbproxy.ui.common.focusRing
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.common.rememberRemovalFocus
import cc.selfhosters.stbproxy.ui.theme.Tokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * This login's server downloads (Movies and Episodes STB-Proxy saves for Plex and
 * Jellyfin): Downloading, Waiting (and why), Failed (Try again) and Done. Cancel (while
 * unfinished) and Remove from list (once done) ask first. Selecting one opens its title
 * page. On TV focus starts on the first download (or the one last opened, coming back)
 * and Back returns to the screen it was opened from; on a phone "‹ Back" does.
 */
@Composable
fun DownloadsScreen(
    onBack: () -> Unit,
    onOpenTitle: (OnDemandItem) -> Unit,
) {
    val container = LocalAppContainer.current
    val viewModel: DownloadsViewModel = viewModel(
        factory = DownloadsViewModel.factory(container.apiClient, container.sessionController),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tv = isTvDevice()
    val sizes = designSizes()
    val context = LocalContext.current

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.keepFresh() }
    }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }

    val sections = state.sections
    val shown = sections.flatMap { it.items }
    val focus = rememberRemovalFocus()
    val headerFocus = remember { FocusRequester() }
    // The download last opened: coming Back from its title page, focus lands on it again.
    var lastOpened by rememberSaveable { mutableStateOf<String?>(null) }
    var entered by remember { mutableStateOf(false) }
    if (tv) {
        LaunchedEffect(shown.isNotEmpty()) {
            if (entered || shown.isEmpty()) return@LaunchedEffect
            entered = true
            val target = lastOpened?.takeIf { id -> shown.any { it.id == id } } ?: shown.first().id
            repeat(20) {
                if (focus.focus(target)) return@LaunchedEffect
                delay(50)
            }
        }
    }

    var confirming by remember { mutableStateOf<OnDemandDownload?>(null) }
    // After a Cancel / Remove from list (TV): focus its neighbour once the dialog has gone.
    var refocus by remember { mutableStateOf<Pair<List<String>, String>?>(null) }
    LaunchedEffect(refocus) {
        val (keys, removed) = refocus ?: return@LaunchedEffect
        delay(100)
        focus.moveOff(keys, removed, fallback = headerFocus)
        refocus = null
    }
    confirming?.let { download ->
        ConfirmRemoval(
            download = download,
            onConfirm = {
                val keys = shown.map { it.id }
                viewModel.remove(download)
                if (tv) refocus = keys to download.id
            },
            onDismiss = { confirming = null },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Bg)
            .safeDrawingPadding(),
    ) {
        if (!tv) {
            Text(
                "‹ Back",
                color = Tokens.Text2,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable(onClick = onBack)
                    .padding(horizontal = sizes.gutter, vertical = 14.dp),
            )
        }
        PageHeader(title = "Downloads", subtitle = downloadsSummary(state.items)) {
            RoundIconButton(
                Icons.Filled.Refresh,
                "Refresh",
                { viewModel.refresh(quiet = false) },
                modifier = Modifier.focusRequester(headerFocus),
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.error != null && state.items.isEmpty() -> Column(
                    Modifier.align(Alignment.Center).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(state.error.orEmpty(), color = Tokens.Text2)
                    Spacer(Modifier.height(16.dp))
                    PillButton("Try again", onClick = { viewModel.refresh(quiet = false) }, primary = true)
                }
                shown.isEmpty() -> Text(
                    emptyDownloadsText(state.canDownload),
                    color = Tokens.Text3,
                    fontSize = 14.sp,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    sections.forEach { group ->
                        item(key = "section:${group.section.name}") {
                            ShelfHeader(
                                "${group.section.title} · ${group.items.size}",
                                Modifier.padding(top = 12.dp),
                            )
                        }
                        items(group.items, key = { it.id }) { download ->
                            DownloadRow(
                                download = download,
                                detail = downloadDetail(download, portalNameOf(download, state.portalNames)),
                                portalName = portalNameOf(download, state.portalNames),
                                retrying = download.id in state.retrying,
                                tv = tv,
                                cardModifier = Modifier.focusRequester(focus.requesterFor(download.id)),
                                onOpen = titlePageOf(download)?.let { page ->
                                    {
                                        lastOpened = download.id
                                        onOpenTitle(page)
                                    }
                                },
                                onRetry = { viewModel.retry(download) },
                                onRemove = { confirming = download },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * One download: its poster, title, portal and the line for its section (progress, why
 * it waits, the error, or size and date), with Try again (failed) and Cancel / Remove
 * from list. TV puts the buttons beside the card (Right from it); a phone under the text.
 */
@Composable
private fun DownloadRow(
    download: OnDemandDownload,
    detail: String,
    portalName: String,
    retrying: Boolean,
    tv: Boolean,
    cardModifier: Modifier,
    onOpen: (() -> Unit)?,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
) {
    val sizes = designSizes()
    val shape = RoundedCornerShape(12.dp)
    val section = sectionOf(download)
    val removal = removalOf(download)
    val buttons: @Composable () -> Unit = {
        if (canRetry(download)) {
            PillButton(if (retrying) "Asking…" else "Try again", onClick = onRetry, primary = true, enabled = !retrying)
        }
        PillButton(removal.label, onClick = onRemove)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = sizes.gutter),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = cardModifier
                .weight(1f)
                .focusLift(shape, scale = 1.02f)
                .clip(shape)
                .background(Tokens.Surface1)
                .clickable(enabled = onOpen != null, onClickLabel = "Open its page") { onOpen?.invoke() }
                .padding(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TitleArt(
                    download.poster,
                    download.title,
                    Modifier
                        .size(width = if (tv) 44.dp else 48.dp, height = if (tv) 66.dp else 72.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    showName = false,
                )
                Spacer(Modifier.size(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        download.title.ifBlank { "Untitled" },
                        color = Tokens.Text1,
                        fontSize = sizes.cardTitle,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    PortalTag(portalName, Modifier.padding(top = 4.dp))
                    Text(
                        detail,
                        color = if (section == DownloadSection.FAILED) FailedInk else Tokens.Text3,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    if (section == DownloadSection.DOWNLOADING || (section == DownloadSection.WAITING && download.progress > 0)) {
                        ProgressBar(
                            download.progress / 100f,
                            Modifier.padding(top = 8.dp),
                            color = if (section == DownloadSection.DOWNLOADING) Tokens.Accent else Tokens.Text3,
                        )
                    }
                }
            }
            if (!tv) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) { buttons() }
            }
        }
        if (tv) buttons()
    }
}

/** "Cancel this download?" / "Remove it from your list?": the choice, or back. */
@Composable
private fun ConfirmRemoval(
    download: OnDemandDownload,
    onConfirm: suspend () -> Unit,
    onDismiss: () -> Unit,
) {
    val removal = removalOf(download)
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .background(Tokens.Surface2, RoundedCornerShape(16.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(removal.confirmTitle, color = Tokens.Text1, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(download.title, color = Tokens.Text2, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(removal.confirmText, color = Tokens.Text3, fontSize = 12.sp)
            Button(
                onClick = {
                    if (busy) return@Button
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            onConfirm()
                            onDismiss()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = removeErrorText(e)
                        } finally {
                            busy = false
                        }
                    }
                },
                colors = if (removal == DownloadRemoval.CANCEL) {
                    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(first)
                    .focusRing(),
            ) { Text(if (busy) "Working…" else removal.confirmButton) }
            OutlinedButton(
                onClick = { if (!busy) onDismiss() },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRing(),
            ) { Text("Keep it") }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        }
    }
}

private val FailedInk = Color(0xFFFF8A8A)
