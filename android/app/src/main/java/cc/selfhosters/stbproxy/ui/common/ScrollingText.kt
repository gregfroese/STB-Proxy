package cc.selfhosters.stbproxy.ui.common

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * A long text in full, in a box no taller than [maxHeight] that scrolls: by touch, and on
 * TV by focusing it (it gets a ring) and pressing Up/Down. At either end Up/Down move
 * focus on as usual, so the buttons around it stay reachable.
 */
@Composable
fun ScrollingText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { (lineHeight.toDp() * 3).toPx() }
    val scrollable = scroll.maxValue in 1 until Int.MAX_VALUE
    Box(
        modifier = modifier
            .heightIn(max = maxHeight)
            .then(
                if (scrollable && isTvDevice()) {
                    Modifier
                        .focusRing(RoundedCornerShape(8.dp))
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            val down = event.key == Key.DirectionDown
                            val up = event.key == Key.DirectionUp
                            val room = (down && scroll.value < scroll.maxValue) || (up && scroll.value > 0)
                            if (room) scope.launch { scroll.animateScrollBy(if (down) step else -step) }
                            room
                        }
                        .focusable()
                } else {
                    Modifier
                },
            )
            .verticalScroll(scroll),
    ) {
        Text(text, color = color, fontSize = fontSize, lineHeight = lineHeight)
    }
}
