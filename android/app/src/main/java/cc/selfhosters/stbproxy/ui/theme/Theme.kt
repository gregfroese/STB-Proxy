package cc.selfhosters.stbproxy.ui.theme

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val AppColorScheme = darkColorScheme(
    primary = Tokens.Accent,
    onPrimary = Tokens.AccentInk,
    primaryContainer = Tokens.Accent.copy(alpha = 0.18f),
    onPrimaryContainer = Tokens.Text1,
    secondary = Tokens.Text1,
    onSecondary = Tokens.Bg,
    secondaryContainer = Tokens.Surface3,
    onSecondaryContainer = Tokens.Text1,
    tertiary = Tokens.Star,
    background = Tokens.Bg,
    onBackground = Tokens.Text1,
    surface = Tokens.Surface1,
    onSurface = Tokens.Text1,
    surfaceVariant = Tokens.Surface3,
    onSurfaceVariant = Tokens.Text2,
    surfaceContainerLowest = Tokens.Bg,
    surfaceContainerLow = Tokens.Surface1,
    surfaceContainer = Tokens.Surface1,
    surfaceContainerHigh = Tokens.Surface2,
    surfaceContainerHighest = Tokens.Surface3,
    surfaceBright = Tokens.Surface3,
    inverseSurface = Tokens.Text1,
    inverseOnSurface = Tokens.Bg,
    outline = Tokens.Line2,
    outlineVariant = Tokens.Line,
    error = Tokens.Live,
    onError = Tokens.Text1,
)

/** Radii: 8 (small), 12 (cards), 18 (sheets); pills use CircleShape. */
val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun StbProxyTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AppColorScheme,
        typography = AppTypography,
        shapes = AppShapes,
    ) {
        // The few tv-material composables (Text, Surface) read their own theme.
        androidx.tv.material3.MaterialTheme(
            colorScheme = androidx.tv.material3.darkColorScheme(
                primary = Tokens.Accent,
                onPrimary = Tokens.AccentInk,
                background = Tokens.Bg,
                onBackground = Tokens.Text1,
                surface = Tokens.Surface1,
                onSurface = Tokens.Text1,
                surfaceVariant = Tokens.Surface3,
                onSurfaceVariant = Tokens.Text2,
                border = Tokens.Text1,
            ),
        ) {
            // A Surface gives every screen the app background and a light default content
            // colour, so Text that doesn't set its own colour is readable (not the Compose
            // default black on our dark background).
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
            ) {
                CompositionLocalProvider(
                    LocalTextStyle provides MaterialTheme.typography.bodyLarge,
                    content = content,
                )
            }
        }
    }
}
