package cc.selfhosters.stbproxy.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/** What a removable item in a row or grid puts on itself and calls on a long press. */
class RemovableItem(
    /** Goes on the item (before its clickable). */
    val modifier: Modifier,
    /** The item's long-press handler. */
    val onLongClick: () -> Unit,
)

/**
 * Keeps TV focus from getting lost when a long press removes the focused item from a
 * row or grid: [moveOff] focuses its neighbour ([focusAfterRemoval]) before it goes,
 * or a fallback outside the list once the list empties. Items register with
 * [requesterFor] (put it on the item with `Modifier.focusRequester`), or with [item]
 * when the long press removes them at once.
 */
@Stable
class RemovalFocus {
    private val requesters = mutableMapOf<Any, FocusRequester>()

    @Composable
    fun requesterFor(key: Any): FocusRequester {
        val requester = remember(key) { FocusRequester() }
        DisposableEffect(key, requester) {
            requesters[key] = requester
            onDispose { if (requesters[key] === requester) requesters.remove(key) }
        }
        return requester
    }

    /**
     * An item whose long press runs [onRemove] (which should [moveOff] and remove it).
     * Held on a remote, the removal waits until OK is let go: otherwise the still-held
     * OK would carry on into the neighbour focus moves to (removing that one too, or
     * pressing a fallback button). A touch long press removes at once.
     */
    @Composable
    fun item(key: Any, onRemove: () -> Unit): RemovableItem {
        val requester = requesterFor(key)
        val remove by rememberUpdatedState(onRemove)
        val held = remember(key) { HeldOk() }
        return remember(key, requester, held) {
            RemovableItem(
                modifier = Modifier
                    .focusRequester(requester)
                    .onPreviewKeyEvent { event ->
                        if (!event.isOk()) return@onPreviewKeyEvent false
                        when (event.type) {
                            KeyEventType.KeyDown -> {
                                held.down = true
                                false
                            }
                            KeyEventType.KeyUp -> {
                                held.down = false
                                val pending = held.pending
                                held.pending = false
                                if (pending) remove()
                                pending
                            }
                            else -> false
                        }
                    },
                onLongClick = { if (held.down) held.pending = true else remove() },
            )
        }
    }

    /**
     * Focuses the item after [removed] in [keys] (else the one before); with neither,
     * or the neighbour not laid out, [fallback].
     */
    fun <K : Any> moveOff(keys: List<K>, removed: K, fallback: FocusRequester? = null) {
        val next = focusAfterRemoval(keys, removed)?.let { requesters[it] }
        if (next != null && runCatching { next.requestFocus() }.isSuccess) return
        fallback?.let { runCatching { it.requestFocus() } }
    }

    /** Focuses the registered item [key]; false when it isn't laid out (yet). */
    fun focus(key: Any): Boolean = requesters[key]?.let { runCatching { it.requestFocus() }.isSuccess } ?: false

    private class HeldOk {
        var down = false
        var pending = false
    }
}

private fun KeyEvent.isOk(): Boolean =
    key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter

@Composable
fun rememberRemovalFocus(): RemovalFocus = remember { RemovalFocus() }
