package cc.selfhosters.stbproxy.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.theme.Tokens

/**
 * The Tuner availability a screen shows (see [TunerAware]); null where the screen doesn't
 * poll it, so its cards carry no Tuner marks.
 */
val LocalTunerMarks = compositionLocalOf<TunerMarks?> { null }

/**
 * Wraps a screen that shows Tuner availability: polls `GET /api/tuners` while it is on
 * screen ([cc.selfhosters.stbproxy.data.TunerAvailability.keepFresh]) and hands the
 * result to its cards and header through [LocalTunerMarks].
 */
@Composable
fun TunerAware(content: @Composable () -> Unit) {
    val tuners = LocalAppContainer.current.tunerAvailability
    val status by tuners.status.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(tuners, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { tuners.keepFresh() }
    }
    CompositionLocalProvider(LocalTunerMarks provides TunerMarks(status), content = content)
}

/** [content] with the channels in [here] (e.g. Multiview's Tiles) counted as playing on this screen. */
@Composable
fun PlayingHere(here: Set<String>, content: @Composable () -> Unit) {
    val marks = LocalTunerMarks.current
    if (marks == null) {
        content()
    } else {
        CompositionLocalProvider(LocalTunerMarks provides marks.copy(here = here), content = content)
    }
}

/** A card's Tuner mark: a small dot and its words, blue for the viewer's own, amber for a full portal. */
@Composable
fun TunerMarkLabel(mark: TunerMark, modifier: Modifier = Modifier) {
    val color = when (mark) {
        TunerMark.Mine -> Tokens.Accent
        is TunerMark.PortalFull -> TunerFullInk
    }
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(
            mark.text,
            color = color,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "2 of 4 tuners free", quiet, for a screen's header; nothing when unknown. */
@Composable
fun TunersFreeLine(modifier: Modifier = Modifier) {
    val text = tunersFreeText(LocalTunerMarks.current?.status) ?: return
    Text(text, color = Tokens.Text3, fontSize = 12.sp, maxLines = 1, modifier = modifier)
}

/** The all-busy [NoticeBanner], when every Tuner is in use. */
@Composable
fun AllTunersBusyBanner(modifier: Modifier = Modifier) {
    val notice = allTunersBusyNotice(LocalTunerMarks.current?.status) ?: return
    NoticeBanner(notice, modifier)
}

private val TunerFullInk = Color(0xFFFFE08A)
