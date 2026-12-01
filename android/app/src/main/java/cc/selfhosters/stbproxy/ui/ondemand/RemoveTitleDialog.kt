package cc.selfhosters.stbproxy.ui.ondemand

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.ui.common.focusRing
import cc.selfhosters.stbproxy.ui.picker.PickerPalette
import cc.selfhosters.stbproxy.ui.picker.pickerPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What each choice says under its button. */
internal fun removeActionHint(action: RemoveAction, series: Boolean): String = when (action) {
    RemoveAction.FROM_CONTINUE -> "Playing it again brings it back."
    RemoveAction.CLEAR_HISTORY ->
        if (series) "Forgets where you are in every Episode, which ones you watched, and Up next."
        else "Forgets where you stopped and that you watched it."
}

internal fun removeActionLabel(action: RemoveAction): String = when (action) {
    RemoveAction.FROM_CONTINUE -> "Remove from Continue watching"
    RemoveAction.CLEAR_HISTORY -> "Clear watch history"
}

/**
 * [RemoveTitleDialog] for a Continue watching card's long press (On Demand's strip and
 * list, Home's row): the choices come from the card itself (its detail isn't loaded).
 */
@Composable
fun ContinueRemoveDialog(
    item: OnDemandItem,
    onRemove: suspend (RemoveAction) -> Unit,
    onDismiss: () -> Unit,
    /** Given, "Details" heads the choices (a card's tap plays, so its page is here). */
    onDetails: (() -> Unit)? = null,
) {
    RemoveTitleDialog(
        item = item,
        actions = removeActions(item, null).ifEmpty { listOf(RemoveAction.CLEAR_HISTORY) },
        palette = pickerPalette(),
        onRemove = onRemove,
        onDismiss = onDismiss,
        onDetails = onDetails,
    )
}

/**
 * "Remove…" for one title: [actions] (see [removeActions]) as buttons with what each
 * does, and Cancel. [onRemove] runs the choice; the dialog closes once it succeeds and
 * shows the error under the buttons if it throws. TV focus starts on the first choice.
 */
@Composable
internal fun RemoveTitleDialog(
    item: OnDemandItem,
    actions: List<RemoveAction>,
    palette: PickerPalette,
    onRemove: suspend (RemoveAction) -> Unit,
    onDismiss: () -> Unit,
    onDetails: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .background(palette.surface, RoundedCornerShape(16.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Label(item.name, palette.onSurface, 17.sp, fontWeight = FontWeight.Medium, maxLines = 2)
            if (onDetails != null) {
                OutlinedButton(
                    onClick = {
                        if (busy) return@OutlinedButton
                        onDismiss()
                        onDetails()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(first)
                        .focusRing(),
                ) { Text("Details") }
            }
            actions.forEachIndexed { index, action ->
                val clear = action == RemoveAction.CLEAR_HISTORY
                Button(
                    onClick = {
                        if (busy) return@Button
                        busy = true
                        error = null
                        scope.launch {
                            try {
                                onRemove(action)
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
                    colors = if (clear) {
                        ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (index == 0 && onDetails == null) Modifier.focusRequester(first) else Modifier)
                        .focusRing(),
                ) { Text(removeActionLabel(action)) }
                Label(removeActionHint(action, item.isSeries), palette.muted, 12.sp)
            }
            OutlinedButton(
                onClick = { if (!busy) onDismiss() },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRing(),
            ) { Text(if (busy) "Removing…" else "Cancel") }
            error?.let { Label(it, MaterialTheme.colorScheme.error, 13.sp) }
        }
    }
}
