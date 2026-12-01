package cc.selfhosters.stbproxy.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup

/**
 * The player's subtitles and captions, drawn over the picture: text cues centred along
 * the bottom (or the top, for a cue placed there), white on a dark band; bitmap cues
 * (DVB and PGS subtitles) where the stream places them. Sized from the box it fills,
 * so they scale with the picture.
 */
@Composable
fun SubtitleOverlay(player: Player, modifier: Modifier = Modifier) {
    // distinct(): HLS WebVTT segments repeat a cue that runs on past their end, and the
    // player keeps both copies, so the same line would show twice (Cue compares by value).
    var cues by remember(player) { mutableStateOf(player.currentCues.cues.distinct()) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onCues(cueGroup: CueGroup) {
                cues = cueGroup.cues.distinct()
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val inPip = rememberIsInPipMode()
    if (cues.isEmpty()) return
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        // The PiP window is a few centimetres wide: a smaller floor, or one line fills it.
        val floor = if (inPip) 7.dp else 12.dp
        val fontSize = with(density) { (maxHeight * 0.05f).coerceIn(floor, 44.dp).toSp() }
        val (bitmaps, texts) = cues.partition { it.bitmap != null }
        bitmaps.forEach { cue ->
            val bitmap = cue.bitmap ?: return@forEach
            val width = maxWidth * (cue.size.takeIf { it != Cue.DIMEN_UNSET } ?: 0.5f)
            val height = if (cue.bitmapHeight != Cue.DIMEN_UNSET) {
                maxHeight * cue.bitmapHeight
            } else {
                width * (bitmap.height.toFloat() / bitmap.width.coerceAtLeast(1))
            }
            val x = maxWidth * (cue.position.takeIf { it != Cue.DIMEN_UNSET } ?: 0.5f) - width * anchorShare(cue.positionAnchor, centreWhenUnset = true)
            val y = if (cue.lineType == Cue.LINE_TYPE_FRACTION && cue.line != Cue.DIMEN_UNSET) {
                maxHeight * cue.line - height * anchorShare(cue.lineAnchor, centreWhenUnset = false)
            } else {
                maxHeight * 0.92f - height
            }
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.offset(x, y).size(width, height),
            )
        }
        val (top, bottom) = texts.filter { !it.text.isNullOrBlank() }.partition {
            it.lineType == Cue.LINE_TYPE_FRACTION && it.line != Cue.DIMEN_UNSET && it.line < 0.4f
        }
        if (top.isNotEmpty()) CueTexts(top, fontSize, Modifier.align(Alignment.TopCenter).padding(top = maxHeight * 0.06f))
        if (bottom.isNotEmpty()) CueTexts(bottom, fontSize, Modifier.align(Alignment.BottomCenter).padding(bottom = maxHeight * 0.06f))
    }
}

@Composable
private fun CueTexts(cues: List<Cue>, fontSize: androidx.compose.ui.unit.TextUnit, modifier: Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        cues.forEach { cue ->
            Box(
                Modifier
                    .widthIn(max = 1100.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    cue.text.toString(),
                    color = Color.White,
                    fontSize = fontSize,
                    lineHeight = fontSize * 1.2f,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** How much of a cue's size sits before its anchor point: 0 (start), ½ (middle) or 1 (end). */
private fun anchorShare(anchor: Int, centreWhenUnset: Boolean): Float = when (anchor) {
    Cue.ANCHOR_TYPE_START -> 0f
    Cue.ANCHOR_TYPE_MIDDLE -> 0.5f
    Cue.ANCHOR_TYPE_END -> 1f
    else -> if (centreWhenUnset) 0.5f else 0f
}
