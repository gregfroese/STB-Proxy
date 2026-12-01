package cc.selfhosters.stbproxy.ui.ondemand

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import cc.selfhosters.stbproxy.ui.common.focusRing
import cc.selfhosters.stbproxy.ui.picker.PickerPalette

/**
 * A long press on an Episode: mark it watched (or not), or the whole Season. The marks
 * go to the server one by one; the list updates as soon as they're in.
 */
@Composable
internal fun EpisodeMarkDialog(
    row: EpisodeRow,
    seasonWatched: Boolean,
    palette: PickerPalette,
    onMarkEpisode: (Boolean) -> Unit,
    onMarkSeason: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .background(palette.surface, RoundedCornerShape(16.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Label("${row.number}. ${row.name}", palette.onSurface, 17.sp, fontWeight = FontWeight.Medium, maxLines = 2)
            Button(
                onClick = { onMarkEpisode(!row.watched); onDismiss() },
                modifier = Modifier.fillMaxWidth().focusRequester(first).focusRing(),
            ) { Text(episodeMarkLabel(row.watched)) }
            OutlinedButton(
                onClick = { onMarkSeason(!seasonWatched); onDismiss() },
                modifier = Modifier.fillMaxWidth().focusRing(),
            ) { Text(seasonMarkLabel(seasonWatched)) }
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().focusRing()) { Text("Cancel") }
        }
    }
}
