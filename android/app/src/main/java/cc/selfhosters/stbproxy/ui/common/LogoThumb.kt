package cc.selfhosters.stbproxy.ui.common

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.ui.theme.Tokens
import coil.compose.AsyncImage
import coil.request.ImageRequest

/** The logo on its plate, or the channel's initials on its tint when it has none (or it won't load). */
@Composable
private fun LogoArt(
    channel: Channel,
    plate: LogoPlate,
    onPlate: (LogoPlate) -> Unit,
    modifier: Modifier,
    initialsSize: TextUnit,
    /** How much of the plate the logo may fill (width, height). */
    logoFill: Pair<Float, Float>,
) {
    val url = channel.logo?.takeIf { it.isNotBlank() }
    var failed by remember(url) { mutableStateOf(false) }
    val hue = nameHue(channel.name)
    Box(
        modifier = modifier.drawBehind {
            if (plate == LogoPlate.LIGHT) {
                drawRect(Brush.verticalGradient(listOf(Color(0xFFF3F3F6), Color(0xFFD9DAE0))))
            } else {
                drawRect(Brush.linearGradient(listOf(Tokens.Surface3, Color(0xFF141419)), Offset.Zero, Offset(size.width * 0.5f, size.height)))
                drawRect(
                    Brush.radialGradient(
                        listOf(Color.hsl(hue, 0.45f, 0.30f).copy(alpha = 0.55f), Color.Transparent),
                        Offset(size.width, 0f),
                        size.width * 1.1f,
                    ),
                )
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        if (url == null || failed) {
            // Initials are white: never on the light plate.
            LaunchedEffect(plate) { if (plate == LogoPlate.LIGHT) onPlate(LogoPlate.DARK) }
            Text(
                initials(channel.name),
                color = Color.White,
                fontSize = initialsSize,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
            )
        } else {
            val context = LocalContext.current
            // Software bitmaps, so the first load can be looked at to choose the plate.
            val request = remember(url) { ImageRequest.Builder(context).data(url).allowHardware(false).build() }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onError = { failed = true },
                onSuccess = { state ->
                    if (LogoPlates.get(url) == null) {
                        val chosen = (state.result.drawable as? BitmapDrawable)?.bitmap?.let(::platePixels)?.let(::logoPlate) ?: LogoPlate.DARK
                        LogoPlates.put(url, chosen)
                        onPlate(chosen)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth(logoFill.first)
                    .fillMaxHeight(logoFill.second),
            )
        }
    }
}

/**
 * A channel's logo at [size] (a channel list row), on a dark or light plate, whichever it
 * reads on ([logoPlate], remembered per logo in [LogoPlates]); its initials without one.
 */
@Composable
fun LogoThumb(channel: Channel, size: Dp, modifier: Modifier = Modifier) {
    var plate by remember(channel.logo) { mutableStateOf(channel.logo?.let(LogoPlates::get) ?: LogoPlate.DARK) }
    LogoArt(
        channel,
        plate,
        { plate = it },
        modifier.size(size).clip(RoundedCornerShape(size * 0.22f)),
        initialsSize = (size.value * 0.36f).sp,
        logoFill = 0.86f to 0.76f,
    )
}

/** A small copy of a logo's pixels, enough to judge its ink. */
private fun platePixels(bitmap: Bitmap): IntArray? = runCatching {
    val small = Bitmap.createScaledBitmap(bitmap, 32, 32, true)
    IntArray(32 * 32).also { small.getPixels(it, 0, 32, 0, 0, 32, 32) }
}.getOrNull()
