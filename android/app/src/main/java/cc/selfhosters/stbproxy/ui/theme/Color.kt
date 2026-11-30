package cc.selfhosters.stbproxy.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The design tokens shared with the web viewer (`.scratch/ui-redesign`): a near-black
 * neutral background, three surface steps, white text at 100/70/46 %, one accent and a
 * red used only for LIVE.
 */
object Tokens {
    val Bg = Color(0xFF08080B)
    val Surface1 = Color(0xFF121217)
    val Surface2 = Color(0xFF1A1A21)
    val Surface3 = Color(0xFF24242D)
    val Line = Color(0x14FFFFFF)
    val Line2 = Color(0x24FFFFFF)
    val Text1 = Color(0xFFF4F4F6)
    val Text2 = Color(0xB3F4F4F6)
    val Text3 = Color(0x75F4F4F6)
    val Accent = Color(0xFF3FB6FF)
    val AccentInk = Color(0xFF001726)
    val Live = Color(0xFFFF3B4F)
    val Ok = Color(0xFF34D399)
    val Star = Color(0xFFFBBF24)

    /** Translucent fills over artwork and video. */
    val Glass = Color(0x24FFFFFF)
    val GlassStrong = Color(0x38FFFFFF)
    val Scrim = Color(0xB3000000)
}

val BrandBackground = Tokens.Bg
val BrandSurface = Tokens.Surface1
val BrandAccent = Tokens.Accent
val BrandOn = Tokens.Text1
val BrandMuted = Tokens.Text2
