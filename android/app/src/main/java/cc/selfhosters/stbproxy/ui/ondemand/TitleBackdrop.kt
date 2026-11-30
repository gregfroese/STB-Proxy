package cc.selfhosters.stbproxy.ui.ondemand

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.common.artBrush
import cc.selfhosters.stbproxy.ui.theme.Tokens
import coil.compose.AsyncImage

/**
 * The title page's backdrop: the poster blown up and blurred (API 31+; below that a
 * dimmer unblurred copy), under scrims that fade it into the page.
 */
@Composable
internal fun TitleBackdrop(poster: String?, name: String, modifier: Modifier = Modifier) {
    val url = LocalAppContainer.current.apiClient.onDemandPosterUrl(poster)
    val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    Box(modifier.background(artBrush(name))) {
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (canBlur) Modifier.blur(36.dp) else Modifier)
                    .alpha(if (canBlur) 0.6f else 0.22f),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Tokens.Bg.copy(alpha = 0.25f),
                        0.55f to Tokens.Bg.copy(alpha = 0.8f),
                        1f to Tokens.Bg,
                    ),
                ),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.horizontalGradient(listOf(Tokens.Bg.copy(alpha = 0.75f), Color.Transparent))),
        )
    }
}

/** A stroked download arrow (the core icon set has none). */
internal val DownloadIcon: ImageVector by lazy {
    ImageVector.Builder("Download", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(12f, 4f); lineTo(12f, 15f)
            moveTo(7f, 10.5f); lineTo(12f, 15.5f); lineTo(17f, 10.5f)
            moveTo(5f, 19.5f); lineTo(19f, 19.5f)
        }
    }.build()
}
