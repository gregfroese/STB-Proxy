package cc.selfhosters.stbproxy.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cc.selfhosters.stbproxy.R

/** Inter (OFL, bundled from the official rsms/inter 4.1 release). */
val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
    Font(R.font.inter_extrabold, FontWeight.ExtraBold),
)

private val base = Typography()

private fun TextStyle.inter(weight: FontWeight? = null, tracking: Double? = null) = copy(
    fontFamily = Inter,
    fontWeight = weight ?: fontWeight,
    letterSpacing = tracking?.em ?: letterSpacing,
)

/** Heavy, tightly tracked display and headline sizes; Inter everywhere. */
val AppTypography = Typography(
    displayLarge = base.displayLarge.inter(FontWeight.ExtraBold, -0.035),
    displayMedium = base.displayMedium.inter(FontWeight.ExtraBold, -0.035),
    displaySmall = base.displaySmall.inter(FontWeight.ExtraBold, -0.03),
    headlineLarge = base.headlineLarge.inter(FontWeight.ExtraBold, -0.03),
    headlineMedium = base.headlineMedium.inter(FontWeight.ExtraBold, -0.025),
    headlineSmall = base.headlineSmall.inter(FontWeight.Bold, -0.02),
    titleLarge = base.titleLarge.inter(FontWeight.Bold, -0.01),
    titleMedium = base.titleMedium.inter(FontWeight.SemiBold, 0.0),
    titleSmall = base.titleSmall.inter(FontWeight.SemiBold, 0.0),
    bodyLarge = base.bodyLarge.inter(tracking = 0.0),
    bodyMedium = base.bodyMedium.inter(tracking = 0.0),
    bodySmall = base.bodySmall.inter(tracking = 0.0),
    labelLarge = base.labelLarge.inter(FontWeight.SemiBold, 0.0),
    labelMedium = base.labelMedium.inter(FontWeight.SemiBold, 0.0),
    labelSmall = base.labelSmall.inter(FontWeight.Bold, 0.04).copy(fontSize = 11.sp),
)
