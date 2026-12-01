package cc.selfhosters.stbproxy.ui.common

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.selfhosters.stbproxy.ui.theme.Tokens
import coil.compose.AsyncImage

/** The small NEW mark on a first-run airing (TVmaze data, via the server). */
@Composable
fun NewMark(modifier: Modifier = Modifier, fontSize: TextUnit = 9.sp) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Tokens.Accent)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text("NEW", color = Tokens.AccentInk, fontSize = fontSize, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp, maxLines = 1)
    }
}

/**
 * A programme's episode, one line: the NEW mark when [isNew], then [line]
 * ("S2 E5 · Lucky Shot"). Nothing at all when neither is known.
 */
@Composable
fun EpisodeLine(
    isNew: Boolean,
    line: String?,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight = FontWeight.Medium,
) {
    if (!isNew && line == null) return
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (isNew) NewMark()
        if (line != null) {
            Text(line, color = color, fontSize = fontSize, fontWeight = fontWeight, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The attribution TVmaze's CC BY-SA licence asks for, where its episode data is shown in full. */
@Composable
fun TvmazeCredit(modifier: Modifier = Modifier) {
    Text("Episode data from TVmaze", color = Tokens.Text3, fontSize = 11.sp, modifier = modifier)
}

/**
 * A show's artwork ([image], TVmaze's poster) filling the box, cropped, under [scrim] so
 * text on it stays legible. Draws nothing until it has loaded, and nothing on an error,
 * so whatever is behind it (the channel's gradient) shows instead. [blurred] softens a
 * small poster blown up to a wide banner (API 31+; below that it is dimmed instead).
 */
@Composable
fun BoxScope.ShowArt(
    image: String?,
    scrim: Brush = Brush.verticalGradient(listOf(Color(0x66000000), Color(0xCC000000))),
    blurred: Boolean = false,
) {
    if (image.isNullOrBlank()) return
    var loaded by remember(image) { mutableStateOf(false) }
    val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    AsyncImage(
        model = image,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        onSuccess = { loaded = true },
        onError = { loaded = false },
        modifier = Modifier
            .matchParentSize()
            .then(if (blurred && canBlur) Modifier.blur(24.dp) else Modifier)
            .then(if (blurred) Modifier.alpha(if (canBlur) 0.75f else 0.45f) else Modifier),
    )
    if (loaded) Box(Modifier.matchParentSize().background(scrim))
}
